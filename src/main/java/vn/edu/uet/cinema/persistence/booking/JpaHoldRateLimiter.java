package vn.edu.uet.cinema.persistence.booking;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import vn.edu.uet.cinema.business.booking.HoldRateLimiter;

@Repository
class JpaHoldRateLimiter implements HoldRateLimiter {

	private final HoldAttemptEntityRepository jpa;

	JpaHoldRateLimiter(HoldAttemptEntityRepository jpa) {
		this.jpa = jpa;
	}

	@Override
	public long countRecentAttempts(UUID customerId, Instant since) {
		return jpa.countByCustomerIdAndCreatedAtGreaterThanEqual(customerId, since);
	}

	@Override
	public void recordAttempt(UUID customerId, UUID showtimeId, Instant at) {
		jpa.saveAndFlush(new HoldAttemptEntity(UUID.randomUUID(), customerId, showtimeId, at));
	}
}
