package vn.edu.uet.cinema.persistence.payment;

import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.edu.uet.cinema.business.payment.PaymentGateway;
import vn.edu.uet.cinema.business.payment.PaymentResult;

/**
 * Sandbox payment gateway adapter. Tokens {@code tok_decline} or {@code fail} deterministically decline
 * so failure paths can be exercised; all other tokens succeed.
 */
@Component
class SandboxPaymentGateway implements PaymentGateway {

	@Override
	public PaymentResult charge(UUID bookingId, long amount, String idempotencyKey, String paymentMethodToken) {
		if ("tok_decline".equalsIgnoreCase(paymentMethodToken) || "fail".equalsIgnoreCase(paymentMethodToken)) {
			return PaymentResult.fail("Payment declined by gateway");
		}
		return PaymentResult.ok("gw_chg_" + UUID.randomUUID());
	}

	@Override
	public PaymentResult refund(UUID bookingId, String chargeGatewayRef, long amount, String idempotencyKey) {
		return PaymentResult.ok("gw_ref_" + UUID.randomUUID());
	}
}
