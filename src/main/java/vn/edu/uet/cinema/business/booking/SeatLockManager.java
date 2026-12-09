package vn.edu.uet.cinema.business.booking;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Coordinates distributed locks for concurrent seat booking attempts on a showtime.
 */
public interface SeatLockManager {

	/**
	 * Executes {@code action} while holding exclusive locks on {@code seatIds} for {@code showtimeId}.
	 *
	 * @throws SeatsTakenException if any requested seat is currently locked by another booking attempt
	 */
	<T> T withSeatLocks(UUID showtimeId, List<UUID> seatIds, Supplier<T> action);
}
