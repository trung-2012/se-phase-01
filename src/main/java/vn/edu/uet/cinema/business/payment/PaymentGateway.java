package vn.edu.uet.cinema.business.payment;

import java.util.UUID;

public interface PaymentGateway {

	PaymentResult charge(UUID bookingId, long amount, String idempotencyKey, String paymentMethodToken);

	PaymentResult refund(UUID bookingId, String chargeGatewayRef, long amount, String idempotencyKey);
}
