package com.webshop.order;

import com.webshop.cart.Cart;
import com.webshop.cart.CartRepository;
import com.webshop.common.exceptions.BadRequestException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.product.ProductRepository;
import com.webshop.user.UserRepository;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long ORDER_ID = 42L;
    private static final Pageable FIRST_PAGE = PageRequest.of(0, 20);
    private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant FEB = Instant.parse("2026-02-01T00:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CartRepository cartRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private OrderServiceImpl service;

    private static OrderEntity pendingOrder() {
        return withId(new OrderEntity(withId(aUser().build(), USER_ID)), ORDER_ID);
    }

    private static OrderFilter dates(Instant from, Instant to) {
        return new OrderFilter(null, from, to, null, null);
    }

    private Pageable capturedAdminPageable() {
        ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
        verify(orderRepository).findAll(ArgumentMatchers.<Specification<OrderEntity>>any(), used.capture());
        return used.getValue();
    }

    @Nested
    class Checkout {

        @Test
        void userWithoutACart_cannotCheckOut() {
            when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createOrder(USER_ID))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Cannot check out an empty cart");
            verifyNoInteractions(orderRepository, productRepository);
        }

        @Test
        void emptyCart_cannotBeCheckedOut() {
            when(cartRepository.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(new Cart(USER_ID)));
            when(cartRepository.findProductIdsByUserId(USER_ID)).thenReturn(List.of());

            assertThatThrownBy(() -> service.createOrder(USER_ID))
                    .isInstanceOf(ResourceConflictException.class);
            verifyNoInteractions(orderRepository, productRepository);
        }
    }

    @Nested
    class Searching {

        @Test
        void dateRangeMustMoveForward() {
            assertThatThrownBy(() -> service.getOrdersForUser(USER_ID, dates(FEB, JAN), FIRST_PAGE))
                    .isInstanceOf(BadRequestException.class);
            assertThatThrownBy(() -> service.getOrdersForUser(USER_ID, dates(JAN, JAN), FIRST_PAGE))
                    .isInstanceOf(BadRequestException.class);
            verifyNoInteractions(orderRepository);
        }

        @Test
        void minTotalAboveMaxTotal_isRejected() {
            OrderFilter upsideDown = new OrderFilter(null, null, null, new BigDecimal("50"), new BigDecimal("10"));

            assertThatThrownBy(() -> service.getOrdersForUser(USER_ID, upsideDown, FIRST_PAGE))
                    .isInstanceOf(BadRequestException.class);
            verifyNoInteractions(orderRepository);
        }

        @Test
        void sortingByAFieldOutsideTheAllowList_isRejected() {
            Pageable sneaky = PageRequest.of(0, 20, Sort.by("user.passwordHash"));

            assertThatThrownBy(() -> service.adminSearch(null, sneaky))
                    .isInstanceOf(BadRequestException.class);
            verifyNoInteractions(orderRepository);
        }

        @Test
        void withoutSort_newestOrdersComeFirst_withIdAsTieBreaker() {
            when(orderRepository.findAll(ArgumentMatchers.<Specification<OrderEntity>>any(), any(Pageable.class)))
                    .thenReturn(Page.empty());

            service.adminSearch(null, FIRST_PAGE);

            Sort sort = capturedAdminPageable().getSort();
            assertThat(sort.getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
            assertThat(sort.getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.ASC);
        }

        @Test
        void anotherUsersOrder_looksExactlyLikeAMissingOne() {
            when(orderRepository.findWithItemsByIdAndUserId(ORDER_ID, 8L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getOrder(ORDER_ID, 8L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Order not found with ID: " + ORDER_ID);
        }
    }

    @Nested
    class AdminTransitions {

        @Test
        void markingAPendingOrderPaid_changesItsStatus() {
            when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(pendingOrder()));

            OrderAdminResponse response = service.markOrderPaid(ORDER_ID);

            assertThat(response.status()).isEqualTo(OrderStatus.PAID);
            assertThat(response.userId()).isEqualTo(USER_ID);
        }

        @Test
        void shippingAnUnpaidOrder_isAConflict() {
            when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(pendingOrder()));

            assertThatThrownBy(() -> service.shipOrder(ORDER_ID))
                    .isInstanceOf(ResourceConflictException.class);
        }

        @Test
        void unknownOrder_isNotFound() {
            when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deliverOrder(ORDER_ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }
}
