package com.webshop.cart;

import com.webshop.category.Category;
import com.webshop.common.exceptions.CartItemNotFoundException;
import com.webshop.common.exceptions.DomainValidationException;
import com.webshop.common.exceptions.InsufficientStockException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.product.Product;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.webshop.support.TestData.aProduct;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class CartTest {

    private static int quantityOf(Cart cart, Product product) {
        return cart.getItems()
                .stream()
                .filter(item -> item.getProduct().equals(product))
                .findFirst()
                .orElseThrow()
                .getQuantity();
    }

    private static Product product(long id, int stock) {
        return withId(aProduct().withPrice("10.00").withStock(stock).build(), id);
    }

    @Nested
    class Creation {

        @Test
        void userIdNull_rejected() {
            assertThatThrownBy(() -> new Cart(null))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessage("User ID is required");
        }

        @Test
        void newCart_accepted() {
            Cart cart = new Cart(1L);

            assertThat(cart).isNotNull();
            assertThat(cart.isEmpty()).isTrue();
            assertThat(cart.getUserId()).isEqualTo(1L);
        }
    }

    @Nested
    class AddItem {

        @Test
        void nullProduct_isRejected() {
            Cart cart = new Cart(1L);

            assertThatThrownBy(() -> cart.addItem(null, 10))
                    .isInstanceOf(DomainValidationException.class);
        }

        @Test
        void addNewItem_accepted() {
            Cart cart = new Cart(1L);
            Product product = product(1, 10);

            cart.addItem(product, 10);

            assertThat(cart.getItems().size()).isEqualTo(1);
            assertThat(quantityOf(cart, product)).isEqualTo(10);
        }

        @Test
        void addSameProductAgain_mergesIntoOne() {
            Cart cart = new Cart(1L);
            Product product = product(1, 10);

            cart.addItem(product, 4);
            cart.addItem(product, 5);

            assertThat(cart.getItems().size()).isEqualTo(1);
            assertThat(quantityOf(cart, product)).isEqualTo(9);
        }

        @Test
        void addItem_notEnoughStock_throwsInsufficientStockException() {
            Product product = product(1, 10);
            Cart cart = new Cart(1L);

            assertThatThrownBy(() -> cart.addItem(product, 11))
                    .isInstanceOf(InsufficientStockException.class)
                    .hasMessage("Not enough stock for: " + product.getName() + " (requested " + 11 + ", available " + 10 + ")");
        }

        @Test
        void addItem_exceedingMinimalQuantity_throwsDomainValidationException() {
            Category category = new Category("Running Shoes");
            Product product = new Product("Adidas Boston 13", "description", BigDecimal.TEN, 10, category);
            Cart cart = new Cart(1L);

            assertThatThrownBy(() -> cart.addItem(product, -1))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessage("Quantity must be between " + CartItem.MIN_QUANTITY + " and " + CartItem.MAX_QUANTITY);
        }

        @Test
        void addItem_exceedingMaximalQuantity_throwsDomainValidationException() {
            Product product = product(1, 10);
            Cart cart = new Cart(1L);

            assertThatThrownBy(() -> cart.addItem(product, CartItem.MAX_QUANTITY + 1))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessage("Quantity must be between " + CartItem.MIN_QUANTITY + " and " + CartItem.MAX_QUANTITY);
        }

        @Test
        void addItem_exceedingMaximalQuantityWithExistingQuantity_throwsDomainValidationException_andKeepsOriginalQuantity() {
            Product product = product(1, 10);
            Cart cart = new Cart(1L);

            cart.addItem(product, 10);

            assertThatThrownBy(() -> cart.addItem(product, CartItem.MAX_QUANTITY))
                    .isInstanceOf(DomainValidationException.class)
                    .hasMessage("You can have at most " + CartItem.MAX_QUANTITY + " of '" + product.getName() + "' in your cart");
            assertThat(quantityOf(cart, product)).isEqualTo(10);
        }

        @Test
        void archivedProduct_isRejected() {
            Cart cart = new Cart(1L);
            Product product = product(1, 10);
            product.archive();

            assertThatThrownBy(() -> cart.addItem(product, 10))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Product " + product.getId() + " is no longer available");
        }

        @Test
        void moreThanInStock_isRejected_includingWhenMerging() {
            Cart cart = new Cart(1L);
            Product product = product(1, 10);

            cart.addItem(product, 9);

            assertThatThrownBy(() -> cart.addItem(product, 2))
                    .isInstanceOf(InsufficientStockException.class);

            assertThat(quantityOf(cart, product)).isEqualTo(9);
        }

        @Test
        void exceedsCartMaximumUniqueProducts() {
            Cart cart = new Cart(1L);
            for (long id = 1; id <= Cart.MAX_DISTINCT_ITEMS; id++) {
                cart.addItem(product(id, 10), 1);
            }

            assertThatThrownBy(() -> cart.addItem(product(999, 10), 1))
                    .isInstanceOf(DomainValidationException.class);
            assertThat(cart.getItems()).hasSize(Cart.MAX_DISTINCT_ITEMS);
        }

        @Test
        void atTheLimit_addingMoreOfAnExistingProduct_isStillAllowed() {
            Cart cart = new Cart(1L);
            Product first = product(1, 10);
            cart.addItem(first, 1);
            for (long id = 2; id <= Cart.MAX_DISTINCT_ITEMS; id++) {
                cart.addItem(product(id, 10), 1);
            }

            cart.addItem(first, 1);

            assertThat(quantityOf(cart, first)).isEqualTo(2);
        }
    }

    @Nested
    class ChangingAndRemoving {
        @Test
        void changingTheQuantity_replacesIt() {
            Cart cart = new Cart(1L);
            Product shoe = product(1, 10);
            cart.addItem(shoe, 2);

            cart.changeItemQuantity(1L, 7);

            assertThat(quantityOf(cart, shoe)).isEqualTo(7);
        }

        @Test
        void changingAProductThatIsNotInTheCart_isNotFound() {
            Cart cart = new Cart(1L);

            assertThatThrownBy(() -> cart.changeItemQuantity(1L, 2))
                    .isInstanceOf(CartItemNotFoundException.class);
        }

        @Test
        void changingAboveStock_isRejected() {
            Cart cart = new Cart(1L);
            Product shoe = product(1, 5);
            cart.addItem(shoe, 2);

            assertThatThrownBy(() -> cart.changeItemQuantity(1L, 6))
                    .isInstanceOf(InsufficientStockException.class);
            assertThat(quantityOf(cart, shoe)).isEqualTo(2);
        }

        @Test
        void changingALineWhoseProductWasArchived_isRejected() {
            Cart cart = new Cart(1L);
            Product shoe = product(1, 5);
            cart.addItem(shoe, 2);
            shoe.archive();

            assertThatThrownBy(() -> cart.changeItemQuantity(1L, 1))
                    .isInstanceOf(ResourceConflictException.class);
        }

        @Test
        void removingAnItem_reportsWhetherSomethingWasRemoved() {
            Cart cart = new Cart(1L);
            cart.addItem(product(1, 10), 1);

            assertThat(cart.removeItem(1L)).isTrue();
            assertThat(cart.removeItem(1L)).isFalse();
            assertThat(cart.isEmpty()).isTrue();
        }

        @Test
        void clearing_removesEverything() {
            Cart cart = new Cart(1L);
            cart.addItem(product(1, 10), 1);
            cart.addItem(product(2, 10), 1);

            cart.clear();

            assertThat(cart.isEmpty()).isTrue();
        }
    }

    @Test
    void itemsCannotBeChangedFromOutside() {
        Cart cart = new Cart(1L);
        cart.addItem(product(1, 10), 1);

        assertThatThrownBy(() -> cart.getItems().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void lineTotal_isUnitPriceTimesQuantity() {
        Cart cart = new Cart(1L);
        cart.addItem(product(1, 10), 3);

        assertThat(cart.getItems().getFirst().lineTotal()).isEqualByComparingTo("30.00");
    }
}
