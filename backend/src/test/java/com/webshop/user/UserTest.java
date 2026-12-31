package com.webshop.user;

import com.webshop.common.exceptions.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserTest {

    @Test
    void newUser_isActive_withNormalizedIdentity() {
        User user = new User(" Ana@Test.LOCAL ", "  Ana ", "hash", UserRole.USER);

        assertThat(user.isActive()).isTrue();
        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(user.getEmail()).isEqualTo("ana@test.local");
        assertThat(user.getUsername()).isEqualTo("ana");
        assertThat(user.getRole()).isEqualTo(UserRole.USER);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void blankPasswordHash_isRejected(String hash) {
        assertThatThrownBy(() -> new User("ana@test.local", "ana", hash, UserRole.USER))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void missingRole_isRejected() {
        assertThatThrownBy(() -> new User("ana@test.local", "ana", "hash", null))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void invalidIdentity_isRejected() {
        assertThatThrownBy(() -> new User("not-an-email", "ana", "hash", UserRole.USER))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new User("ana@test.local", "a!", "hash", UserRole.USER))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void disablingAndEnabling_togglesTheStatus() {
        User user = new User("ana@test.local", "ana", "hash", UserRole.USER);

        user.disable();
        assertThat(user.isActive()).isFalse();
        assertThat(user.getStatus()).isEqualTo(UserStatus.DISABLED);

        user.enable();
        assertThat(user.isActive()).isTrue();
    }
}
