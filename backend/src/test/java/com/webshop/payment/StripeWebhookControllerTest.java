package com.webshop.payment;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.InvalidWebhookSignatureException;
import com.webshop.common.exceptions.PaymentProviderException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;


@WebMvcTest(StripeWebhookController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class StripeWebhookControllerTest {

    private static final String WEBHOOK = "/api/v1/payments/stripe/webhook";
    private static final String SIGNATURE = "t=1733500000,v1=5257a869e7ecebeda32affa62cdca3fa";
    private static final String PAYLOAD = "{\n  \"id\":   \"evt_1\",\"type\" : \"checkout.session.completed\"\n}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Test
    void stripe_canReachTheWebhook_withoutAJwt_andThePayloadArrivesByteForByte() throws Exception {
        mockMvc.perform(post(WEBHOOK)
                        .header("Stripe-Signature", SIGNATURE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isOk());

        verify(paymentService).handleStripeWebhook(PAYLOAD, SIGNATURE);
    }

    @Test
    void missingSignatureHeader_isRejectedWith400_beforeTheServiceRuns() throws Exception {
        mockMvc.perform(post(WEBHOOK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(paymentService);
    }

    @Test
    void invalidSignature_isRejectedWith400_soStripeDoesNotRetryIt() throws Exception {
        doThrow(new InvalidWebhookSignatureException()).when(paymentService).handleStripeWebhook(any(), any());

        mockMvc.perform(post(WEBHOOK)
                        .header("Stripe-Signature", SIGNATURE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid webhook signature"));
    }

    @Test
    void stripeOutage_answers502_soStripeRetriesLater() throws Exception {
        doThrow(new PaymentProviderException("Stripe could not load session cs_1", null))
                .when(paymentService).handleStripeWebhook(any(), any());

        mockMvc.perform(post(WEBHOOK)
                        .header("Stripe-Signature", SIGNATURE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isBadGateway());
    }

    @Test
    void onlyPostIsOpen_otherMethodsOnTheSameUrlStillNeedAJwt() throws Exception {
        mockMvc.perform(get(WEBHOOK)).andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentService);
    }
}