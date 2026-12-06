package com.webshop.order;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import com.webshop.support.WithMockPrincipal;
import com.webshop.user.UserRole;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderAdminController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class OrderAdminControllerTest {

    private static final String ADMIN_ORDERS = "/api/v1/admin/orders";
    private static final Instant PLACED = Instant.parse("2026-11-26T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    private static OrderAdminResponse order(OrderStatus status) {
        return new OrderAdminResponse(42L, 7L, status, new BigDecimal("199.80"), PLACED, PLACED, List.of());
    }

    @Test
    void anonymous_isRejectedWith401() throws Exception {
        mockMvc.perform(get(ADMIN_ORDERS)).andExpect(status().isUnauthorized());

        verifyNoInteractions(orderService);
    }

    @Test
    @WithMockPrincipal(role = UserRole.USER)
    void regularUser_isRejectedWith403() throws Exception {
        mockMvc.perform(get(ADMIN_ORDERS)).andExpect(status().isForbidden());
        mockMvc.perform(post(ADMIN_ORDERS + "/42/mark-paid")).andExpect(status().isForbidden());

        verifyNoInteractions(orderService);
    }

    @Nested
    @WithMockPrincipal(id = 1, username = "admin", role = UserRole.ADMIN)
    class AsAdmin {

        @Test
        void searchesAllOrders_withTheGivenFilter() throws Exception {
            when(orderService.adminSearch(any(AdminOrderFilter.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(order(OrderStatus.PAID)), PageRequest.of(0, 20), 1));

            mockMvc.perform(get(ADMIN_ORDERS).param("userId", "7").param("status", "PAID"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].userId").value(7))
                    .andExpect(jsonPath("$.content[0].status").value("PAID"));

            verify(orderService).adminSearch(
                    argThat(filter -> filter.userId() == 7L && filter.status() == OrderStatus.PAID),
                    any(Pageable.class));
        }

        @Test
        void invalidFilterValues_areRejectedWith400() throws Exception {
            mockMvc.perform(get(ADMIN_ORDERS).param("userId", "0")).andExpect(status().isBadRequest());
            mockMvc.perform(get(ADMIN_ORDERS).param("maxTotal", "-5")).andExpect(status().isBadRequest());
            mockMvc.perform(get(ADMIN_ORDERS).param("status", "LOST")).andExpect(status().isBadRequest());

            verifyNoInteractions(orderService);
        }

        @Test
        void opensAnyOrderById() throws Exception {
            when(orderService.getOrderForAdmin(42L)).thenReturn(order(OrderStatus.PENDING));

            mockMvc.perform(get(ADMIN_ORDERS + "/42"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.userId").value(7));
        }

        @Test
        void markPaid_delegatesToTheService() throws Exception {
            when(orderService.markOrderPaid(42L)).thenReturn(order(OrderStatus.PAID));

            mockMvc.perform(post(ADMIN_ORDERS + "/42/mark-paid"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PAID"));
        }

        @Test
        void ship_delegatesToTheService() throws Exception {
            when(orderService.shipOrder(42L)).thenReturn(order(OrderStatus.SHIPPED));

            mockMvc.perform(post(ADMIN_ORDERS + "/42/ship"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SHIPPED"));
        }

        @Test
        void deliver_delegatesToTheService() throws Exception {
            when(orderService.deliverOrder(42L)).thenReturn(order(OrderStatus.DELIVERED));

            mockMvc.perform(post(ADMIN_ORDERS + "/42/deliver"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DELIVERED"));
        }

        @Test
        void cancel_delegatesToTheService() throws Exception {
            when(orderService.cancelOrderAsAdmin(42L)).thenReturn(order(OrderStatus.CANCELLED));

            mockMvc.perform(post(ADMIN_ORDERS + "/42/cancel"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
        }

        @Test
        void illegalTransition_isAConflict() throws Exception {
            when(orderService.shipOrder(42L))
                    .thenThrow(new ResourceConflictException("Order 42 cannot change from PENDING to SHIPPED"));

            mockMvc.perform(post(ADMIN_ORDERS + "/42/ship"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Order 42 cannot change from PENDING to SHIPPED"));
        }
    }
}
