package com.webshop.payment;

public record CheckoutResponse(
        Long orderId,
        String checkoutUrl
) {
}
