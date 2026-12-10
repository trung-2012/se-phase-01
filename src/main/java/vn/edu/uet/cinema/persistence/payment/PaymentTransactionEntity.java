package vn.edu.uet.cinema.persistence.payment;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import vn.edu.uet.cinema.business.payment.PaymentTransaction;

@Entity
@Table(name = "payment_transaction")
class PaymentTransactionEntity {

	@Id
	private UUID id;
	private UUID bookingId;
	@Enumerated(EnumType.STRING)
	private PaymentTransaction.Kind kind;
	private String idempotencyKey;
	private long amount;
	@Enumerated(EnumType.STRING)
	private PaymentTransaction.Status status;
	private String gatewayRef;
	private String failureReason;
	private Instant createdAt;

	protected PaymentTransactionEntity() {
	}

	static PaymentTransactionEntity from(PaymentTransaction tx) {
		PaymentTransactionEntity entity = new PaymentTransactionEntity();
		entity.id = tx.id();
		entity.bookingId = tx.bookingId();
		entity.kind = tx.kind();
		entity.idempotencyKey = tx.idempotencyKey();
		entity.amount = tx.amount();
		entity.status = tx.status();
		entity.gatewayRef = tx.gatewayRef();
		entity.failureReason = tx.failureReason();
		entity.createdAt = tx.createdAt();
		return entity;
	}

	PaymentTransaction toTransaction() {
		return new PaymentTransaction(id, bookingId, kind, idempotencyKey, amount, status, gatewayRef, failureReason,
			createdAt);
	}
}
