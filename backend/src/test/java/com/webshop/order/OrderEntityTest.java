package com.webshop.order;

import com.webshop.common.exceptions.DomainValidationException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.product.Product;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.webshop.support.TestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderEntityTest {

    private static OrderEntity newOrder() {
        return new OrderEntity(withId(aUser().build(), 7L));
    }

    private static Product product(long id, String price) {
        return withId(aProduct().named("Product " + id).withPrice(price).build(), id);
    }

    @Nested
    class Placing {

        @Test
        void newOrder_isPending_withAZeroTotal() {
            OrderEntity order = newOrder();

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
            assertThat(order.getTotalAmount().toPlainString()).isEqualTo("0.00");
        }

        @Test
        void orderWithoutAUser_isRejected() {
            assertThatThrownBy(() -> new OrderEntity(null))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        void lines_addUpToTheTotal() {
            OrderEntity order = newOrder();

            order.addLine(product(1, "10.00"), 2);
            order.addLine(product(2, "5.50"), 1);

            assertThat(order.getOrderItems()).hasSize(2);
            assertThat(order.getTotalAmount()).isEqualByComparingTo("25.50");
        }

        @Test
        void aLine_snapshotsNameAndPrice_soLaterCatalogChangesDoNotRewriteHistory() {
            OrderEntity order = newOrder();
            Product shoe = product(1, "10.00");
            order.addLine(shoe, 2);

            shoe.changePrice(new BigDecimal("99.00"));
            shoe.rename("Renamed Shoe");

            OrderItem line = order.getOrderItems().getFirst();
            assertThat(line.getUnitPrice()).isEqualByComparingTo("10.00");
            assertThat(line.getProductName()).isEqualTo("Product 1");
            assertThat(line.lineTotal()).isEqualByComparingTo("20.00");
            assertThat(order.getTotalAmount()).isEqualByComparingTo("20.00");
        }

        @Test
        void nonPositiveQuantity_isRejected() {
            OrderEntity order = newOrder();

            assertThatThrownBy(() -> order.addLine(product(1, "10.00"), 0))
                    .isInstanceOf(DomainValidationException.class);
        }

        @Test
        void linesCannotBeAddedOnceTheOrderIsStored() {
            OrderEntity stored = withId(newOrder(), 42L);

            assertThatThrownBy(() -> stored.addLine(product(1, "10.00"), 1))
                    .isInstanceOf(ResourceConflictException.class);
        }

        @Test
        void linesCannotBeChangedFromOutside() {
            OrderEntity order = newOrder();
            order.addLine(product(1, "10.00"), 1);

            assertThatThrownBy(() -> order.getOrderItems().clear())
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Nested
    class Lifecycle {

        @Test
        void happyPath_pendingPaidShippedDelivered() {
            OrderEntity order = newOrder();

            order.markPaid();
            order.ship();
            order.deliver();

            assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        }

        @Test
        void skippingAStep_isRefused_andTheStatusStays() {
            OrderEntity order = newOrder();

            assertThatThrownBy(order::ship).isInstanceOf(ResourceConflictException.class);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        }

        @Test
        void customer_canCancelOnlyWhilePending() {
            OrderEntity pending = newOrder();
            pending.cancelByCustomer();
            assertThat(pending.getStatus()).isEqualTo(OrderStatus.CANCELLED);

            OrderEntity paid = newOrder();
            paid.markPaid();
            assertThatThrownBy(paid::cancelByCustomer).isInstanceOf(ResourceConflictException.class);
            assertThat(paid.getStatus()).isEqualTo(OrderStatus.PAID);
        }

        @Test
        void admin_canCancelAPaidOrder_butNotAShippedOne() {
            OrderEntity paid = newOrder();
            paid.markPaid();
            paid.cancel();
            assertThat(paid.getStatus()).isEqualTo(OrderStatus.CANCELLED);

            OrderEntity shipped = newOrder();
            shipped.markPaid();
            shipped.ship();
            assertThatThrownBy(shipped::cancel).isInstanceOf(ResourceConflictException.class);
        }

        @Test
        void cancelledOrder_cannotBeCancelledAgain() {
            OrderEntity order = newOrder();
            order.cancel();

            assertThatThrownBy(order::cancel).isInstanceOf(ResourceConflictException.class);
        }
    }

    @Nested
    class StripeSession {

        @Test
        void pendingOrder_remembersItsCheckoutSession() {
            OrderEntity order = newOrder();

            order.attachStripeSession("cs_test_1");

            assertThat(order.getStripeSessionId()).isEqualTo("cs_test_1");
        }

        @Test
        void aFreshSession_replacesAnExpiredOne() {
            OrderEntity order = newOrder();
            order.attachStripeSession("cs_test_expired");

            order.attachStripeSession("cs_test_fresh");

            assertThat(order.getStripeSessionId()).isEqualTo("cs_test_fresh");
        }

        @Test
        void cancelledOrder_cannotStartAPayment() {
            OrderEntity order = newOrder();
            order.cancel();

            assertThatThrownBy(() -> order.attachStripeSession("cs_test_1"))
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(order.getStripeSessionId()).isNull();
        }

        @Test
        void paidOrder_cannotStartASecondPayment() {
            OrderEntity order = newOrder();
            order.attachStripeSession("cs_test_1");
            order.markPaid();

            assertThatThrownBy(() -> order.attachStripeSession("cs_test_2"))
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(order.getStripeSessionId()).isEqualTo("cs_test_1");
        }

        @Test
        void missingOrBlankSessionId_isRejected() {
            OrderEntity order = newOrder();

            assertThatThrownBy(() -> order.attachStripeSession(null)).isInstanceOf(DomainValidationException.class);
            assertThatThrownBy(() -> order.attachStripeSession("")).isInstanceOf(DomainValidationException.class);
            assertThatThrownBy(() -> order.attachStripeSession("   ")).isInstanceOf(DomainValidationException.class);
            assertThat(order.getStripeSessionId()).isNull();
        }
    }
}