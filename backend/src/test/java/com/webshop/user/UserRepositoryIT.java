package com.webshop.user;

import com.webshop.common.persistence.ConstraintViolations;
import com.webshop.config.JpaAuditingConfig;
import com.webshop.support.TestcontainersConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.webshop.support.TestData.aUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfig.class, JpaAuditingConfig.class})
class UserRepositoryIT {

    private static final String INSERT_USER = "INSERT INTO users "
            + "(email, username, password_hash, role, status, created_at, updated_at) "
            + "VALUES (?, ?, 'hash', ?, 'ACTIVE', now(), now())";

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void lookups_matchTheStoredLowercaseIdentity() {
        userRepository.saveAndFlush(aUser().named("ana").build());

        assertThat(userRepository.findByUsername("ana")).isPresent();
        assertThat(userRepository.findByEmail("ana@test.local")).isPresent();
        assertThat(userRepository.existsByUsername("ana")).isTrue();
        assertThat(userRepository.existsByEmail("bob@test.local")).isFalse();
    }

    @Test
    void uniqueEmail_isEnforcedByTheDatabase_andRecognisableByName() {
        userRepository.saveAndFlush(aUser().named("ana").withEmail("shared@test.local").build());

        assertThatThrownBy(() -> userRepository.saveAndFlush(
                aUser().named("bob").withEmail("shared@test.local").build()))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, error ->
                        assertThat(ConstraintViolations.isViolationOf(error, "uk_users_email")).isTrue());
    }

    @Test
    void uniqueUsername_isEnforcedByTheDatabase_andRecognisableByName() {
        userRepository.saveAndFlush(aUser().named("ana").withEmail("first@test.local").build());

        assertThatThrownBy(() -> userRepository.saveAndFlush(
                aUser().named("ana").withEmail("second@test.local").build()))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, error ->
                        assertThat(ConstraintViolations.isViolationOf(error, "uk_users_username")).isTrue());
    }

    @Test
    void checkConstraint_rejectsAMixedCaseEmail_evenFromRawSql() {
        assertThatThrownBy(() -> jdbc.update(INSERT_USER, "Ana@Test.local", "ana", "USER"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void checkConstraint_rejectsAMixedCaseUsername_evenFromRawSql() {
        assertThatThrownBy(() -> jdbc.update(INSERT_USER, "ana@test.local", "Ana", "USER"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void checkConstraint_rejectsAnUnknownRole() {
        assertThatThrownBy(() -> jdbc.update(INSERT_USER, "ana@test.local", "ana", "ROOT"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void auditing_fillsTimestamps_andVersionStartsAtZero() {
        User saved = userRepository.saveAndFlush(aUser().build());

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getVersion()).isZero();
    }
}
