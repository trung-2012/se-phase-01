package vn.edu.uet.cinema.business.payment;

/** Thrown when the payment gateway declines a charge. */
public class PaymentFailedException extends RuntimeException {

	public PaymentFailedException(String message) {
		super(message);
	}
}
