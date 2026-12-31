package com.webshop.common.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class TextNormalizeTest {

    static Stream<Arguments> messyNames() {
        return Stream.of(
                Arguments.of("  Trail   Runner ", "Trail Runner"),
                Arguments.of("Trail\tRunner", "Trail Runner"),
                Arguments.of("Trail\n\nRunner", "Trail Runner"),
                Arguments.of("Shoes", "Shoes"));
    }

    @ParameterizedTest(name = "[{index}] becomes \"{1}\"")
    @MethodSource("messyNames")
    void trimsAndCollapsesWhitespace(String raw, String expected) {
        assertThat(TextNormalize.normalize(raw)).isEqualTo(expected);
    }

    @Test
    void null_staysNull() {
        assertThat(TextNormalize.normalize(null)).isNull();
    }
}
