package com.webshop.payment;

import com.stripe.StripeClient;
import com.stripe.model.Event;
import com.webshop.common.exceptions.InvalidWebhookSignatureException;
import com.webshop.common.exceptions.PaymentProviderException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


class StripeGatewayTest {

    private static final String WEBHOOK_SECRET = "whsec_unit_test_secret";
    private static final String SESSION_JSON = "{\"id\":\"cs_test_123\",\"object\":\"checkout.session\"}";


    private final StripeGateway gateway = new StripeGateway(
            new StripeClient("sk_test_dummy"),
            new StripeProperties("sk_test_dummy", WEBHOOK_SECRET, "eur",
                    "http://localhost/success", "http://localhost/cancel"));


    private static String sign(String payload, String secret, long timestamp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8));
            return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    private static String event(String type, String dataObjectJson) {
        return "{\"id\":\"evt_test_1\",\"object\":\"event\",\"api_version\":\"2025-01-27.acacia\","
                + "\"type\":\"" + type + "\",\"data\":{\"object\":" + dataObjectJson + "}}";
    }

    @Nested
    class ToCents {

        @Test
        void eurosBecomeWholeCents() {
            assertThat(StripeGateway.toCents(new BigDecimal("19.99"))).isEqualTo(1999L);
            assertThat(StripeGateway.toCents(new BigDecimal("20.00"))).isEqualTo(2000L);
            assertThat(StripeGateway.toCents(new BigDecimal("0.10"))).isEqualTo(10L);
        }

        @Test
        void moreThanTwoDecimals_failsLoudly_insteadOfRounding() {
            assertThatThrownBy(() -> StripeGateway.toCents(new BigDecimal("19.999")))
                    .isInstanceOf(ArithmeticException.class);
        }
    }

    @Nested
    class VerifyWebhook {

        private final String payload = event("checkout.session.completed", SESSION_JSON);

        @Test
        void correctlySignedRequest_isAccepted_andParsed() {
            Event event = gateway.verifyWebhook(payload, sign(payload, WEBHOOK_SECRET, now()));

            assertThat(event.getId()).isEqualTo("evt_test_1");
            assertThat(event.getType()).isEqualTo("checkout.session.completed");
        }

        @Test
        void changingEvenOneValueInTheBody_breaksTheSignature() {
            String header = sign(payload, WEBHOOK_SECRET, now());
            String tampered = payload.replace("cs_test_123", "cs_test_999");

            assertThatThrownBy(() -> gateway.verifyWebhook(tampered, header))
                    .isInstanceOf(InvalidWebhookSignatureException.class);
        }

        @Test
        void signatureMadeWithAnotherSecret_isRejected() {
            assertThatThrownBy(() -> gateway.verifyWebhook(payload, sign(payload, "whsec_attacker_guess", now())))
                    .isInstanceOf(InvalidWebhookSignatureException.class);
        }

        @Test
        void oldTimestamp_isRejected_soACapturedRequestCannotBeReplayed() {
            long tenMinutesAgo = now() - 600;

            assertThatThrownBy(() -> gateway.verifyWebhook(payload, sign(payload, WEBHOOK_SECRET, tenMinutesAgo)))
                    .isInstanceOf(InvalidWebhookSignatureException.class);
        }

        @Test
        void malformedHeader_isRejected() {
            assertThatThrownBy(() -> gateway.verifyWebhook(payload, "not-a-stripe-signature"))
                    .isInstanceOf(InvalidWebhookSignatureException.class);
        }

        @Test
        void bodyThatIsNotJson_isRejectedWith400_notA500() {
            String garbage = "this is not json";

            assertThatThrownBy(() -> gateway.verifyWebhook(garbage, sign(garbage, WEBHOOK_SECRET, now())))
                    .isInstanceOf(InvalidWebhookSignatureException.class);
        }
    }

    @Nested
    class ExtractSessionId {

        @Test
        void readsTheCheckoutSessionIdFromTheEvent() {
            String payload = event("checkout.session.completed", SESSION_JSON);
            Event event = gateway.verifyWebhook(payload, sign(payload, WEBHOOK_SECRET, now()));

            assertThat(gateway.extractSessionId(event)).isEqualTo("cs_test_123");
        }

        @Test
        void eventAboutSomethingElse_isAProviderError() {
            String payload = event("customer.created", "{\"id\":\"cus_1\",\"object\":\"customer\"}");
            Event event = gateway.verifyWebhook(payload, sign(payload, WEBHOOK_SECRET, now()));

            assertThatThrownBy(() -> gateway.extractSessionId(event))
                    .isInstanceOf(PaymentProviderException.class);
        }
    }
}