package com.webshop.product;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.category.CategoryResponse;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;


@WebMvcTest({ProductAdminController.class, ProductController.class})
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class,
        SpringDataConfig.class})
@TestPropertySource(properties = "app.cors.allowed-origin=http://localhost:5173")
class ProductAdminControllerTest {

    private static final String URL = "/api/v1/admin/products";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    private static ProductAdminResponse archivedProduct() {
        return new ProductAdminResponse(1L, "Old Sandal", null, new BigDecimal("19.90"), 0,
                new CategoryResponse(3L, "Shoes"), ProductStatus.ARCHIVED,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-11-01T00:00:00Z"));
    }

    @Test
    void anonymous_isRejectedWith401() throws Exception {
        mockMvc.perform(get(URL))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(productService);
    }

    @Test
    @WithMockUser(roles = "USER")
    void regularUser_isRejectedWith403() throws Exception {
        mockMvc.perform(get(URL).param("status", "ARCHIVED"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(URL + "/1"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(productService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_listsArchivedProducts_withStatusAndAuditFields() throws Exception {
        when(productService.adminSearch(any(AdminProductFilter.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(archivedProduct()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(URL).param("status", "ARCHIVED").param("name", "sandal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("ARCHIVED"))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-01-01T00:00:00Z"));

        verify(productService).adminSearch(
                argThat(filter -> filter.status() == ProductStatus.ARCHIVED && "sandal".equals(filter.name())),
                any(Pageable.class));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_opensAnArchivedProductById() throws Exception {
        when(productService.getProductForAdmin(1L)).thenReturn(archivedProduct());

        mockMvc.perform(get(URL + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_unknownStatus_returns400() throws Exception {
        mockMvc.perform(get(URL).param("status", "DELETED"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(productService);
    }

    @Test
    void publicCatalog_ignoresAStatusParameter() throws Exception {
        when(productService.search(any(ProductFilterDto.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/v1/products").param("status", "ARCHIVED"))
                .andExpect(status().isOk());

        verify(productService).search(any(ProductFilterDto.class), any(Pageable.class));
        verify(productService, never()).adminSearch(any(), any());
    }
}
