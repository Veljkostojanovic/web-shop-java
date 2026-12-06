package com.webshop.authentification;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRequestsTest {

    @Test
    void loginRequest_normalizesTheUsername_andMasksThePassword() {
        LoginRequest request = new LoginRequest("  Ana ", "correct-horse-1");

        assertThat(request.username()).isEqualTo("ana");
        assertThat(request.password()).isEqualTo("correct-horse-1");
        assertThat(request.toString()).doesNotContain("correct-horse-1").contains("****");
    }

    @Test
    void registerRequest_normalizesUsernameAndEmail_andMasksThePassword() {
        RegisterRequest request = new RegisterRequest(" Ana.Dev ", " Ana@Test.LOCAL ", "correct-horse-1");

        assertThat(request.username()).isEqualTo("ana.dev");
        assertThat(request.email()).isEqualTo("ana@test.local");
        assertThat(request.toString()).doesNotContain("correct-horse-1").contains("****");
    }
}
