package com.webshop.payment;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StripePropertiesTest {

    @Test
    void toString_neverPrintsTheSecrets_soALogLineCannotLeakThem() {
        StripeProperties properties = new StripeProperties(
                "sk_test_super_secret", "whsec_super_secret", "eur",
                "http://localhost:5173/checkout/success", "http://localhost:5173/checkout/cancelled");

        assertThat(properties.toString())
                .doesNotContain("sk_test_super_secret")
                .doesNotContain("whsec_super_secret")
                .contains("currency=eur");
    }
}