package com.webshop.cart;

import com.webshop.common.exceptions.InsufficientStockException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.product.Product;
import com.webshop.support.Fixtures;
import com.webshop.support.IntegrationTest;
import com.webshop.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CartServiceIT extends IntegrationTest {

    @Autowired
    private CartService cartService;

    @Autowired
    private CartRepository cartRepository;

    @Autowired
    private Fixtures fixtures;

    private Cart storedCart(User user) {
        return cartRepository.findWithItemsByUserId(user.getId()).orElseThrow();
    }

    @Test
    void anonymousCallers_areRefused() {
        User ana = fixtures.user();
        Product shoe = fixtures.product(10);

        assertThatThrownBy(() -> cartService.addProductToCart(ana.getId(), shoe.getId(), 1))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
        assertThat(cartRepository.count()).isZero();
    }

    @Test
    @WithMockUser
    void addingTheSameProductTwice_isStoredAsOneLine() {
        User ana = fixtures.user();
        Product shoe = fixtures.product(10);

        cartService.addProductToCart(ana.getId(), shoe.getId(), 2);
        CartResponse response = cartService.addProductToCart(ana.getId(), shoe.getId(), 3);

        assertThat(response.items()).hasSize(1);
        assertThat(response.totalQuantity()).isEqualTo(5);
        assertThat(storedCart(ana).getItems()).singleElement()
                .satisfies(item -> assertThat(item.getQuantity()).isEqualTo(5));
    }

    @Test
    @WithMockUser
    void archivedProduct_cannotBeAdded_andTheFailedCallLeavesNoCartBehind() {
        User ana = fixtures.user();
        Product old = fixtures.archivedProduct(fixtures.category());

        assertThatThrownBy(() -> cartService.addProductToCart(ana.getId(), old.getId(), 1))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(cartRepository.count()).isZero();
    }

    @Test
    @WithMockUser
    void addingMoreThanInStock_isRefused_andNothingIsStored() {
        User ana = fixtures.user();
        Product shoe = fixtures.product(2);

        assertThatThrownBy(() -> cartService.addProductToCart(ana.getId(), shoe.getId(), 3))
                .isInstanceOf(InsufficientStockException.class);
        assertThat(cartRepository.count()).isZero();
    }

    @Test
    @WithMockUser
    void updateRemoveAndClear_areStored() {
        User ana = fixtures.user();
        Product shoe = fixtures.product(10);
        Product bag = fixtures.product(10);
        fixtures.cartWith(ana, shoe, 1);
        cartService.addProductToCart(ana.getId(), bag.getId(), 1);

        cartService.updateItemQuantity(ana.getId(), shoe.getId(), 4);
        assertThat(cartService.getCart(ana.getId()).totalQuantity()).isEqualTo(5);

        cartService.removeItemFromCart(ana.getId(), bag.getId());
        assertThat(storedCart(ana).getItems()).singleElement()
                .satisfies(item -> assertThat(item.getQuantity()).isEqualTo(4));

        cartService.clearCart(ana.getId());
        assertThat(storedCart(ana).isEmpty()).isTrue();
    }

    @Test
    @WithMockUser
    void usersOnlyEverSeeTheirOwnCart() {
        User ana = fixtures.user();
        User bob = fixtures.user();
        fixtures.cartWith(ana, fixtures.product(10), 2);

        assertThat(cartService.getCart(bob.getId()).items()).isEmpty();
        assertThat(cartService.getCart(ana.getId()).totalQuantity()).isEqualTo(2);
    }

    @Test
    void twoFirstAddsAtTheSameTime_createOneCartWithBothItems() throws Exception {
        User ana = fixtures.user();
        Product shoe = fixtures.product(10);
        Product bag = fixtures.product(10);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            Future<CartResponse> addShoe = pool.submit(() -> {
                go.await();
                return asUser(() -> cartService.addProductToCart(ana.getId(), shoe.getId(), 1));
            });
            Future<CartResponse> addBag = pool.submit(() -> {
                go.await();
                return asUser(() -> cartService.addProductToCart(ana.getId(), bag.getId(), 1));
            });

            go.countDown();
            addShoe.get(10, TimeUnit.SECONDS);
            addBag.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(cartRepository.count()).isEqualTo(1);
        assertThat(storedCart(ana).getItems()).hasSize(2);
    }
}
