package com.webshop.payment;

import com.stripe.model.Event;
import com.stripe.model.checkout.Session;
import com.webshop.common.exceptions.InvalidWebhookSignatureException;
import com.webshop.common.exceptions.PaymentProviderException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.order.OrderEntity;
import com.webshop.order.OrderRepository;
import com.webshop.order.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long ORDER_ID = 42L;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private StripeGateway stripe;

    private PaymentServiceImpl service;

    private static OrderEntity pendingOrder() {
        return withId(new OrderEntity(withId(aUser().build(), USER_ID)), ORDER_ID);
    }

    private static Session session(String id, String status, String paymentStatus) {
        Session session = new Session();
        session.setId(id);
        session.setStatus(status);
        session.setPaymentStatus(paymentStatus);
        session.setUrl("https://checkout.stripe.com/" + id);
        session.setAmountTotal(0L);
        session.setCurrency("eur");
        session.setPaymentIntent("pi_" + id);
        return session;
    }

    private static Event event(String type) {
        Event event = new Event();
        event.setId("evt_1");
        event.setType(type);
        return event;
    }

    @BeforeEach
    void setUp() {
        StripeProperties properties = new StripeProperties(
                "sk_test_x", "whsec_x", "eur", "http://localhost/success", "http://localhost/cancel");
        service = new PaymentServiceImpl(orderRepository, stripe, properties);
    }

    @Nested
    class StartCheckout {

        @Test
        void someoneElsesOrder_isNotFound_andStripeIsNeverCalled() {
            when(orderRepository.findByIdAndUserIdForUpdate(ORDER_ID, USER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.startCheckout(ORDER_ID, USER_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(stripe);
        }

        @Test
        void cancelledOrder_cannotBePaid() {
            OrderEntity order = pendingOrder();
            order.cancel();
            when(orderRepository.findByIdAndUserIdForUpdate(ORDER_ID, USER_ID)).thenReturn(Optional.of(order));

            assertThatThrownBy(() -> service.startCheckout(ORDER_ID, USER_ID))
                    .isInstanceOf(ResourceConflictException.class);
            verifyNoInteractions(stripe);
        }

        @Test
        void firstCheckout_createsASession_andRemembersItOnTheOrder() {
            OrderEntity order = pendingOrder();
            when(orderRepository.findByIdAndUserIdForUpdate(ORDER_ID, USER_ID)).thenReturn(Optional.of(order));
            when(stripe.createCheckoutSession(order)).thenReturn(session("cs_1", "open", "unpaid"));

            CheckoutResponse response = service.startCheckout(ORDER_ID, USER_ID);

            assertThat(response.checkoutUrl()).isEqualTo("https://checkout.stripe.com/cs_1");
            assertThat(order.getStripeSessionId()).isEqualTo("cs_1");
        }

        @Test
        void openSession_isReused_insteadOfCreatingASecondPayablePage() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_1");
            when(orderRepository.findByIdAndUserIdForUpdate(ORDER_ID, USER_ID)).thenReturn(Optional.of(order));
            when(stripe.retrieveSession("cs_1")).thenReturn(session("cs_1", "open", "unpaid"));

            CheckoutResponse response = service.startCheckout(ORDER_ID, USER_ID);

            assertThat(response.checkoutUrl()).isEqualTo("https://checkout.stripe.com/cs_1");
            verify(stripe, never()).createCheckoutSession(any());
        }

        @Test
        void expiredSession_isReplacedByAFreshOne() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_old");
            when(orderRepository.findByIdAndUserIdForUpdate(ORDER_ID, USER_ID)).thenReturn(Optional.of(order));
            when(stripe.retrieveSession("cs_old")).thenReturn(session("cs_old", "expired", "unpaid"));
            when(stripe.createCheckoutSession(order)).thenReturn(session("cs_new", "open", "unpaid"));

            service.startCheckout(ORDER_ID, USER_ID);

            assertThat(order.getStripeSessionId()).isEqualTo("cs_new");
        }

        @Test
        void stripeFailsWhileCreating_theErrorBubblesUp_andNoSessionIsSaved() {
            OrderEntity order = pendingOrder();
            when(orderRepository.findByIdAndUserIdForUpdate(ORDER_ID, USER_ID)).thenReturn(Optional.of(order));
            when(stripe.createCheckoutSession(order))
                    .thenThrow(new PaymentProviderException("Stripe could not create a checkout session", null));

            assertThatThrownBy(() -> service.startCheckout(ORDER_ID, USER_ID))
                    .isInstanceOf(PaymentProviderException.class);
            assertThat(order.getStripeSessionId()).isNull();
        }

        @Test
        void completedSession_meansThePaymentIsAlreadyOnItsWay() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_1");
            when(orderRepository.findByIdAndUserIdForUpdate(ORDER_ID, USER_ID)).thenReturn(Optional.of(order));
            when(stripe.retrieveSession("cs_1")).thenReturn(session("cs_1", "complete", "paid"));

            assertThatThrownBy(() -> service.startCheckout(ORDER_ID, USER_ID))
                    .isInstanceOf(ResourceConflictException.class);
            verify(stripe, never()).createCheckoutSession(any());
        }
    }

    @Nested
    class Webhook {

        private void stripeSays(String eventType, Session session) {
            Event event = event(eventType);
            when(stripe.verifyWebhook("payload", "sig")).thenReturn(event);
            when(stripe.extractSessionId(event)).thenReturn(session.getId());
            when(stripe.retrieveSession(session.getId())).thenReturn(session);
        }

        @Test
        void invalidSignature_stopsEverything_beforeAnyLookup() {
            when(stripe.verifyWebhook("payload", "sig")).thenThrow(new InvalidWebhookSignatureException());

            assertThatThrownBy(() -> service.handleStripeWebhook("payload", "sig"))
                    .isInstanceOf(InvalidWebhookSignatureException.class);
            verify(stripe, never()).retrieveSession(any());
            verifyNoInteractions(orderRepository);
        }

        @Test
        void unrelatedEvents_areIgnored() {
            when(stripe.verifyWebhook("payload", "sig")).thenReturn(event("customer.created"));

            service.handleStripeWebhook("payload", "sig");

            verify(stripe, never()).retrieveSession(any());
            verifyNoInteractions(orderRepository);
        }

        @Test
        void paidSession_marksThePendingOrderPaid() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_1");
            stripeSays("checkout.session.completed", session("cs_1", "complete", "paid"));
            when(orderRepository.findByStripeSessionIdForUpdate("cs_1")).thenReturn(Optional.of(order));

            service.handleStripeWebhook("payload", "sig");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
            verify(stripe, never()).refund(any(), any());
        }

        @Test
        void sameEventTwice_changesNothingTheSecondTime() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_1");
            order.markPaid();
            stripeSays("checkout.session.completed", session("cs_1", "complete", "paid"));
            when(orderRepository.findByStripeSessionIdForUpdate("cs_1")).thenReturn(Optional.of(order));

            service.handleStripeWebhook("payload", "sig");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
            verify(stripe, never()).refund(any(), any());
        }

        @Test
        void paymentForACancelledOrder_isRefunded() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_1");
            order.cancel();
            stripeSays("checkout.session.completed", session("cs_1", "complete", "paid"));
            when(orderRepository.findByStripeSessionIdForUpdate("cs_1")).thenReturn(Optional.of(order));

            service.handleStripeWebhook("payload", "sig");

            verify(stripe).refund("pi_cs_1", "refund-order-42");
            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        }

        @Test
        void wrongAmount_isRefunded_andTheOrderStaysPending() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_1");
            Session paid = session("cs_1", "complete", "paid");
            paid.setAmountTotal(999L);
            stripeSays("checkout.session.completed", paid);
            when(orderRepository.findByStripeSessionIdForUpdate("cs_1")).thenReturn(Optional.of(order));

            service.handleStripeWebhook("payload", "sig");

            verify(stripe).refund("pi_cs_1", "refund-order-42");
            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        }

        @Test
        void asyncPaymentSucceeded_alsoMarksTheOrderPaid() {
            OrderEntity order = pendingOrder();
            order.attachStripeSession("cs_1");
            stripeSays("checkout.session.async_payment_succeeded", session("cs_1", "complete", "paid"));
            when(orderRepository.findByStripeSessionIdForUpdate("cs_1")).thenReturn(Optional.of(order));

            service.handleStripeWebhook("payload", "sig");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        }

        @Test
        void paidSessionThatBelongsToNoOrder_isIgnored_withoutRefundingOrFailing() {
            stripeSays("checkout.session.completed", session("cs_unknown", "complete", "paid"));
            when(orderRepository.findByStripeSessionIdForUpdate("cs_unknown")).thenReturn(Optional.empty());

            service.handleStripeWebhook("payload", "sig");

            verify(stripe, never()).refund(any(), any());
        }

        @Test
        void completedButNotYetPaid_waitsForTheAsyncEvent() {
            stripeSays("checkout.session.completed", session("cs_1", "complete", "unpaid"));

            service.handleStripeWebhook("payload", "sig");

            verifyNoInteractions(orderRepository);
        }
    }
}