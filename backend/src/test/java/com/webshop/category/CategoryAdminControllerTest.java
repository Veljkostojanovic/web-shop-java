package com.webshop.category;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CategoryAdminController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class CategoryAdminControllerTest {

    private static final String URL = "/api/v1/admin/categories";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CategoryService categoryService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Test
    void anonymous_isRejectedWith401() throws Exception {
        mockMvc.perform(get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication is required"));

        verifyNoInteractions(categoryService);
    }

    @Test
    @WithMockUser(roles = "USER")
    void regularUser_isRejectedWith403() throws Exception {
        mockMvc.perform(get(URL).param("status", "ARCHIVED"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(categoryService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_listsArchivedCategories() throws Exception {
        CategoryAdminResponse archived = new CategoryAdminResponse(7L, "Winter Boots", CategoryStatus.ARCHIVED,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-11-01T00:00:00Z"));
        when(categoryService.adminSearch(eq(CategoryStatus.ARCHIVED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(archived), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(URL).param("status", "ARCHIVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("ARCHIVED"))
                .andExpect(jsonPath("$.content[0].updatedAt").value("2026-11-01T00:00:00Z"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_withoutStatus_asksForEveryStatus() throws Exception {
        when(categoryService.adminSearch(isNull(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk());

        verify(categoryService).adminSearch(isNull(), any(Pageable.class));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_unknownStatus_returns400() throws Exception {
        mockMvc.perform(get(URL).param("status", "DELETED"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(categoryService);
    }
}
