package vn.edu.uet.cinema.persistence.payment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.payment.PaymentTransaction;
import vn.edu.uet.cinema.business.payment.PaymentTransactionRepository;

@Repository
class JpaPaymentTransactionRepository implements PaymentTransactionRepository {

	private final PaymentTransactionEntityRepository jpa;

	JpaPaymentTransactionRepository(PaymentTransactionEntityRepository jpa) {
		this.jpa = jpa;
	}

	@Override
	public Optional<PaymentTransaction> findByKindAndIdempotencyKey(PaymentTransaction.Kind kind,
		String idempotencyKey) {
		return jpa.findByKindAndIdempotencyKey(kind, idempotencyKey).map(PaymentTransactionEntity::toTransaction);
	}

	@Override
	public Optional<PaymentTransaction> findLatestSucceededCharge(UUID bookingId) {
		return jpa.findFirstByBookingIdAndKindAndStatusOrderByCreatedAtDesc(
			bookingId, PaymentTransaction.Kind.CHARGE, PaymentTransaction.Status.SUCCEEDED)
			.map(PaymentTransactionEntity::toTransaction);
	}

	@Override
	public PaymentTransaction save(PaymentTransaction transaction) {
		try {
			return jpa.saveAndFlush(PaymentTransactionEntity.from(transaction)).toTransaction();
		} catch (DataIntegrityViolationException e) {
			// Concurrent showtime cancellation deleted the pending booking before the transaction row was written.
			throw new NotFoundException("Booking not found");
		}
	}
}
