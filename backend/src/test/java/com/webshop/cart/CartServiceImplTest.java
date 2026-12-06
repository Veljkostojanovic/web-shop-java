package com.webshop.cart;

import com.webshop.common.exceptions.CartItemNotFoundException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.product.Product;
import com.webshop.product.ProductRepository;
import com.webshop.product.ProductStatus;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static com.webshop.support.TestData.aProduct;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long PRODUCT_ID = 3L;

    @Mock
    private CartRepository cartRepository;

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private CartServiceImpl service;

    private static Product product() {
        return withId(aProduct().withStock(10).build(), PRODUCT_ID);
    }

    private void givenExistingCart(Cart cart) {
        when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(cart));
        when(cartRepository.findWithItemsByUserId(USER_ID)).thenReturn(Optional.of(cart));
    }

    @Test
    void userWithoutACart_seesAnEmptyCart() {
        when(cartRepository.findWithItemsByUserId(USER_ID)).thenReturn(Optional.empty());

        CartResponse cart = service.getCart(USER_ID);

        assertThat(cart.items()).isEmpty();
        assertThat(cart.checkoutReady()).isFalse();
    }

    @Nested
    class AddingProducts {

        @Test
        void firstAdd_createsTheCart_withAnInsertThatIsSafeUnderConcurrency() {
            Cart cart = new Cart(USER_ID);
            when(cartRepository.findByUserIdForUpdate(USER_ID))
                    .thenReturn(Optional.empty(), Optional.of(cart));
            when(cartRepository.findWithItemsByUserId(USER_ID)).thenReturn(Optional.of(cart));
            when(productRepository.findByIdAndStatus(PRODUCT_ID, ProductStatus.ACTIVE))
                    .thenReturn(Optional.of(product()));

            CartResponse response = service.addProductToCart(USER_ID, PRODUCT_ID, 2);

            verify(cartRepository).insertIfAbsent(USER_ID);
            assertThat(response.items()).hasSize(1);
            assertThat(response.totalQuantity()).isEqualTo(2);
        }

        @Test
        void existingCart_isLockedAndReused_withoutAnotherInsert() {
            givenExistingCart(new Cart(USER_ID));
            when(productRepository.findByIdAndStatus(PRODUCT_ID, ProductStatus.ACTIVE))
                    .thenReturn(Optional.of(product()));

            service.addProductToCart(USER_ID, PRODUCT_ID, 1);

            verify(cartRepository, never()).insertIfAbsent(anyLong());
        }

        @Test
        void unknownOrArchivedProduct_isNotFound_andTheCartStaysEmpty() {
            Cart cart = new Cart(USER_ID);
            givenExistingCart(cart);
            when(productRepository.findByIdAndStatus(PRODUCT_ID, ProductStatus.ACTIVE))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.addProductToCart(USER_ID, PRODUCT_ID, 1))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThat(cart.isEmpty()).isTrue();
        }
    }

    @Nested
    class ChangingTheCart {

        @Test
        void updatingWithoutACart_isNotFound() {
            when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateItemQuantity(USER_ID, PRODUCT_ID, 2))
                    .isInstanceOf(CartItemNotFoundException.class);
        }

        @Test
        void updatingAnExistingLine_changesItsQuantity() {
            Cart cart = new Cart(USER_ID);
            cart.addItem(product(), 1);
            givenExistingCart(cart);

            CartResponse response = service.updateItemQuantity(USER_ID, PRODUCT_ID, 4);

            assertThat(response.totalQuantity()).isEqualTo(4);
        }

        @Test
        void removingWithoutACart_returnsAnEmptyCart_withoutLoadingAnything() {
            when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.empty());

            CartResponse response = service.removeItemFromCart(USER_ID, PRODUCT_ID);

            assertThat(response.items()).isEmpty();
            verify(cartRepository, never()).findWithItemsByUserId(anyLong());
        }

        @Test
        void removingAnItem_returnsTheRemainingCart() {
            Cart cart = new Cart(USER_ID);
            cart.addItem(product(), 1);
            givenExistingCart(cart);

            CartResponse response = service.removeItemFromCart(USER_ID, PRODUCT_ID);

            assertThat(response.items()).isEmpty();
        }

        @Test
        void clearingWithoutACart_isANoOp() {
            when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.empty());

            service.clearCart(USER_ID);

            verify(cartRepository, never()).findWithItemsByUserId(anyLong());
        }

        @Test
        void clearing_removesEveryLine() {
            Cart cart = new Cart(USER_ID);
            cart.addItem(product(), 2);
            givenExistingCart(cart);

            service.clearCart(USER_ID);

            assertThat(cart.isEmpty()).isTrue();
        }
    }
}
