package com.webshop.cart;

import com.webshop.product.Product;
import org.junit.jupiter.api.Test;

import static com.webshop.support.TestData.aProduct;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;

class CartMapperTest {

    private static Product product(long id, String price, int stock) {
        return withId(aProduct().withPrice(price).withStock(stock).build(), id);
    }

    @Test
    void emptyCart_hasZeroTotal_withTwoDecimals_andIsNotReadyForCheckout() {
        CartResponse empty = CartMapper.emptyResponse();

        assertThat(empty.items()).isEmpty();
        assertThat(empty.totalQuantity()).isZero();
        assertThat(empty.totalPrice().toPlainString()).isEqualTo("0.00");
        assertThat(empty.checkoutReady()).isFalse();
    }

    @Test
    void totals_addUpEveryAvailableLine() {
        Cart cart = new Cart(7L);
        cart.addItem(product(1, "10.00", 10), 2);
        cart.addItem(product(2, "5.50", 10), 1);

        CartResponse response = CartMapper.toResponse(cart);

        assertThat(response.totalPrice()).isEqualByComparingTo("25.50");
        assertThat(response.totalQuantity()).isEqualTo(3);
        assertThat(response.checkoutReady()).isTrue();
        assertThat(response.items()).extracting(CartItemResponse::available).containsOnly(true);
    }

    @Test
    void productArchivedAfterAdding_isShownButNotCharged_andBlocksCheckout() {
        Cart cart = new Cart(7L);
        Product shoe = product(1, "10.00", 10);
        cart.addItem(shoe, 2);
        cart.addItem(product(2, "5.50", 10), 1);
        shoe.archive();

        CartResponse response = CartMapper.toResponse(cart);

        CartItemResponse archivedLine = response.items().getFirst();
        assertThat(archivedLine.available()).isFalse();
        assertThat(archivedLine.availableStock()).isZero();
        assertThat(response.totalPrice()).isEqualByComparingTo("5.50");
        assertThat(response.totalQuantity()).isEqualTo(3);
        assertThat(response.checkoutReady()).isFalse();
    }

    @Test
    void stockDroppingBelowTheQuantity_makesTheLineUnavailable() {
        Cart cart = new Cart(7L);
        Product shoe = product(1, "10.00", 5);
        cart.addItem(shoe, 3);
        shoe.adjustStock(-4);

        CartItemResponse line = CartMapper.toResponse(cart).items().getFirst();

        assertThat(line.available()).isFalse();
        assertThat(line.availableStock()).isEqualTo(1);
        assertThat(line.lineTotal()).isEqualByComparingTo("30.00");
    }
}
