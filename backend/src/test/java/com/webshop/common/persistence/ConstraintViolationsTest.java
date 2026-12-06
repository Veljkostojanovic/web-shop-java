package com.webshop.common.persistence;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class ConstraintViolationsTest {

    private static DataIntegrityViolationException violationOf(String constraint) {
        SQLException sqlError = new SQLException("duplicate key value violates unique constraint");
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", sqlError, constraint));
    }

    @Test
    void matchesTheConstraintName_ignoringCase() {
        assertThat(ConstraintViolations.isViolationOf(violationOf("UK_USERS_EMAIL"), "uk_users_email")).isTrue();
    }

    @Test
    void matchesByPrefix_soSuffixedIndexNamesStillCount() {
        assertThat(ConstraintViolations.isViolationOf(violationOf("uk_categories_name_ci"), "uk_categories_name"))
                .isTrue();
    }

    @Test
    void differentConstraint_doesNotMatch() {
        assertThat(ConstraintViolations.isViolationOf(violationOf("uk_users_username"), "uk_users_email")).isFalse();
    }

    @Test
    void violationWithoutAConstraintName_doesNotMatch() {
        assertThat(ConstraintViolations.isViolationOf(violationOf(null), "uk_users_email")).isFalse();
    }

    @Test
    void exceptionWithoutAHibernateCause_doesNotMatch() {
        DataIntegrityViolationException plain =
                new DataIntegrityViolationException("boom", new SQLException("no constraint info"));

        assertThat(ConstraintViolations.isViolationOf(plain, "uk_users_email")).isFalse();
    }
}
