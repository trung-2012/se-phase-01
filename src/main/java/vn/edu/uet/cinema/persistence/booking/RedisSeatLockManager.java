package vn.edu.uet.cinema.persistence.booking;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import vn.edu.uet.cinema.business.booking.SeatLockManager;
import vn.edu.uet.cinema.business.booking.SeatsTakenException;

/**
 * Redis-backed distributed lock manager for seat reservations.
 *
 * <p>Acquires per-seat locks in ascending {@code seatId} order using {@code SET NX PX} with a per-request owner token
 * and releases only owned keys atomically via Lua script in {@code finally}.
 */
@Component
public class RedisSeatLockManager implements SeatLockManager {

	private static final Logger log = LoggerFactory.getLogger(RedisSeatLockManager.class);
	private static final String KEY_PREFIX = "lock:seat:";
	private static final Duration DEFAULT_LOCK_TTL = Duration.ofSeconds(10);

	private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>();

	static {
		UNLOCK_SCRIPT.setScriptText("""
			if redis.call('GET', KEYS[1]) == ARGV[1] then
				return redis.call('DEL', KEYS[1])
			end
			return 0
			""");
		UNLOCK_SCRIPT.setResultType(Long.class);
	}

	private final StringRedisTemplate redis;
	private final Duration lockTtl;
	private final ConcurrentMap<String, ReentrantLock> localFallbackLocks = new ConcurrentHashMap<>();

	@Autowired
	public RedisSeatLockManager(StringRedisTemplate redis) {
		this(redis, DEFAULT_LOCK_TTL);
	}

	RedisSeatLockManager(StringRedisTemplate redis, Duration lockTtl) {
		this.redis = Objects.requireNonNull(redis, "redis must not be null");
		this.lockTtl = Objects.requireNonNull(lockTtl, "lockTtl must not be null");
	}

	@Override
	public <T> T withSeatLocks(UUID showtimeId, List<UUID> seatIds, Supplier<T> action) {
		Objects.requireNonNull(showtimeId, "showtimeId must not be null");
		Objects.requireNonNull(seatIds, "seatIds must not be null");
		Objects.requireNonNull(action, "action must not be null");

		if (seatIds.isEmpty()) {
			return action.get();
		}

		// Sort ascending by UUID string to establish a global lock order and avoid deadlocks.
		List<UUID> sortedSeatIds = seatIds.stream()
			.distinct()
			.sorted(Comparator.comparing(UUID::toString))
			.toList();

		String ownerToken = UUID.randomUUID().toString();
		List<String> acquiredKeys = new ArrayList<>(sortedSeatIds.size());
		List<UUID> contendedSeats = new ArrayList<>();
		boolean redisAvailable = true;

		try {
			for (UUID seatId : sortedSeatIds) {
				String key = lockKey(showtimeId, seatId);
				Boolean acquired = redis.opsForValue().setIfAbsent(key, ownerToken, lockTtl);
				if (Boolean.TRUE.equals(acquired)) {
					acquiredKeys.add(key);
				} else {
					contendedSeats.add(seatId);
                    break;
				}
			}
		} catch (DataAccessException ex) {
			releaseRedisLocks(acquiredKeys, ownerToken);
			acquiredKeys.clear();
			log.warn("Redis unavailable during seat lock acquisition; falling back to local seat locks", ex);
			redisAvailable = false;
		}

		if (!redisAvailable) {
			return withLocalLocks(showtimeId, sortedSeatIds, action);
		}

		try {
			if (!contendedSeats.isEmpty()) {
				throw new SeatsTakenException(orderByRequest(seatIds, Set.copyOf(contendedSeats)));
			}
			return action.get();
		} finally {
			releaseRedisLocks(acquiredKeys, ownerToken);
		}
	}

	private void releaseRedisLocks(List<String> acquiredKeys, String ownerToken) {
		for (int i = acquiredKeys.size() - 1; i >= 0; i--) {
			String key = acquiredKeys.get(i);
			try {
				redis.execute(UNLOCK_SCRIPT, List.of(key), ownerToken);
			} catch (DataAccessException ex) {
				log.warn("Failed to release Redis seat lock {}", key, ex);
			}
		}
	}

	private <T> T withLocalLocks(UUID showtimeId, List<UUID> sortedSeatIds, Supplier<T> action) {
		List<ReentrantLock> acquired = new ArrayList<>(sortedSeatIds.size());
		try {
			for (UUID seatId : sortedSeatIds) {
				ReentrantLock lock = localFallbackLocks.computeIfAbsent(
					lockKey(showtimeId, seatId),
					ignored -> new ReentrantLock());
				lock.lock();
				acquired.add(lock);
			}
			return action.get();
		} finally {
			for (int i = acquired.size() - 1; i >= 0; i--) {
				acquired.get(i).unlock();
			}
		}
	}

	private static List<UUID> orderByRequest(List<UUID> requestedSeatIds, Set<UUID> contended) {
		return requestedSeatIds.stream()
			.filter(contended::contains)
			.distinct()
			.toList();
	}

	static String lockKey(UUID showtimeId, UUID seatId) {
		return KEY_PREFIX + showtimeId + ":" + seatId;
	}
}
