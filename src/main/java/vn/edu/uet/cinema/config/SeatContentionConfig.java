package vn.edu.uet.cinema.config;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import vn.edu.uet.cinema.business.booking.Booking;
import vn.edu.uet.cinema.business.booking.BookingService;
import vn.edu.uet.cinema.business.booking.SeatLockManager;
import vn.edu.uet.cinema.business.booking.SeatsTakenException;

/**
 * Wraps {@link BookingService} via {@link BeanPostProcessor} to enforce distributed seat locking and
 * translate any residual database constraint race into a 409 Conflict ({@link SeatsTakenException}).
 */
@Configuration
public class SeatContentionConfig implements BeanPostProcessor {

	private static final int MAX_SEATS = 8;

	private final ObjectProvider<SeatLockManager> seatLockManagerProvider;

	public SeatContentionConfig(ObjectProvider<SeatLockManager> seatLockManagerProvider) {
		this.seatLockManagerProvider = seatLockManagerProvider;
	}

	@Override
	public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
		if (bean instanceof BookingService bookingService && !(bean instanceof LockingBookingService)) {
			return new LockingBookingService(bookingService, seatLockManagerProvider);
		}
		return bean;
	}

	private static final class LockingBookingService extends BookingService {

		private final BookingService delegate;
		private final ObjectProvider<SeatLockManager> seatLockManagerProvider;

		private LockingBookingService(BookingService delegate, ObjectProvider<SeatLockManager> seatLockManagerProvider) {
			super(null, null);
			this.delegate = delegate;
			this.seatLockManagerProvider = seatLockManagerProvider;
		}

        @Override
        public Booking pay(UUID customerId, UUID id, String idempotencyKey, String paymentMethodToken, Instant now) {
            return delegate.pay(customerId, id, idempotencyKey, paymentMethodToken, now);
        }

		@Override
		public Booking book(UUID customerId, UUID showtimeId, List<UUID> seatIds, Instant now) {
			if (seatIds == null || seatIds.isEmpty() || seatIds.size() > MAX_SEATS
				|| seatIds.stream().anyMatch(Objects::isNull) || Set.copyOf(seatIds).size() != seatIds.size()) {
				return delegate.book(customerId, showtimeId, seatIds, now);
			}
			return seatLockManagerProvider.getObject().withSeatLocks(showtimeId, seatIds, () -> {
				try {
					return delegate.book(customerId, showtimeId, seatIds, now);
				} catch (DataIntegrityViolationException ex) {
					throw new SeatsTakenException(seatIds);
				}
			});
		}

		@Override
		public List<Booking> list(UUID customerId) {
			return delegate.list(customerId);
		}

		@Override
		public Booking get(UUID customerId, UUID id) {
			return delegate.get(customerId, id);
		}

		@Override
		public Booking pay(UUID customerId, UUID id, Instant now) {
			return delegate.pay(customerId, id, now);
		}

		@Override
		public void abandon(UUID customerId, UUID id) {
			delegate.abandon(customerId, id);
		}
	}
}
