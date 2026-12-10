package vn.edu.uet.cinema.business.payment;

public record PaymentResult(boolean succeeded, String gatewayRef, String failureReason) {

	public static PaymentResult ok(String gatewayRef) {
		return new PaymentResult(true, gatewayRef, null);
	}

	public static PaymentResult fail(String failureReason) {
		return new PaymentResult(false, null, failureReason);
	}
}
