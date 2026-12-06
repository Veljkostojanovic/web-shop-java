package com.webshop.authentification;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import com.webshop.user.UserResponse;
import com.webshop.user.UserRole;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class AuthControllerTest {

    private static final String REGISTER = "/api/v1/auth/register";
    private static final String LOGIN = "/api/v1/auth/login";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Nested
    class Register {

        @Test
        void isPublic_andAnswers201WithTheNewUser() throws Exception {
            when(authService.register(any(RegisterRequest.class)))
                    .thenReturn(new UserResponse(1L, "ana", "ana@test.local", UserRole.USER));

            mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content("""
                            {"username": "ana", "email": "ana@test.local", "password": "correct-horse-1"}
                            """))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(1))
                    .andExpect(jsonPath("$.role").value("USER"))
                    .andExpect(jsonPath("$.password").doesNotExist());
        }

        @Test
        void normalizesUsernameAndEmail_beforeValidationRuns() throws Exception {
            when(authService.register(any(RegisterRequest.class)))
                    .thenReturn(new UserResponse(1L, "ana.dev", "ana@test.local", UserRole.USER));

            mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content("""
                            {"username": "  Ana.Dev ", "email": " Ana@Test.LOCAL ", "password": "correct-horse-1"}
                            """))
                    .andExpect(status().isCreated());

            verify(authService).register(argThat(request ->
                    request.username().equals("ana.dev") && request.email().equals("ana@test.local")));
        }

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "{\"username\": \"ab\", \"email\": \"ana@test.local\", \"password\": \"correct-horse-1\"}",
                "{\"username\": \"ana!\", \"email\": \"ana@test.local\", \"password\": \"correct-horse-1\"}",
                "{\"username\": \"ana\", \"email\": \"not-an-email\", \"password\": \"correct-horse-1\"}",
                "{\"username\": \"ana\", \"email\": \"ana@test.local\", \"password\": \"short\"}",
                "{\"email\": \"ana@test.local\", \"password\": \"correct-horse-1\"}"
        })
        void invalidInput_isRejectedWith400_beforeReachingTheService(String body) throws Exception {
            mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(authService);
        }

        @Test
        void takenEmail_isAConflict() throws Exception {
            when(authService.register(any(RegisterRequest.class)))
                    .thenThrow(new ResourceConflictException("Email is already registered"));

            mockMvc.perform(post(REGISTER).contentType(MediaType.APPLICATION_JSON).content("""
                            {"username": "ana", "email": "ana@test.local", "password": "correct-horse-1"}
                            """))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Email is already registered"));
        }
    }

    @Nested
    class Login {

        @Test
        void isPublic_andReturnsTheToken() throws Exception {
            when(authService.login(any(LoginRequest.class)))
                    .thenReturn(new LoginResponse("signed.jwt.token", "Bearer", 3600));

            mockMvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON).content("""
                            {"username": "ana", "password": "correct-horse-1"}
                            """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.token").value("signed.jwt.token"))
                    .andExpect(jsonPath("$.tokenType").value("Bearer"))
                    .andExpect(jsonPath("$.expiresIn").value(3600));
        }

        @Test
        void wrongCredentials_get401_withAMessageThatDoesNotRevealWhichPartWasWrong() throws Exception {
            when(authService.login(any(LoginRequest.class))).thenThrow(new BadCredentialsException("Bad credentials"));

            mockMvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON).content("""
                            {"username": "ana", "password": "wrong-password"}
                            """))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Invalid username or password"));
        }

        @Test
        void disabledAccount_getsTheSameMessageAsWrongCredentials() throws Exception {
            when(authService.login(any(LoginRequest.class))).thenThrow(new DisabledException("User is disabled"));

            mockMvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON).content("""
                            {"username": "ana", "password": "correct-horse-1"}
                            """))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Invalid username or password"));
        }

        @Test
        void blankPassword_isRejectedWith400() throws Exception {
            mockMvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON).content("""
                            {"username": "ana", "password": "   "}
                            """))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(authService);
        }
    }
}
