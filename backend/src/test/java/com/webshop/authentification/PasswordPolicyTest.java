package com.webshop.authentification;

import com.webshop.common.exceptions.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.*;

class PasswordPolicyTest {

    @ParameterizedTest(name = "{0} characters is accepted")
    @ValueSource(ints = {PasswordPolicy.MIN_LENGTH, PasswordPolicy.MAX_LENGTH})
    void lengthBoundaries_areInclusive(int length) {
        assertThatCode(() -> PasswordPolicy.requireValid("a".repeat(length)))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0} characters is rejected")
    @ValueSource(ints = {PasswordPolicy.MIN_LENGTH - 1, PasswordPolicy.MAX_LENGTH + 1})
    void lengthsOutsideTheRange_areRejected(int length) {
        assertThatThrownBy(() -> PasswordPolicy.requireValid("a".repeat(length)))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void missingPassword_isRejected() {
        assertThatThrownBy(() -> PasswordPolicy.requireValid(null))
                .isInstanceOf(DomainValidationException.class)
                .hasMessage("Password is required");
    }

    @Test
    void lengthCountsCharacters_notJavaChars() {
        String tenEmoji = "😀".repeat(10);

        assertThatCode(() -> PasswordPolicy.requireValid(tenEmoji)).doesNotThrowAnyException();
    }

    @Test
    void shortEnoughInCharacters_butOver72BytesInUtf8_isRejected() {
        String accented = "é".repeat(37);

        assertThatThrownBy(() -> PasswordPolicy.requireValid(accented))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("too long");
    }

    @Test
    void bcryptLimit_isMeasuredInBytes() {
        assertThat(PasswordPolicy.exceedsBcryptLimit("a".repeat(72))).isFalse();
        assertThat(PasswordPolicy.exceedsBcryptLimit("a".repeat(73))).isTrue();
        assertThat(PasswordPolicy.exceedsBcryptLimit("é".repeat(36))).isFalse();
        assertThat(PasswordPolicy.exceedsBcryptLimit("é".repeat(37))).isTrue();
        assertThat(PasswordPolicy.exceedsBcryptLimit(null)).isFalse();
    }
}
