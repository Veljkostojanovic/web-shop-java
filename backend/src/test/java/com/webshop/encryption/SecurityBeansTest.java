package com.webshop.encryption;

import com.webshop.JWT.UserPrincipal;
import com.webshop.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityBeansTest {

    private static final String PASSWORD = "correct-horse-1";

    private final SecurityBeans beans = new SecurityBeans();
    private final PasswordEncoder encoder = beans.passwordEncoder();

    private UserDetailsService usersWith(boolean active) {
        return username -> {
            if (!username.equals("ana")) {
                throw new UsernameNotFoundException("User not found");
            }
            User ana = withId(aUser().named("ana").withPasswordHash(encoder.encode(PASSWORD)).build(), 7L);
            if (!active) {
                ana.disable();
            }
            return new UserPrincipal(ana);
        };
    }

    private static UsernamePasswordAuthenticationToken attempt(String username, String password) {
        return UsernamePasswordAuthenticationToken.unauthenticated(username, password);
    }

    @Test
    void passwordEncoder_usesSaltedBcrypt() {
        String first = encoder.encode(PASSWORD);
        String second = encoder.encode(PASSWORD);

        assertThat(first).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(first).isNotEqualTo(second);
        assertThat(encoder.matches(PASSWORD, first)).isTrue();
        assertThat(encoder.matches("wrong-password", first)).isFalse();
    }

    @Test
    void authenticationManager_acceptsTheRightPassword_andReturnsOurPrincipal() {
        AuthenticationManager manager = beans.authenticationManager(usersWith(true), encoder);

        Authentication result = manager.authenticate(attempt("ana", PASSWORD));

        assertThat(result.isAuthenticated()).isTrue();
        assertThat(result.getPrincipal()).isInstanceOf(UserPrincipal.class);
        assertThat(((UserPrincipal) result.getPrincipal()).getId()).isEqualTo(7L);
    }

    @Test
    void authenticationManager_rejectsAWrongPassword() {
        AuthenticationManager manager = beans.authenticationManager(usersWith(true), encoder);

        assertThatThrownBy(() -> manager.authenticate(attempt("ana", "wrong-password")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void authenticationManager_hidesWhetherTheUserExists() {
        AuthenticationManager manager = beans.authenticationManager(usersWith(true), encoder);

        assertThatThrownBy(() -> manager.authenticate(attempt("ghost", PASSWORD)))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void authenticationManager_rejectsADisabledAccount() {
        AuthenticationManager manager = beans.authenticationManager(usersWith(false), encoder);

        assertThatThrownBy(() -> manager.authenticate(attempt("ana", PASSWORD)))
                .isInstanceOf(DisabledException.class);
    }
}
