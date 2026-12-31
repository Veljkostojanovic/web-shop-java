package com.webshop.cart;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.CartItemNotFoundException;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.InsufficientStockException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import com.webshop.support.WithMockPrincipal;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CartController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class CartControllerTest {

    private static final String CART = "/api/v1/cart";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CartService cartService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    private static CartResponse oneShoeInCart() {
        CartItemResponse line = new CartItemResponse(3L, "Trail Runner", new BigDecimal("99.90"), 2,
                new BigDecimal("199.80"), true, 10);
        return new CartResponse(List.of(line), 2, new BigDecimal("199.80"), true);
    }

    @Test
    void anonymous_isRejectedWith401_onEveryCartEndpoint() throws Exception {
        mockMvc.perform(get(CART)).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(CART)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(CART + "/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\": 3, \"quantity\": 1}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(cartService);
    }

    @Nested
    @WithMockPrincipal(id = 7)
    class AsCustomer {

        @Test
        void readsTheCartOfTheUserInTheToken() throws Exception {
            when(cartService.getCart(7L)).thenReturn(oneShoeInCart());

            mockMvc.perform(get(CART))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].productId").value(3))
                    .andExpect(jsonPath("$.totalQuantity").value(2))
                    .andExpect(jsonPath("$.checkoutReady").value(true));
        }

        @Test
        void addsAnItem_forTheUserInTheToken() throws Exception {
            when(cartService.addProductToCart(7L, 3L, 2)).thenReturn(oneShoeInCart());

            mockMvc.perform(post(CART + "/items").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"productId\": 3, \"quantity\": 2}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].quantity").value(2));

            verify(cartService).addProductToCart(7L, 3L, 2);
        }

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "{\"productId\": 3, \"quantity\": 0}",
                "{\"productId\": 3, \"quantity\": 301}",
                "{\"productId\": 3}",
                "{\"quantity\": 1}",
                "{\"productId\": -3, \"quantity\": 1}"
        })
        void invalidAddRequest_isRejectedWith400(String body) throws Exception {
            mockMvc.perform(post(CART + "/items").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(cartService);
        }

        @Test
        void notEnoughStock_isAConflict_withAHelpfulMessage() throws Exception {
            when(cartService.addProductToCart(7L, 3L, 50))
                    .thenThrow(new InsufficientStockException(3L, "Trail Runner", 50, 10));

            mockMvc.perform(post(CART + "/items").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"productId\": 3, \"quantity\": 50}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message")
                            .value("Not enough stock for: Trail Runner (requested 50, available 10)"));
        }

        @Test
        void updatesTheQuantityOfALine() throws Exception {
            when(cartService.updateItemQuantity(7L, 3L, 5)).thenReturn(oneShoeInCart());

            mockMvc.perform(put(CART + "/items/3").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\": 5}"))
                    .andExpect(status().isOk());

            verify(cartService).updateItemQuantity(7L, 3L, 5);
        }

        @Test
        void updatingAProductThatIsNotInTheCart_isNotFound() throws Exception {
            when(cartService.updateItemQuantity(7L, 3L, 5)).thenThrow(new CartItemNotFoundException(3L));

            mockMvc.perform(put(CART + "/items/3").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\": 5}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Product 3 is not in the cart"));
        }

        @Test
        void nonPositiveProductIdInThePath_isRejectedWith400() throws Exception {
            mockMvc.perform(put(CART + "/items/-3").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\": 5}"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(delete(CART + "/items/0"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(cartService);
        }

        @Test
        void removesALine() throws Exception {
            when(cartService.removeItemFromCart(7L, 3L)).thenReturn(CartMapper.emptyResponse());

            mockMvc.perform(delete(CART + "/items/3"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty());
        }

        @Test
        void clearingTheCart_answers204() throws Exception {
            mockMvc.perform(delete(CART))
                    .andExpect(status().isNoContent());

            verify(cartService).clearCart(7L);
        }
    }
}