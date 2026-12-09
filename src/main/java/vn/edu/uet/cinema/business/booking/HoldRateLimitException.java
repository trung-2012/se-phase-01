package vn.edu.uet.cinema.business.booking;

/** Thrown when a customer exceeds the allowed number of seat holds within the rate-limit window. */
public class HoldRateLimitException extends RuntimeException {

	public HoldRateLimitException(String message) {
		super(message);
	}
}
