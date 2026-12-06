package com.webshop.user;

import com.webshop.common.exceptions.BadRequestException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.support.Fixtures;
import com.webshop.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.test.context.support.WithMockUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserServiceIT extends IntegrationTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private Fixtures fixtures;

    @Test
    void registration_storesANormalizedUser_andRefusesTheSameEmailInAnotherCase() {
        userService.createUser("Ana@Test.local", "Ana", "hash");

        assertThatThrownBy(() -> userService.createUser("ANA@TEST.LOCAL", "someone-else", "hash"))
                .isInstanceOf(ResourceConflictException.class)
                .hasMessage("Email is already registered");
        assertThat(userRepository.findByEmail("ana@test.local")).isPresent();
        assertThat(userRepository.findByUsername("someone-else")).isEmpty();
    }

    @Test
    void currentUser_requiresAuthentication() {
        User ana = fixtures.user();

        assertThatThrownBy(() -> userService.getCurrentUser(ana.getId()))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }

    @Test
    @WithMockUser(roles = "USER")
    void regularUser_cannotListOrDisableUsers() {
        User ana = fixtures.user();

        assertThatThrownBy(() -> userService.getAllUsers(PageRequest.of(0, 20)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> userService.disableUser(ana.getId(), 999L))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(userRepository.findById(ana.getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_disablesAndReenablesAUser_andTheChangeIsStored() {
        User ana = fixtures.user();

        userService.disableUser(ana.getId(), 999L);
        assertThat(userRepository.findById(ana.getId()).orElseThrow().getStatus()).isEqualTo(UserStatus.DISABLED);

        userService.enableUser(ana.getId());
        assertThat(userRepository.findById(ana.getId()).orElseThrow().getStatus()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_cannotDisableThemselves() {
        User admin = userRepository.findByUsername("admin").orElseThrow();

        assertThatThrownBy(() -> userService.disableUser(admin.getId(), admin.getId()))
                .isInstanceOf(BadRequestException.class);
        assertThat(userRepository.findById(admin.getId()).orElseThrow().isActive()).isTrue();
    }
}
