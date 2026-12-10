package vn.edu.uet.cinema.business.payment;

import java.util.Optional;
import java.util.UUID;

public interface PaymentTransactionRepository {

	Optional<PaymentTransaction> findByKindAndIdempotencyKey(PaymentTransaction.Kind kind, String idempotencyKey);

	Optional<PaymentTransaction> findLatestSucceededCharge(UUID bookingId);

	PaymentTransaction save(PaymentTransaction transaction);
}
