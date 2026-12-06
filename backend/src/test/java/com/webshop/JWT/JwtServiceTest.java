package com.webshop.JWT;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-that-is-at-least-32-bytes-long";
    private static final String OTHER_SECRET = "another-secret-that-is-also-at-least-32-bytes";
    private static final String ISSUER = "web-shop-java";

    private final JwtService jwtService = new JwtService(SECRET, Duration.ofHours(1), ISSUER);

    private static UserPrincipal principal(String username) {
        return new UserPrincipal(withId(aUser().named(username).build(), 1L));
    }

    @Test
    void secretShorterThan32Bytes_failsAtStartup() {
        assertThatThrownBy(() -> new JwtService("too-short", Duration.ofHours(1), ISSUER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }

    @Test
    void issuedToken_carriesTheUsername() {
        String token = jwtService.issueToken(principal("ana"));

        assertThat(jwtService.extractUsername(token)).isEqualTo("ana");
        assertThat(token.split("\\.")).hasSize(3);
    }

    @Test
    void ttl_isExposedForTheLoginResponse() {
        assertThat(jwtService.getTtl()).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void tokenSignedWithAnotherKey_isRejected() {
        String forged = new JwtService(OTHER_SECRET, Duration.ofHours(1), ISSUER).issueToken(principal("ana"));

        assertThatThrownBy(() -> jwtService.extractUsername(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void tokenFromAnotherIssuer_isRejected_evenWithTheSameKey() {
        String foreign = new JwtService(SECRET, Duration.ofHours(1), "some-other-app").issueToken(principal("ana"));

        assertThatThrownBy(() -> jwtService.extractUsername(foreign))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void expiredToken_isRejected_beyondTheClockSkew() {
        String expired = new JwtService(SECRET, Duration.ofMinutes(-5), ISSUER).issueToken(principal("ana"));

        assertThatThrownBy(() -> jwtService.extractUsername(expired))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void changingThePayload_breaksTheSignature() {
        String[] ana = jwtService.issueToken(principal("ana")).split("\\.");
        String[] eve = jwtService.issueToken(principal("eve")).split("\\.");
        String evePayloadWithAnasSignature = ana[0] + "." + eve[1] + "." + ana[2];

        assertThatThrownBy(() -> jwtService.extractUsername(evePayloadWithAnasSignature))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void garbage_isRejected() {
        assertThatThrownBy(() -> jwtService.extractUsername("not.a.jwt"))
                .isInstanceOf(JwtException.class);
    }
}
