package com.webshop.payment;

import com.stripe.model.Event;
import com.stripe.model.checkout.Session;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.order.OrderEntity;
import com.webshop.order.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private static final Set<String> PAYMENT_EVENTS = Set.of(
            "checkout.session.completed",
            "checkout.session.async_payment_succeeded");

    private final OrderRepository orderRepository;
    private final StripeGateway stripe;
    private final StripeProperties properties;

    @Override
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public CheckoutResponse startCheckout(Long orderId, Long userId) {
        OrderEntity order = orderRepository.findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with ID: " + orderId));

        if (!order.isPending()) {
            throw new ResourceConflictException("Order " + orderId + " is " + order.getStatus() + " and cannot be paid");
        }

        if (order.getStripeSessionId() != null) {
            Session existing = stripe.retrieveSession(order.getStripeSessionId());
            if ("open".equals(existing.getStatus())) {
                return new CheckoutResponse(orderId, existing.getUrl());
            }
            if ("complete".equals(existing.getStatus())) {
                throw new ResourceConflictException("Order " + orderId + " is already paid, confirmation is on its way");
            }

        }

        Session session = stripe.createCheckoutSession(order);
        order.attachStripeSession(session.getId());

        log.info("Checkout started: orderId={}, session={}", orderId, session.getId());
        return new CheckoutResponse(orderId, session.getUrl());
    }

    @Override
    @Transactional
    public void handleStripeWebhook(String payload, String signatureHeader) {
        Event event = stripe.verifyWebhook(payload, signatureHeader);

        if (!PAYMENT_EVENTS.contains(event.getType())) {
            log.debug("Ignoring Stripe event {} ({})", event.getId(), event.getType());
            return;
        }

        String sessionId = stripe.extractSessionId(event);
        Session session = stripe.retrieveSession(sessionId);

        if (!"paid".equals(session.getPaymentStatus())) {
            log.info("Session {} completed but is not paid yet (delayed payment method)", sessionId);
            return;
        }

        OrderEntity order = orderRepository.findByStripeSessionIdForUpdate(sessionId).orElse(null);
        if (order == null) {
            log.warn("Paid session {} does not belong to any order, ignoring", sessionId);
            return;
        }

        switch (order.getStatus()) {
            case PENDING -> confirmPayment(order, session);
            case CANCELLED -> refund(order, session, "the order was cancelled before the payment arrived");
            default ->
                    log.info("Duplicate payment event for order {} ({}), ignoring", order.getId(), order.getStatus());
        }
    }

    private void confirmPayment(OrderEntity order, Session session) {
        long expected = StripeGateway.toCents(order.getTotalAmount());
        boolean amountMatches = session.getAmountTotal() != null
                && session.getAmountTotal() == expected
                && properties.currency().equalsIgnoreCase(session.getCurrency());

        if (!amountMatches) {
            log.error("Amount mismatch for order {}: expected {} {}, Stripe charged {} {}",
                    order.getId(), expected, properties.currency(), session.getAmountTotal(), session.getCurrency());
            refund(order, session, "the charged amount does not match the order");
            return;
        }

        order.markPaid();
        log.info("Order paid: orderId={}, session={}", order.getId(), session.getId());
    }

    private void refund(OrderEntity order, Session session, String reason) {
        log.warn("Refunding order {}: {}", order.getId(), reason);

        stripe.refund(session.getPaymentIntent(), "refund-order-" + order.getId());
    }
}