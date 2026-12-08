package vn.edu.uet.cinema.persistence.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import vn.edu.uet.cinema.business.booking.SeatsTakenException;

class RedisSeatLockManagerTest {

	private final UUID showtimeId = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private final UUID seatLow = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private final UUID seatHigh = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");

	@SuppressWarnings("unchecked")
	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);

	@SuppressWarnings("unchecked")
	private final ValueOperations<String, String> valueOps = mock(ValueOperations.class);

	@Test
	void acquiresLocksInAscendingSeatOrderAndReleasesViaLuaInFinally() {
		when(redis.opsForValue()).thenReturn(valueOps);
		when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

		RedisSeatLockManager manager = new RedisSeatLockManager(redis, Duration.ofSeconds(10));
		String result = manager.withSeatLocks(showtimeId, List.of(seatHigh, seatLow), () -> "ok");

		assertThat(result).isEqualTo("ok");

		String keyLow = RedisSeatLockManager.lockKey(showtimeId, seatLow);
		String keyHigh = RedisSeatLockManager.lockKey(showtimeId, seatHigh);

		ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
		InOrder order = inOrder(valueOps, redis);
		order.verify(valueOps).setIfAbsent(eq(keyLow), tokenCaptor.capture(), eq(Duration.ofSeconds(10)));
		order.verify(valueOps).setIfAbsent(eq(keyHigh), eq(tokenCaptor.getValue()), eq(Duration.ofSeconds(10)));
		order.verify(redis).execute(any(RedisScript.class), eq(List.of(keyHigh)), eq(tokenCaptor.getValue()));
		order.verify(redis).execute(any(RedisScript.class), eq(List.of(keyLow)), eq(tokenCaptor.getValue()));

		assertThat(tokenCaptor.getValue()).isNotBlank();
	}

	@Test
	void releasesAcquiredLocksAndThrowsSeatsTakenExceptionOnContention() {
		when(redis.opsForValue()).thenReturn(valueOps);
		String keyLow = RedisSeatLockManager.lockKey(showtimeId, seatLow);
		String keyHigh = RedisSeatLockManager.lockKey(showtimeId, seatHigh);
		when(valueOps.setIfAbsent(eq(keyLow), anyString(), any(Duration.class))).thenReturn(true);
		when(valueOps.setIfAbsent(eq(keyHigh), anyString(), any(Duration.class))).thenReturn(false);

		RedisSeatLockManager manager = new RedisSeatLockManager(redis, Duration.ofSeconds(10));

		assertThatThrownBy(() -> manager.withSeatLocks(showtimeId, List.of(seatHigh, seatLow), () -> "never"))
			.isInstanceOfSatisfying(SeatsTakenException.class,
				ex -> assertThat(ex.seatIds()).containsExactly(seatHigh));

		verify(redis).execute(any(RedisScript.class), eq(List.of(keyLow)), anyString());
		verify(redis, never()).execute(any(RedisScript.class), eq(List.of(keyHigh)), anyString());
	}

	@Test
	void releasesLocksInFinallyEvenWhenActionThrows() {
		when(redis.opsForValue()).thenReturn(valueOps);
		when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

		RedisSeatLockManager manager = new RedisSeatLockManager(redis, Duration.ofSeconds(10));
		String keyLow = RedisSeatLockManager.lockKey(showtimeId, seatLow);

		assertThatThrownBy(() -> manager.withSeatLocks(showtimeId, List.of(seatLow), () -> {
			throw new DataIntegrityViolationException("db race");
		})).isInstanceOf(DataIntegrityViolationException.class);

		verify(redis).execute(any(RedisScript.class), eq(List.of(keyLow)), anyString());
	}

	@Test
	void fallsBackToLocalLocksWhenRedisIsUnavailable() {
		when(redis.opsForValue()).thenReturn(valueOps);
		when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
			.thenThrow(new RedisConnectionFailureException("redis down"));

		RedisSeatLockManager manager = new RedisSeatLockManager(redis, Duration.ofSeconds(10));
		String result = manager.withSeatLocks(showtimeId, List.of(seatLow), () -> "local-ok");

		assertThat(result).isEqualTo("local-ok");
		verify(redis, never()).execute(any(RedisScript.class), anyList(), any());
	}
}
