package com.webshop.config;

import com.webshop.user.User;
import com.webshop.user.UserRepository;
import com.webshop.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminInitializerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AdminInitializer initializer;

    private void configure(String username, String password) {
        ReflectionTestUtils.setField(initializer, "username", username);
        ReflectionTestUtils.setField(initializer, "email", "admin@webshop.com");
        ReflectionTestUtils.setField(initializer, "password", password);
    }

    @BeforeEach
    void defaults() {
        configure("Admin", "long-enough-password");
    }

    @Test
    void existingAdmin_isLeftUntouched() {
        when(userRepository.existsByUsername("admin")).thenReturn(true);

        initializer.run(null);

        verify(userRepository, never()).saveAndFlush(any());
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void missingAdmin_isCreated_withAHashedPasswordAndTheAdminRole() {
        when(userRepository.existsByUsername("admin")).thenReturn(false);
        when(passwordEncoder.encode("long-enough-password")).thenReturn("bcrypt-hash");

        initializer.run(null);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getUsername()).isEqualTo("admin");
        assertThat(saved.getValue().getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(saved.getValue().getPasswordHash()).isEqualTo("bcrypt-hash");
    }

    @Test
    void weakAdminPassword_stopsStartup() {
        configure("admin", "short");
        when(userRepository.existsByUsername("admin")).thenReturn(false);

        assertThatThrownBy(() -> initializer.run(null))
                .isInstanceOf(IllegalStateException.class);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void anotherInstanceCreatingTheAdminFirst_isNotAnError() {
        when(userRepository.existsByUsername("admin")).thenReturn(false);
        when(passwordEncoder.encode("long-enough-password")).thenReturn("bcrypt-hash");
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatCode(() -> initializer.run(null)).doesNotThrowAnyException();
    }
}
