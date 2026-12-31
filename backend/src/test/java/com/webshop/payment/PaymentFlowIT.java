package com.webshop.payment;

import com.stripe.model.Event;
import com.stripe.model.checkout.Session;
import com.webshop.order.OrderEntity;
import com.webshop.order.OrderRepository;
import com.webshop.order.OrderStatus;
import com.webshop.support.Fixtures;
import com.webshop.support.IntegrationTest;
import com.webshop.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentFlowIT extends IntegrationTest {

    private static final String WEBHOOK = "/api/v1/payments/stripe/webhook";
    private static final String SIGNATURE = "t=1,v1=signature-is-checked-by-the-mocked-gateway";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private Fixtures fixtures;

    @MockitoBean
    private StripeGateway stripe;

    private static Session paidSession(String sessionId, OrderEntity order) {
        Session session = new Session();
        session.setId(sessionId);
        session.setStatus("complete");
        session.setPaymentStatus("paid");
        session.setAmountTotal(StripeGateway.toCents(order.getTotalAmount()));
        session.setCurrency("eur");
        session.setPaymentIntent("pi_" + sessionId);
        return session;
    }

    private OrderEntity pendingOrderWithSession(String sessionId) {
        OrderEntity order = fixtures.order(fixtures.user(), fixtures.product(10), 2);
        order.attachStripeSession(sessionId);
        return orderRepository.saveAndFlush(order);
    }

    private void stripeReportsPaid(String sessionId, OrderEntity order) {
        Event event = new Event();
        event.setId("evt_" + sessionId);
        event.setType("checkout.session.completed");
        when(stripe.verifyWebhook(anyString(), eq(SIGNATURE))).thenReturn(event);
        when(stripe.extractSessionId(event)).thenReturn(sessionId);
        when(stripe.retrieveSession(sessionId)).thenReturn(paidSession(sessionId, order));
    }

    private void stripeCallsTheWebhook() throws Exception {
        mockMvc.perform(post(WEBHOOK)
                        .header("Stripe-Signature", SIGNATURE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_test\"}"))
                .andExpect(status().isOk());
    }

    private OrderStatus statusInDatabase(OrderEntity order) {
        return orderRepository.findById(order.getId()).orElseThrow().getStatus();
    }

    @Test
    void paidWebhook_withoutAnyJwt_marksTheOrderPaid_inTheDatabase() throws Exception {
        OrderEntity order = pendingOrderWithSession("cs_it_paid");
        stripeReportsPaid("cs_it_paid", order);

        stripeCallsTheWebhook();

        assertThat(statusInDatabase(order)).isEqualTo(OrderStatus.PAID);
        verify(stripe, never()).refund(any(), any());
    }

    @Test
    void sameWebhookDeliveredTwice_leavesTheOrderPaid_andNeverRefunds() throws Exception {
        OrderEntity order = pendingOrderWithSession("cs_it_twice");
        stripeReportsPaid("cs_it_twice", order);

        stripeCallsTheWebhook();
        stripeCallsTheWebhook();

        assertThat(statusInDatabase(order)).isEqualTo(OrderStatus.PAID);
        verify(stripe, never()).refund(any(), any());
    }

    @Test
    void paymentForAnOrderCancelledMeanwhile_isRefunded_andTheOrderStaysCancelled() throws Exception {
        OrderEntity order = pendingOrderWithSession("cs_it_cancelled");
        jdbc.update("UPDATE orders SET status = 'CANCELLED' WHERE id = ?", order.getId());
        stripeReportsPaid("cs_it_cancelled", order);

        stripeCallsTheWebhook();

        verify(stripe).refund("pi_cs_it_cancelled", "refund-order-" + order.getId());
        assertThat(statusInDatabase(order)).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void doubleClick_twoConcurrentCheckouts_createExactlyOneStripeSession() throws Exception {
        User ana = fixtures.user();
        OrderEntity order = fixtures.order(ana, fixtures.product(10), 1);

        Session open = new Session();
        open.setId("cs_it_race");
        open.setStatus("open");
        open.setUrl("https://checkout.stripe.com/c/pay/cs_it_race");
        when(stripe.createCheckoutSession(any())).thenAnswer(invocation -> {
            Thread.sleep(300);
            return open;
        });
        when(stripe.retrieveSession("cs_it_race")).thenReturn(open);

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<CheckoutResponse>> clicks = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Callable<CheckoutResponse> click = () -> {
                    go.await();
                    return asUser(() -> paymentService.startCheckout(order.getId(), ana.getId()));
                };
                clicks.add(pool.submit(click));
            }
            go.countDown();

            for (Future<CheckoutResponse> click : clicks) {
                assertThat(click.get(15, TimeUnit.SECONDS).checkoutUrl()).isEqualTo(open.getUrl());
            }
        } finally {
            pool.shutdownNow();
        }

        verify(stripe, times(1)).createCheckoutSession(any());
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStripeSessionId())
                .isEqualTo("cs_it_race");
    }
}