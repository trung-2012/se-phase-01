package vn.edu.uet.cinema.business.payment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Executes idempotent charges and refunds against {@link PaymentGateway}. */
public class PaymentProcessor {

	private final PaymentGateway gateway;
	private final PaymentTransactionRepository transactions;

	public PaymentProcessor(PaymentGateway gateway, PaymentTransactionRepository transactions) {
		this.gateway = gateway;
		this.transactions = transactions;
	}

	public PaymentTransaction charge(UUID bookingId, long amount, String idempotencyKey, String paymentMethodToken,
		Instant now) {
		String key = idempotencyKey == null || idempotencyKey.isBlank()
			? "charge-" + bookingId + "-" + UUID.randomUUID()
			: idempotencyKey.strip();
		Optional<PaymentTransaction> existing = transactions.findByKindAndIdempotencyKey(
			PaymentTransaction.Kind.CHARGE, key);
		if (existing.isPresent()) {
			PaymentTransaction tx = existing.get();
			if (tx.status() == PaymentTransaction.Status.FAILED) {
				throw new PaymentFailedException(tx.failureReason());
			}
			return tx;
		}
		PaymentResult result = gateway.charge(bookingId, amount, key, paymentMethodToken);
		PaymentTransaction saved = transactions.save(new PaymentTransaction(
			UUID.randomUUID(),
			bookingId,
			PaymentTransaction.Kind.CHARGE,
			key,
			amount,
			result.succeeded() ? PaymentTransaction.Status.SUCCEEDED : PaymentTransaction.Status.FAILED,
			result.gatewayRef(),
			result.failureReason(),
			now));
		if (!result.succeeded()) {
			throw new PaymentFailedException(result.failureReason());
		}
		return saved;
	}

	public PaymentTransaction refund(UUID bookingId, long amount, Instant now) {
		String key = "refund-" + bookingId;
		Optional<PaymentTransaction> existing = transactions.findByKindAndIdempotencyKey(
			PaymentTransaction.Kind.REFUND, key);
		if (existing.isPresent()) {
			return existing.get();
		}
		String chargeRef = transactions.findLatestSucceededCharge(bookingId)
			.map(PaymentTransaction::gatewayRef)
			.orElse("gw_unknown");
		PaymentResult result = gateway.refund(bookingId, chargeRef, amount, key);
		return transactions.save(new PaymentTransaction(
			UUID.randomUUID(),
			bookingId,
			PaymentTransaction.Kind.REFUND,
			key,
			amount,
			result.succeeded() ? PaymentTransaction.Status.SUCCEEDED : PaymentTransaction.Status.FAILED,
			result.gatewayRef(),
			result.failureReason(),
			now));
	}
}
