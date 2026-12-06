package com.webshop.order;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import com.webshop.support.WithMockPrincipal;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(OrderController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class OrderControllerTest {

    private static final String ORDERS = "/api/v1/orders";
    private static final Instant PLACED = Instant.parse("2026-11-26T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    private static OrderResponse order(OrderStatus status) {
        OrderItemResponse line = new OrderItemResponse(3L, "Trail Runner", new BigDecimal("99.90"), 2,
                new BigDecimal("199.80"));
        return new OrderResponse(42L, status, new BigDecimal("199.80"), PLACED, PLACED, List.of(line));
    }

    @Test
    void anonymous_cannotPlaceOrReadOrders() throws Exception {
        mockMvc.perform(post(ORDERS)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ORDERS)).andExpect(status().isUnauthorized());

        verifyNoInteractions(orderService);
    }

    @Nested
    @WithMockPrincipal(id = 7)
    class AsCustomer {

        @Test
        void placingAnOrder_answers201_withTheLocationOfTheNewOrder() throws Exception {
            when(orderService.createOrder(7L)).thenReturn(order(OrderStatus.PENDING));

            mockMvc.perform(post(ORDERS))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", "http://localhost/api/v1/orders/42"))
                    .andExpect(jsonPath("$.id").value(42))
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.items[0].productName").value("Trail Runner"))
                    .andExpect(jsonPath("$.createdAt").value("2026-11-26T10:00:00Z"));
        }

        @Test
        void checkingOutAnEmptyCart_isAConflict() throws Exception {
            when(orderService.createOrder(7L)).thenThrow(new ResourceConflictException("Cannot check out an empty cart"));

            mockMvc.perform(post(ORDERS))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Cannot check out an empty cart"));
        }

        @Test
        void listingOrders_usesTheUserFromTheToken_andTheFilter() throws Exception {
            when(orderService.getOrdersForUser(eq(7L), any(OrderFilter.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(order(OrderStatus.PAID)), PageRequest.of(0, 20), 1));

            mockMvc.perform(get(ORDERS).param("status", "PAID").param("minTotal", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].status").value("PAID"))
                    .andExpect(jsonPath("$.page.totalElements").value(1));

            verify(orderService).getOrdersForUser(eq(7L),
                    argThat(filter -> filter.status() == OrderStatus.PAID
                            && filter.minTotal().compareTo(new BigDecimal("100")) == 0),
                    any(Pageable.class));
        }

        @Test
        void negativeMinTotal_isRejectedWith400() throws Exception {
            mockMvc.perform(get(ORDERS).param("minTotal", "-1"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(orderService);
        }

        @Test
        void unknownStatus_isRejectedWith400() throws Exception {
            mockMvc.perform(get(ORDERS).param("status", "LOST"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(orderService);
        }

        @Test
        void readsOneOrder_scopedToTheUserInTheToken() throws Exception {
            when(orderService.getOrder(42L, 7L)).thenReturn(order(OrderStatus.PENDING));

            mockMvc.perform(get(ORDERS + "/42"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(42));
        }

        @Test
        void someoneElsesOrder_isAnswered404() throws Exception {
            when(orderService.getOrder(42L, 7L)).thenThrow(new ResourceNotFoundException("Order not found with ID: 42"));

            mockMvc.perform(get(ORDERS + "/42"))
                    .andExpect(status().isNotFound());
        }

        @Test
        void cancelsTheirOwnOrder() throws Exception {
            when(orderService.cancelOrder(42L, 7L)).thenReturn(order(OrderStatus.CANCELLED));

            mockMvc.perform(post(ORDERS + "/42/cancel"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
        }

        @Test
        void nonPositiveOrderId_isRejectedWith400() throws Exception {
            mockMvc.perform(get(ORDERS + "/0")).andExpect(status().isBadRequest());
            mockMvc.perform(post(ORDERS + "/-1/cancel")).andExpect(status().isBadRequest());

            verifyNoInteractions(orderService);
        }

        @Test
        void unexpectedErrors_hideInternalDetails() throws Exception {
            when(orderService.createOrder(7L))
                    .thenThrow(new IllegalStateException("SQL: select * from orders where secret_column = ..."));

            mockMvc.perform(post(ORDERS))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.message").value("An unexpected server error occurred"));
        }
    }
}
