package com.webshop.payment;

import com.google.gson.JsonSyntaxException;
import com.stripe.StripeClient;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.StripeObject;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.RefundCreateParams;
import com.stripe.param.checkout.SessionCreateParams;
import com.webshop.common.exceptions.InvalidWebhookSignatureException;
import com.webshop.common.exceptions.PaymentProviderException;
import com.webshop.order.OrderEntity;
import com.webshop.order.OrderItem;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class StripeGateway {

    private static final Duration SESSION_LIFETIME = Duration.ofMinutes(35);

    private final StripeClient client;
    private final StripeProperties properties;

    public static long toCents(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }

    public Session createCheckoutSession(OrderEntity order) {
        String orderId = String.valueOf(order.getId());

        SessionCreateParams.Builder params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setSuccessUrl(properties.successUrl() + "?orderId=" + orderId)
                .setCancelUrl(properties.cancelUrl() + "?orderId=" + orderId)
                .setClientReferenceId(orderId)
                .setCustomerEmail(order.getUser().getEmail())
                .setExpiresAt(Instant.now().plus(SESSION_LIFETIME).getEpochSecond())
                .putMetadata("orderId", orderId)
                .setPaymentIntentData(SessionCreateParams.PaymentIntentData.builder()
                        .putMetadata("orderId", orderId)
                        .build());

        for (OrderItem item : order.getOrderItems()) {
            params.addLineItem(SessionCreateParams.LineItem.builder()
                    .setQuantity((long) item.getQuantity())
                    .setPriceData(SessionCreateParams.LineItem.PriceData.builder()
                            .setCurrency(properties.currency())
                            .setUnitAmount(toCents(item.getUnitPrice()))
                            .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                                    .setName(item.getProductName())
                                    .build())
                            .build())
                    .build());
        }

        try {
            return client.v1().checkout().sessions().create(params.build());
        } catch (StripeException ex) {
            throw new PaymentProviderException("Stripe could not create a checkout session", ex);
        }
    }

    public Session retrieveSession(String sessionId) {
        try {
            return client.v1().checkout().sessions().retrieve(sessionId);
        } catch (StripeException ex) {
            throw new PaymentProviderException("Stripe could not load session " + sessionId, ex);
        }
    }

    public void refund(String paymentIntentId, String idempotencyKey) {
        try {
            client.v1().refunds().create(
                    RefundCreateParams.builder().setPaymentIntent(paymentIntentId).build(),
                    RequestOptions.builder().setIdempotencyKey(idempotencyKey).build());
        } catch (InvalidRequestException ex) {
            if ("charge_already_refunded".equals(ex.getCode())) {
                log.info("Payment {} was already refunded", paymentIntentId);
                return;
            }
            throw new PaymentProviderException("Stripe could not refund " + paymentIntentId, ex);
        } catch (StripeException ex) {
            throw new PaymentProviderException("Stripe could not refund " + paymentIntentId, ex);
        }
    }

    public Event verifyWebhook(String payload, String signatureHeader) {
        try {
            return client.constructEvent(payload, signatureHeader, properties.webhookSecret());
        } catch (SignatureVerificationException | JsonSyntaxException ex) {
            throw new InvalidWebhookSignatureException();
        }
    }

    public String extractSessionId(Event event) {
        try {
            StripeObject object = event.getDataObjectDeserializer().deserializeUnsafe();
            if (object instanceof Session session) {
                return session.getId();
            }
        } catch (EventDataObjectDeserializationException ex) {
            log.warn("Could not read Stripe event {}", event.getId(), ex);
        }
        throw new PaymentProviderException("Stripe event " + event.getId() + " has no checkout session", null);
    }
}