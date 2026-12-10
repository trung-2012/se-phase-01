package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.UUID;

public record PaymentTransaction(
	UUID id,
	UUID bookingId,
	Kind kind,
	String idempotencyKey,
	long amount,
	Status status,
	String gatewayRef,
	String failureReason,
	Instant createdAt) {

	public enum Kind {
		CHARGE,
		REFUND
	}

	public enum Status {
		SUCCEEDED,
		FAILED
	}
}
