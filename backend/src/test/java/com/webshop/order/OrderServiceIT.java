package com.webshop.order;

import com.webshop.cart.CartRepository;
import com.webshop.cart.CartService;
import com.webshop.common.exceptions.InsufficientStockException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.product.Product;
import com.webshop.product.ProductRepository;
import com.webshop.support.Fixtures;
import com.webshop.support.IntegrationTest;
import com.webshop.user.User;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderServiceIT extends IntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CartRepository cartRepository;

    @Autowired
    private CartService cartService;

    @Autowired
    private Fixtures fixtures;

    private int stockOf(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }

    private int cartQuantityOf(User user) {
        return cartRepository.findWithItemsByUserId(user.getId()).orElseThrow().getItems().stream()
                .mapToInt(item -> item.getQuantity())
                .sum();
    }

    private void markPaid(Long orderId) {
        jdbc.update("UPDATE orders SET status = 'PAID' WHERE id = ?", orderId);
    }

    private void adjustStock(Product product, int delta) {
        Product fresh = productRepository.findById(product.getId()).orElseThrow();
        fresh.adjustStock(delta);
        productRepository.saveAndFlush(fresh);
    }

    @Test
    void twoCustomersRacingForTheLastItem_onlyOneGetsIt() throws Exception {
        Product lastOne = fixtures.product(1);
        User ana = fixtures.user();
        User bob = fixtures.user();
        fixtures.cartWith(ana, lastOne, 1);
        fixtures.cartWith(bob, lastOne, 1);

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<OrderResponse>> attempts = new ArrayList<>();
        try {
            for (User customer : List.of(ana, bob)) {
                Callable<OrderResponse> checkout = () -> {
                    go.await();
                    return asUser(() -> orderService.createOrder(customer.getId()));
                };
                attempts.add(pool.submit(checkout));
            }
            go.countDown();

            int succeeded = 0;
            int outOfStock = 0;
            for (Future<OrderResponse> attempt : attempts) {
                try {
                    attempt.get(15, TimeUnit.SECONDS);
                    succeeded++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(InsufficientStockException.class);
                    outOfStock++;
                }
            }

            assertThat(succeeded).isEqualTo(1);
            assertThat(outOfStock).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        assertThat(stockOf(lastOne)).isZero();
        assertThat(orderRepository.count()).isEqualTo(1);
    }

    @Nested
    @WithMockUser
    class Checkout {

        @Test
        void movesTheCartIntoAnOrder_takesTheStock_andEmptiesTheCart() {
            User ana = fixtures.user();
            Product shoe = fixtures.product(10);
            fixtures.cartWith(ana, shoe, 2);

            OrderResponse order = orderService.createOrder(ana.getId());

            assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
            assertThat(order.totalAmount()).isEqualByComparingTo("199.80");
            assertThat(order.items()).singleElement()
                    .satisfies(line -> assertThat(line.quantity()).isEqualTo(2));
            assertThat(stockOf(shoe)).isEqualTo(8);
            assertThat(cartQuantityOf(ana)).isZero();
        }

        @Test
        void theOrderKeepsThePricePaid_evenWhenTheCatalogChangesLater() {
            User ana = fixtures.user();
            Product shoe = fixtures.product(10);
            fixtures.cartWith(ana, shoe, 1);
            OrderResponse order = orderService.createOrder(ana.getId());

            Product fresh = productRepository.findById(shoe.getId()).orElseThrow();
            fresh.changePrice(new BigDecimal("10.00"));
            productRepository.saveAndFlush(fresh);

            OrderResponse reloaded = orderService.getOrder(order.id(), ana.getId());
            assertThat(reloaded.items().getFirst().unitPrice()).isEqualByComparingTo("99.90");
            assertThat(reloaded.totalAmount()).isEqualByComparingTo("99.90");
        }

        @Test
        void notEnoughStockAnymore_failsTheWholeCheckout_andChangesNothing() {
            User ana = fixtures.user();
            Product shoe = fixtures.product(5);
            fixtures.cartWith(ana, shoe, 3);
            adjustStock(shoe, -3);

            assertThatThrownBy(() -> orderService.createOrder(ana.getId()))
                    .isInstanceOf(InsufficientStockException.class);

            assertThat(orderRepository.count()).isZero();
            assertThat(stockOf(shoe)).isEqualTo(2);
            assertThat(cartQuantityOf(ana)).isEqualTo(3);
        }

        @Test
        void oneBadLine_rollsBackTheStockAlreadyTakenForTheGoodLines() {
            User ana = fixtures.user();
            Product plenty = fixtures.product(10);
            Product scarce = fixtures.product(5);
            fixtures.cartWith(ana, plenty, 1);
            cartService.addProductToCart(ana.getId(), scarce.getId(), 3);
            adjustStock(scarce, -3);

            assertThatThrownBy(() -> orderService.createOrder(ana.getId()))
                    .isInstanceOf(InsufficientStockException.class);

            assertThat(stockOf(plenty)).isEqualTo(10);
            assertThat(stockOf(scarce)).isEqualTo(2);
            assertThat(orderRepository.count()).isZero();
        }

        @Test
        void productArchivedAfterItWasAddedToTheCart_blocksCheckout() {
            User ana = fixtures.user();
            Product shoe = fixtures.product(10);
            fixtures.cartWith(ana, shoe, 1);
            Product fresh = productRepository.findById(shoe.getId()).orElseThrow();
            fresh.archive();
            productRepository.saveAndFlush(fresh);

            assertThatThrownBy(() -> orderService.createOrder(ana.getId()))
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(orderRepository.count()).isZero();
            assertThat(cartQuantityOf(ana)).isEqualTo(1);
        }

        @Test
        void emptyCart_cannotBeCheckedOut() {
            User ana = fixtures.user();

            assertThatThrownBy(() -> orderService.createOrder(ana.getId()))
                    .isInstanceOf(ResourceConflictException.class);
        }
    }

    @Nested
    @WithMockUser
    class CustomerActions {

        @Test
        void cancellingAPendingOrder_putsTheStockBack() {
            User ana = fixtures.user();
            Product shoe = fixtures.product(10);
            fixtures.cartWith(ana, shoe, 3);
            OrderResponse order = orderService.createOrder(ana.getId());

            OrderResponse cancelled = orderService.cancelOrder(order.id(), ana.getId());

            assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(stockOf(shoe)).isEqualTo(10);
        }

        @Test
        void aPaidOrder_canNoLongerBeCancelledByTheCustomer_andStockIsUntouched() {
            User ana = fixtures.user();
            Product shoe = fixtures.product(10);
            fixtures.cartWith(ana, shoe, 2);
            OrderResponse order = orderService.createOrder(ana.getId());
            markPaid(order.id());

            assertThatThrownBy(() -> orderService.cancelOrder(order.id(), ana.getId()))
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(stockOf(shoe)).isEqualTo(8);
        }

        @Test
        void regularUser_cannotUseAdminActions() {
            OrderEntity order = fixtures.order(fixtures.user(), fixtures.product(10), 1);
            markPaid(order.getId());

            assertThatThrownBy(() -> orderService.shipOrder(order.getId()))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                    .isEqualTo(OrderStatus.PAID);
        }

        @Test
        void anotherCustomer_cannotSeeOrCancelTheOrder() {
            User ana = fixtures.user();
            User bob = fixtures.user();
            OrderEntity anasOrder = fixtures.order(ana, fixtures.product(10), 1);

            assertThatThrownBy(() -> orderService.getOrder(anasOrder.getId(), bob.getId()))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> orderService.cancelOrder(anasOrder.getId(), bob.getId()))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThat(orderRepository.findById(anasOrder.getId()).orElseThrow().getStatus())
                    .isEqualTo(OrderStatus.PENDING);
        }
    }

    @Nested
    @WithMockUser(roles = "ADMIN")
    class AdminActions {

        @Test
        void fullLifecycle_isStoredStepByStep() {
            OrderEntity order = fixtures.order(fixtures.user(), fixtures.product(10), 1);
            markPaid(order.getId());

            orderService.shipOrder(order.getId());
            orderService.deliverOrder(order.getId());

            assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                    .isEqualTo(OrderStatus.DELIVERED);
            assertThatThrownBy(() -> orderService.deliverOrder(order.getId()))
                    .isInstanceOf(ResourceConflictException.class);
        }

        @Test
        void adminCancellingAPaidOrder_putsTheStockBack() {
            User ana = fixtures.user();
            Product shoe = fixtures.product(10);
            fixtures.cartWith(ana, shoe, 4);
            OrderResponse order = orderService.createOrder(ana.getId());
            markPaid(order.id());

            orderService.cancelOrderAsAdmin(order.id());

            assertThat(stockOf(shoe)).isEqualTo(10);
        }
    }
}
