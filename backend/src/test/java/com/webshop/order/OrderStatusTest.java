package com.webshop.order;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @ParameterizedTest(name = "{0} -> {1} is allowed")
    @CsvSource({
            "PENDING, PAID",
            "PENDING, CANCELLED",
            "PAID,    SHIPPED",
            "PAID,    CANCELLED",
            "SHIPPED, DELIVERED"
    })
    void allowedTransitions(OrderStatus from, OrderStatus to) {
        assertThat(from.canTransitionTo(to)).isTrue();
    }

    @ParameterizedTest(name = "{0} -> {1} is forbidden")
    @CsvSource({
            "PENDING, SHIPPED",
            "PENDING, DELIVERED",
            "PAID,    PENDING",
            "SHIPPED, CANCELLED",
            "SHIPPED, PAID",
            "PENDING, PENDING"
    })
    void forbiddenTransitions(OrderStatus from, OrderStatus to) {
        assertThat(from.canTransitionTo(to)).isFalse();
    }

    @ParameterizedTest(name = "{0} is final")
    @EnumSource(value = OrderStatus.class, names = {"DELIVERED", "CANCELLED"})
    void finalStates_neverMoveAgain(OrderStatus terminal) {
        for (OrderStatus target : OrderStatus.values()) {
            assertThat(terminal.canTransitionTo(target)).as("%s -> %s", terminal, target).isFalse();
        }
    }
}
