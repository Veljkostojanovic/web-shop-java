package com.webshop.payment;

public interface PaymentService {

    CheckoutResponse startCheckout(Long orderId, Long userId);

    void handleStripeWebhook(String payload, String signatureHeader);
}
