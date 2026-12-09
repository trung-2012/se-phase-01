package vn.edu.uet.cinema.business.booking;

import java.time.Instant;
import java.util.UUID;

public interface HoldRateLimiter {

	long countRecentAttempts(UUID customerId, Instant since);

	void recordAttempt(UUID customerId, UUID showtimeId, Instant at);

	static HoldRateLimiter unlimited() {
		return new HoldRateLimiter() {
			@Override
			public long countRecentAttempts(UUID customerId, Instant since) {
				return 0;
			}

			@Override
			public void recordAttempt(UUID customerId, UUID showtimeId, Instant at) {
			}
		};
	}
}
