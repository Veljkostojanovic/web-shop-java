package com.webshop.payment;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.PaymentProviderException;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class PaymentControllerTest {

    private static final String CHECKOUT = "/api/v1/orders/42/checkout";
    private static final String STRIPE_URL = "https://checkout.stripe.com/c/pay/cs_test_1";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Test
    void anonymous_cannotStartACheckout() throws Exception {
        mockMvc.perform(post(CHECKOUT)).andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentService);
    }

    @Nested
    @WithMockPrincipal(id = 7)
    class AsCustomer {

        @Test
        void returnsTheStripeUrl_forTheLoggedInCustomersOwnId() throws Exception {
            when(paymentService.startCheckout(42L, 7L)).thenReturn(new CheckoutResponse(42L, STRIPE_URL));

            mockMvc.perform(post(CHECKOUT))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.orderId").value(42))
                    .andExpect(jsonPath("$.checkoutUrl").value(STRIPE_URL));

            verify(paymentService).startCheckout(42L, 7L);
        }

        @Test
        void nonPositiveOrderId_isRejectedWith400() throws Exception {
            mockMvc.perform(post("/api/v1/orders/0/checkout")).andExpect(status().isBadRequest());

            verifyNoInteractions(paymentService);
        }

        @Test
        void someoneElsesOrder_looksLikeAMissingOne() throws Exception {
            when(paymentService.startCheckout(42L, 7L))
                    .thenThrow(new ResourceNotFoundException("Order not found with ID: 42"));

            mockMvc.perform(post(CHECKOUT))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Order not found with ID: 42"));
        }

        @Test
        void orderThatCannotBePaid_isAConflict() throws Exception {
            when(paymentService.startCheckout(42L, 7L))
                    .thenThrow(new ResourceConflictException("Order 42 is PAID and cannot be paid"));

            mockMvc.perform(post(CHECKOUT))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Order 42 is PAID and cannot be paid"));
        }

        @Test
        void stripeDown_isABadGateway_notAServerBug() throws Exception {
            when(paymentService.startCheckout(42L, 7L))
                    .thenThrow(new PaymentProviderException("Stripe could not create a checkout session", null));

            mockMvc.perform(post(CHECKOUT))
                    .andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.message").value("The payment provider is unavailable. Please try again."));
        }
    }
}