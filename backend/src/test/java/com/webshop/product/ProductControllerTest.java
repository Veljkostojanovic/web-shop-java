package com.webshop.product;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
import com.webshop.category.CategoryResponse;
import com.webshop.common.exceptions.GlobalExceptionHandler;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.config.ApiSecurityErrorHandler;
import com.webshop.config.SecurityConfig;
import com.webshop.config.SpringDataConfig;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(value = ProductController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class, SpringDataConfig.class})
class ProductControllerTest {

    private static final CategoryResponse SHOES = new CategoryResponse(3L, "Shoes");
    private static final ProductResponse TRAIL_RUNNER =
            new ProductResponse(1L, "Trail Runner", "Light trail shoe", new BigDecimal("99.90"), 5, SHOES);

    private static final String VALID_PRODUCT = """
            {
              "name": "  Trail   Runner ",
              "description": "Light trail shoe",
              "price": 99.90,
              "stock": 5,
              "categoryId": 3
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Nested
    class PublicReads {

        @Test
        void search_isPublic_andBindsTheFilterFromQueryParameters() throws Exception {
            when(productService.search(any(ProductFilterDto.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(TRAIL_RUNNER), PageRequest.of(0, 20), 1));

            mockMvc.perform(get("/api/v1/products")
                            .param("name", "  runner ")
                            .param("categoryId", "3")
                            .param("minPrice", "10")
                            .param("maxPrice", "150")
                            .param("minStock", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].name").value("Trail Runner"))
                    .andExpect(jsonPath("$.content[0].price").value(99.90))
                    .andExpect(jsonPath("$.content[0].category.name").value("Shoes"))
                    .andExpect(jsonPath("$.page.totalElements").value(1));

            ArgumentCaptor<ProductFilterDto> filter = ArgumentCaptor.forClass(ProductFilterDto.class);
            verify(productService).search(filter.capture(), any(Pageable.class));
            assertThat(filter.getValue().name()).isEqualTo("runner");
            assertThat(filter.getValue().categoryId()).isEqualTo(3L);
            assertThat(filter.getValue().minPrice()).isEqualByComparingTo("10");
            assertThat(filter.getValue().maxPrice()).isEqualByComparingTo("150");
            assertThat(filter.getValue().minStock()).isEqualTo(1);
        }

        @Test
        void search_negativeMinPrice_returns400WithTheMessage() throws Exception {
            mockMvc.perform(get("/api/v1/products").param("minPrice", "-1"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("Min price cannot be negative")));

            verifyNoInteractions(productService);
        }

        @Test
        void getById_returnsTheProduct() throws Exception {
            when(productService.getProductById(1L)).thenReturn(TRAIL_RUNNER);

            mockMvc.perform(get("/api/v1/products/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(1))
                    .andExpect(jsonPath("$.stock").value(5));
        }

        @Test
        void getById_unknownOrArchived_returns404() throws Exception {
            when(productService.getProductById(99L))
                    .thenThrow(new ResourceNotFoundException("Product not found with ID: 99"));

            mockMvc.perform(get("/api/v1/products/99"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Product not found with ID: 99"));
        }

        @Test
        void getById_nonPositiveId_returns400() throws Exception {
            mockMvc.perform(get("/api/v1/products/-5"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(productService);
        }

        @Test
        void exists_isPublic() throws Exception {
            when(productService.existsByNameIgnoreCase("Trail Runner")).thenReturn(false);

            mockMvc.perform(get("/api/v1/products/exists").param("name", "Trail Runner"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.exists").value(false));
        }
    }

    @Nested
    class WritesWithoutLogin {

        @Test
        void create_returns401() throws Exception {
            mockMvc.perform(post("/api/v1/products")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_PRODUCT))
                    .andExpect(status().isUnauthorized());

            verifyNoInteractions(productService);
        }

        @Test
        void stockAdjustment_returns401() throws Exception {
            mockMvc.perform(post("/api/v1/products/1/stock-adjustments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"delta": 5}
                                    """))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @WithMockUser(roles = "ADMIN")
    class WritesAsAdmin {

        @Test
        void create_returns201WithLocation_andSendsTheNormalizedName() throws Exception {
            when(productService.addProduct(any(ProductCreateRequest.class))).thenReturn(TRAIL_RUNNER);

            mockMvc.perform(post("/api/v1/products")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_PRODUCT))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", "http://localhost/api/v1/products/1"))
                    .andExpect(jsonPath("$.name").value("Trail Runner"));

            verify(productService).addProduct(argThat(request -> request.name().equals("Trail Runner")));
        }

        @Test
        void create_priceWithThreeDecimals_returns400() throws Exception {
            mockMvc.perform(post("/api/v1/products")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "Trail Runner", "price": 9.999, "stock": 5, "categoryId": 3}
                                    """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("decimals")));

            verifyNoInteractions(productService);
        }

        @Test
        void create_missingFields_returns400ListingEachProblem() throws Exception {
            mockMvc.perform(post("/api/v1/products")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "Trail Runner"}
                                    """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("Price is required")))
                    .andExpect(jsonPath("$.message").value(containsString("Stock is required")))
                    .andExpect(jsonPath("$.message").value(containsString("Category ID is required")));
        }

        @Test
        void create_duplicateName_returns409() throws Exception {
            when(productService.addProduct(any(ProductCreateRequest.class)))
                    .thenThrow(new ResourceConflictException("Product with name = Trail Runner exists"));

            mockMvc.perform(post("/api/v1/products")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_PRODUCT))
                    .andExpect(status().isConflict());
        }

        @Test
        void update_returns200() throws Exception {
            when(productService.updateProduct(eq(1L), any(ProductUpdateRequest.class)))
                    .thenReturn(TRAIL_RUNNER);

            mockMvc.perform(put("/api/v1/products/1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "Trail Runner", "price": 99.90, "categoryId": 3}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(1));
        }

        @Test
        void stockAdjustment_passesTheDelta() throws Exception {
            when(productService.adjustStock(1L, -2)).thenReturn(TRAIL_RUNNER);

            mockMvc.perform(post("/api/v1/products/1/stock-adjustments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"delta": -2}
                                    """))
                    .andExpect(status().isOk());

            verify(productService).adjustStock(1L, -2);
        }

        @Test
        void stockAdjustment_outsideTheAllowedRange_returns400() throws Exception {
            mockMvc.perform(post("/api/v1/products/1/stock-adjustments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"delta": 2000000}
                                    """))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(productService);
        }

        @Test
        void stockAdjustment_missingDelta_returns400() throws Exception {
            mockMvc.perform(post("/api/v1/products/1/stock-adjustments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("Delta is required")));
        }

        @Test
        void activate_returns200() throws Exception {
            when(productService.activateProduct(1L)).thenReturn(TRAIL_RUNNER);

            mockMvc.perform(post("/api/v1/products/1/activate"))
                    .andExpect(status().isOk());
        }

        @Test
        void delete_returns204() throws Exception {
            mockMvc.perform(delete("/api/v1/products/1"))
                    .andExpect(status().isNoContent());

            verify(productService).deleteProduct(1L);
        }
    }
}
