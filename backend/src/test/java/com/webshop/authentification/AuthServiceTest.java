package com.webshop.authentification;

import com.webshop.JWT.JwtService;
import com.webshop.JWT.UserPrincipal;
import com.webshop.common.exceptions.DomainValidationException;
import com.webshop.user.UserResponse;
import com.webshop.user.UserRole;
import com.webshop.user.UserService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;

import static com.webshop.support.TestData.aUser;
import static com.webshop.support.TestData.withId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String PASSWORD = "correct-horse-1";

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private UserService userService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @InjectMocks
    private AuthService authService;

    @Nested
    class Register {

        @Test
        void hashesThePassword_andOnlyTheHashLeavesTheService() {
            UserResponse created = new UserResponse(1L, "ana", "ana@test.local", UserRole.USER);
            when(passwordEncoder.encode(PASSWORD)).thenReturn("hashed");
            when(userService.createUser("ana@test.local", "ana", "hashed")).thenReturn(created);

            UserResponse result = authService.register(new RegisterRequest("ana", "ana@test.local", PASSWORD));

            assertThat(result).isEqualTo(created);
            verify(userService).createUser("ana@test.local", "ana", "hashed");
        }

        @Test
        void weakPassword_isRejectedBeforeAnythingIsHashedOrSaved() {
            assertThatThrownBy(() -> authService.register(new RegisterRequest("ana", "ana@test.local", "short")))
                    .isInstanceOf(DomainValidationException.class);
            verifyNoInteractions(passwordEncoder, userService);
        }
    }

    @Nested
    class Login {

        @Test
        void validCredentials_returnABearerTokenWithItsLifetime() {
            UserPrincipal principal = new UserPrincipal(withId(aUser().named("ana").build(), 7L));
            Authentication authenticated =
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
            when(authenticationManager.authenticate(any())).thenReturn(authenticated);
            when(jwtService.issueToken(principal)).thenReturn("signed.jwt.token");
            when(jwtService.getTtl()).thenReturn(Duration.ofHours(1));

            LoginResponse response = authService.login(new LoginRequest("  Ana ", PASSWORD));

            assertThat(response.token()).isEqualTo("signed.jwt.token");
            assertThat(response.tokenType()).isEqualTo("Bearer");
            assertThat(response.expiresIn()).isEqualTo(3600);
            verify(authenticationManager).authenticate(argThat(token ->
                    "ana".equals(token.getPrincipal()) && PASSWORD.equals(token.getCredentials())));
        }

        @Test
        void passwordOverTheBcryptByteLimit_isRefused_withoutAskingTheDatabase() {
            String tooManyBytes = "é".repeat(40);

            assertThatThrownBy(() -> authService.login(new LoginRequest("ana", tooManyBytes)))
                    .isInstanceOf(BadCredentialsException.class);
            verifyNoInteractions(authenticationManager, jwtService);
        }

        @Test
        void wrongCredentials_propagate_andNoTokenIsIssued() {
            when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("Bad credentials"));

            assertThatThrownBy(() -> authService.login(new LoginRequest("ana", "wrong-password")))
                    .isInstanceOf(BadCredentialsException.class);
            verifyNoInteractions(jwtService);
        }
    }
}
