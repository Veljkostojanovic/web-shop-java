package com.webshop.user;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import com.webshop.support.WithMockPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(UserController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class UserControllerTest {

    private static final String URL = "/api/v1/users/me";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Test
    void anonymous_isRejectedWith401_andToldToUseABearerToken() throws Exception {
        mockMvc.perform(get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.message").value("Authentication is required"));

        verifyNoInteractions(userService);
    }

    @Test
    @WithMockPrincipal(id = 7, username = "ana")
    void me_returnsTheUserFromTheToken_withoutThePasswordHash() throws Exception {
        when(userService.getCurrentUser(7L))
                .thenReturn(new UserResponse(7L, "ana", "ana@test.local", UserRole.USER));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.username").value("ana"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    @WithMockPrincipal(id = 7)
    void me_forADeletedAccount_isNotFound() throws Exception {
        when(userService.getCurrentUser(7L)).thenThrow(new ResourceNotFoundException("User not found with ID: 7"));

        mockMvc.perform(get(URL))
                .andExpect(status().isNotFound());
    }
}
