package vn.edu.uet.cinema.business.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PaymentProcessorTest {

	private static final Instant NOW = Instant.parse("2026-10-01T10:00:00Z");

	@Test
	void chargeIsIdempotentAndDeclinedCardThrowsPaymentFailed() {
		AtomicInteger gatewayCalls = new AtomicInteger();
		PaymentGateway gateway = new PaymentGateway() {
			@Override
			public PaymentResult charge(UUID bookingId, long amount, String idempotencyKey, String token) {
				gatewayCalls.incrementAndGet();
				if ("tok_decline".equals(token)) {
					return PaymentResult.fail("Card declined");
				}
				return PaymentResult.ok("gw_chg_1");
			}

			@Override
			public PaymentResult refund(UUID bookingId, String chargeRef, long amount, String idempotencyKey) {
				gatewayCalls.incrementAndGet();
				return PaymentResult.ok("gw_ref_1");
			}
		};
		InMemoryTransactions repo = new InMemoryTransactions();
		PaymentProcessor processor = new PaymentProcessor(gateway, repo);
		UUID bookingId = UUID.randomUUID();

		PaymentTransaction first = processor.charge(bookingId, 100_000, "key-1", "tok_visa", NOW);
		PaymentTransaction replay = processor.charge(bookingId, 100_000, "key-1", "tok_visa", NOW);
		assertThat(replay).isEqualTo(first);
		assertThat(gatewayCalls.get()).isEqualTo(1);

		assertThatThrownBy(() -> processor.charge(bookingId, 100_000, "key-decline", "tok_decline", NOW))
			.isInstanceOf(PaymentFailedException.class);
		assertThatThrownBy(() -> processor.charge(bookingId, 100_000, "key-decline", "tok_visa", NOW))
			.isInstanceOf(PaymentFailedException.class);
		assertThat(gatewayCalls.get()).isEqualTo(2);

		PaymentTransaction refund1 = processor.refund(bookingId, 100_000, NOW);
		PaymentTransaction refund2 = processor.refund(bookingId, 100_000, NOW);
		assertThat(refund2).isEqualTo(refund1);
		assertThat(gatewayCalls.get()).isEqualTo(3);
	}

	private static class InMemoryTransactions implements PaymentTransactionRepository {
		private final Map<UUID, PaymentTransaction> rows = new HashMap<>();

		@Override
		public Optional<PaymentTransaction> findByKindAndIdempotencyKey(PaymentTransaction.Kind kind, String key) {
			return rows.values().stream()
				.filter(tx -> tx.kind() == kind && tx.idempotencyKey().equals(key))
				.findFirst();
		}

		@Override
		public Optional<PaymentTransaction> findLatestSucceededCharge(UUID bookingId) {
			return rows.values().stream()
				.filter(tx -> tx.bookingId().equals(bookingId)
					&& tx.kind() == PaymentTransaction.Kind.CHARGE
					&& tx.status() == PaymentTransaction.Status.SUCCEEDED)
				.findFirst();
		}

		@Override
		public PaymentTransaction save(PaymentTransaction transaction) {
			rows.put(transaction.id(), transaction);
			return transaction;
		}
	}
}
