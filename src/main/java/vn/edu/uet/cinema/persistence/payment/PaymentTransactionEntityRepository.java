package vn.edu.uet.cinema.persistence.payment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.edu.uet.cinema.business.payment.PaymentTransaction;

interface PaymentTransactionEntityRepository extends JpaRepository<PaymentTransactionEntity, UUID> {

	Optional<PaymentTransactionEntity> findByKindAndIdempotencyKey(PaymentTransaction.Kind kind,
		String idempotencyKey);

	Optional<PaymentTransactionEntity> findFirstByBookingIdAndKindAndStatusOrderByCreatedAtDesc(UUID bookingId,
		PaymentTransaction.Kind kind, PaymentTransaction.Status status);
}
