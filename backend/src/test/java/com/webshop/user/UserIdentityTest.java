package com.webshop.user;

import com.webshop.common.exceptions.DomainValidationException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserIdentityTest {

    @Nested
    class Usernames {

        @Test
        void normalizing_stripsAndLowercases() {
            assertThat(UserIdentity.normalizeUsername("  Ana.Dev ")).isEqualTo("ana.dev");
            assertThat(UserIdentity.normalizeUsername(null)).isNull();
        }

        @ParameterizedTest
        @ValueSource(strings = {"ana", "ana.dev", "a_b-c", "abc123", "  ANA  "})
        void validUsernames_areAccepted_inNormalizedForm(String raw) {
            assertThat(UserIdentity.requireValidUsername(raw)).isEqualTo(raw.strip().toLowerCase());
        }

        @Test
        void lengthBoundaries_areInclusive() {
            assertThat(UserIdentity.requireValidUsername("abc")).hasSize(UserIdentity.MIN_USERNAME_LENGTH);
            assertThat(UserIdentity.requireValidUsername("a".repeat(30))).hasSize(UserIdentity.MAX_USERNAME_LENGTH);
        }

        @ParameterizedTest(name = "\"{0}\" is rejected")
        @NullSource
        @ValueSource(strings = {"ab", ".ana", "ana.", "-ana", "an a", "ana!", "ana@dev", ""})
        void invalidUsernames_areRejected(String raw) {
            assertThatThrownBy(() -> UserIdentity.requireValidUsername(raw))
                    .isInstanceOf(DomainValidationException.class);
        }

        @Test
        void tooLongUsername_isRejected() {
            assertThatThrownBy(() -> UserIdentity.requireValidUsername("a".repeat(31)))
                    .isInstanceOf(DomainValidationException.class);
        }
    }

    @Nested
    class Emails {

        @Test
        void normalizing_stripsAndLowercases() {
            assertThat(UserIdentity.requireValidEmail(" Ana@Test.LOCAL ")).isEqualTo("ana@test.local");
            assertThat(UserIdentity.normalizeEmail(null)).isNull();
        }

        @ParameterizedTest(name = "\"{0}\" is rejected")
        @NullSource
        @ValueSource(strings = {"no-at-sign", "@test.local", ""})
        void invalidEmails_areRejected(String raw) {
            assertThatThrownBy(() -> UserIdentity.requireValidEmail(raw))
                    .isInstanceOf(DomainValidationException.class);
        }

        @Test
        void emailLongerThan254Characters_isRejected() {
            String tooLong = "a".repeat(250) + "@x.io";

            assertThatThrownBy(() -> UserIdentity.requireValidEmail(tooLong))
                    .isInstanceOf(DomainValidationException.class);
        }
    }
}
