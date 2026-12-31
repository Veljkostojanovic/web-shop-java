package com.webshop.admin;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.BadRequestException;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import com.webshop.support.WithMockPrincipal;
import com.webshop.user.UserResponse;
import com.webshop.user.UserRole;
import com.webshop.user.UserService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class AdminControllerTest {

    private static final String USERS = "/api/v1/admin/users";
    private static final UserResponse ANA = new UserResponse(5L, "ana", "ana@test.local", UserRole.USER);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Nested
    class Access {

        @Test
        void anonymous_isRejectedWith401() throws Exception {
            mockMvc.perform(get(USERS))
                    .andExpect(status().isUnauthorized());

            verifyNoInteractions(userService);
        }

        @Test
        @WithMockPrincipal(role = UserRole.USER)
        void regularUser_isRejectedWith403_onEveryAdminAction() throws Exception {
            mockMvc.perform(get(USERS)).andExpect(status().isForbidden());
            mockMvc.perform(delete(USERS + "/5")).andExpect(status().isForbidden());
            mockMvc.perform(post(USERS + "/5/enable")).andExpect(status().isForbidden());

            verifyNoInteractions(userService);
        }
    }

    @Nested
    @WithMockPrincipal(id = 1, username = "admin", role = UserRole.ADMIN)
    class AsAdmin {

        @Test
        void listsUsers_asAPage() throws Exception {
            when(userService.getAllUsers(any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(ANA), PageRequest.of(0, 20), 1));

            mockMvc.perform(get(USERS))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].username").value("ana"))
                    .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist())
                    .andExpect(jsonPath("$.page.totalElements").value(1));
        }

        @Test
        void disablingAUser_passesTheActingAdminIdFromTheToken() throws Exception {
            mockMvc.perform(delete(USERS + "/5"))
                    .andExpect(status().isNoContent());

            verify(userService).disableUser(5L, 1L);
        }

        @Test
        void disablingYourself_isABadRequest() throws Exception {
            doThrow(new BadRequestException("Admins cannot disable their own account"))
                    .when(userService).disableUser(1L, 1L);

            mockMvc.perform(delete(USERS + "/1"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Admins cannot disable their own account"));
        }

        @Test
        void enablingAUser_answers204() throws Exception {
            mockMvc.perform(post(USERS + "/5/enable"))
                    .andExpect(status().isNoContent());

            verify(userService).enableUser(5L);
        }

        @Test
        void nonPositiveId_isRejectedWith400() throws Exception {
            mockMvc.perform(delete(USERS + "/0"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(userService);
        }

        @Test
        void findsAUserByUsername() throws Exception {
            when(userService.findUserByUsername("ana")).thenReturn(ANA);

            mockMvc.perform(get(USERS + "/by-username").param("username", "ana"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(5));
        }

        @Test
        void blankUsername_isRejectedWith400() throws Exception {
            mockMvc.perform(get(USERS + "/by-username").param("username", "  "))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(userService);
        }

        @Test
        void invalidEmail_isRejectedWith400() throws Exception {
            mockMvc.perform(get(USERS + "/by-email").param("email", "not-an-email"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(userService);
        }

        @Test
        void unknownUser_isNotFound() throws Exception {
            when(userService.findUserByEmail("ghost@test.local"))
                    .thenThrow(new ResourceNotFoundException("User not found"));

            mockMvc.perform(get(USERS + "/by-email").param("email", "ghost@test.local"))
                    .andExpect(status().isNotFound());
        }

        @Test
        void findsAUserByEmail() throws Exception {
            when(userService.findUserByEmail("ana@test.local"))
                    .thenReturn(ANA);

            mockMvc.perform(get(USERS + "/by-email")
                            .param("email", "ana@test.local"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(5L))
                    .andExpect(jsonPath("$.username").value("ana"))
                    .andExpect(jsonPath("$.email").value("ana@test.local"));
        }
    }
}
