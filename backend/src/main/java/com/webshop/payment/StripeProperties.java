package com.webshop.payment;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.stripe")
public record StripeProperties(
        @NotBlank String secretKey,
        @NotBlank String webhookSecret,
        @NotBlank String currency,
        @NotBlank String successUrl,
        @NotBlank String cancelUrl
) {
    @Override
    public String toString() {
        return "StripeProperties[secretKey=****, webhookSecret=****, currency=" + currency
                + ", successUrl=" + successUrl + ", cancelUrl=" + cancelUrl + "]";
    }
}
