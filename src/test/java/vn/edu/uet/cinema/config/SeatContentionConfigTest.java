package vn.edu.uet.cinema.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.booking.BookingService;
import vn.edu.uet.cinema.business.booking.SeatLockManager;
import vn.edu.uet.cinema.business.booking.SeatsTakenException;

class SeatContentionConfigTest {

	@Test
	void dataIntegrityViolationExceptionIsTranslatedToConflictWithSeatIds() {
		BookingService delegate = mock(BookingService.class);
		SeatLockManager passThroughLocks = new SeatLockManager() {
			@Override
			public <T> T withSeatLocks(UUID showtimeId, List<UUID> seatIds, Supplier<T> action) {
				return action.get();
			}
		};
		@SuppressWarnings("unchecked")
		ObjectProvider<SeatLockManager> provider = mock(ObjectProvider.class);
		when(provider.getObject()).thenReturn(passThroughLocks);

		SeatContentionConfig processor = new SeatContentionConfig(provider);
		BookingService wrapped = (BookingService) processor.postProcessAfterInitialization(delegate, "bookingService");

		UUID customerId = UUID.randomUUID();
		UUID showtimeId = UUID.randomUUID();
		List<UUID> seatIds = List.of(UUID.randomUUID(), UUID.randomUUID());
		Instant now = Instant.now();

		when(delegate.book(customerId, showtimeId, seatIds, now))
			.thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"));

		assertThatThrownBy(() -> wrapped.book(customerId, showtimeId, seatIds, now))
			.isInstanceOf(ConflictException.class)
			.isInstanceOfSatisfying(SeatsTakenException.class,
				ex -> assertThat(ex.seatIds()).containsExactlyElementsOf(seatIds));
	}

	@Test
	void nonBookMethodsDelegateDirectly() {
		BookingService delegate = mock(BookingService.class);
		@SuppressWarnings("unchecked")
		ObjectProvider<SeatLockManager> provider = mock(ObjectProvider.class);
		SeatContentionConfig processor = new SeatContentionConfig(provider);
		BookingService wrapped = (BookingService) processor.postProcessAfterInitialization(delegate, "bookingService");

		UUID customerId = UUID.randomUUID();
		UUID bookingId = UUID.randomUUID();
		Instant now = Instant.now();

		wrapped.list(customerId);
		wrapped.get(customerId, bookingId);
		wrapped.pay(customerId, bookingId, now);
        wrapped.pay(customerId, bookingId, "key-1", "tok_visa", now);
        wrapped.abandon(customerId, bookingId);

		verify(delegate).list(customerId);
		verify(delegate).get(customerId, bookingId);
		verify(delegate).pay(customerId, bookingId, now);
        verify(delegate).pay(customerId, bookingId, "key-1", "tok_visa", now);
        verify(delegate).abandon(customerId, bookingId);
	}

	@Test
	void postProcessorDoesNotDoubleWrapAndLeavesOtherBeansUntouched() {
		BookingService delegate = mock(BookingService.class);
		@SuppressWarnings("unchecked")
		ObjectProvider<SeatLockManager> provider = mock(ObjectProvider.class);
		SeatContentionConfig processor = new SeatContentionConfig(provider);

		Object wrapped = processor.postProcessAfterInitialization(delegate, "bookingService");
		Object wrappedAgain = processor.postProcessAfterInitialization(wrapped, "bookingService");
		Object unrelated = new Object();

		assertThat(wrappedAgain).isSameAs(wrapped);
		assertThat(processor.postProcessAfterInitialization(unrelated, "other")).isSameAs(unrelated);
	}
}
