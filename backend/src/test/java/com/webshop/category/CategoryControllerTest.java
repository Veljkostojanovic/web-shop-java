package com.webshop.category;

import com.webshop.JWT.CustomUserDetailsService;
import com.webshop.JWT.JwtService;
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
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = CategoryController.class)
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, GlobalExceptionHandler.class, SpringDataConfig.class})
class CategoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CategoryService categoryService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Nested
    class PublicReads {

        @Test
        void list_isPublic_andReturnsAPage() throws Exception {
            when(categoryService.getAllCategories(any(Pageable.class))).thenReturn(
                    new PageImpl<>(List.of(new CategoryResponse(1L, "Shoes")), PageRequest.of(0, 20), 1));

            mockMvc.perform(get("/api/v1/categories"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(1))
                    .andExpect(jsonPath("$.content[0].name").value("Shoes"))
                    .andExpect(jsonPath("$.page.totalElements").value(1));

            verify(categoryService, times(1)).getAllCategories(any(Pageable.class));
        }

        @Test
        void list_passesPagingandSorting_retursSortedList() throws Exception {
            when(categoryService.getAllCategories(any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(new CategoryResponse(1L, "Shoes"), new CategoryResponse(2L, "Running Shoes"))));

            mockMvc.perform((get("/api/v1/categories")
                            .param("page", "2").param("size", "5").param("sort", "name,desc")))
                    .andExpect(status().isOk());

            ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
            verify(categoryService, times(1)).getAllCategories(used.capture());
            assertThat(used.getValue().getPageNumber()).isEqualTo(2);
            assertThat(used.getValue().getPageSize()).isEqualTo(5);
            assertThat(used.getValue().getSort().getOrderFor("name").getDirection())
                    .isEqualTo(Sort.Direction.DESC);
        }

        @Test
        void getById_returnsTheCategory() throws Exception {
            when(categoryService.getCategoryById(1L))
                    .thenReturn(new CategoryResponse(1L, "Shoes"));

            mockMvc.perform(get("/api/v1/categories/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Shoes"));
        }

        @Test
        void getById_returns404WithMessage() throws Exception {
            when(categoryService.getCategoryById(99L))
                    .thenThrow(new ResourceNotFoundException("Category not found with ID: 99"));

            mockMvc.perform(get("/api/v1/categories/99"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.message").value("Category not found with ID: 99"));
        }

        @Test
        void getById_nonPositiveId_returns400() throws Exception {
            mockMvc.perform(get("/api/v1/categories/0"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));

            verifyNoInteractions(categoryService);
        }

        @Test
        void exists_isPublic() throws Exception {
            when(categoryService.existsByNameIgnoreCase("Shoes")).thenReturn(true);

            mockMvc.perform(get("/api/v1/categories/exists").param("name", "Shoes"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.exists").value(true));

            verify(categoryService, times(1)).existsByNameIgnoreCase("Shoes");
        }

        @Test
        void exists_blankName_returns400() throws Exception {
            mockMvc.perform(get("/api/v1/categories/exists").param("name", "     "))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));

            verifyNoInteractions(categoryService);
        }
    }

    @Nested
    class WritesWithoutLogin {

        @Test
        void create_returns401() throws Exception {

            mockMvc.perform(post("/api/v1/categories")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(""" 
                                    {"name": "Shoes"}
                                    """))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401));

            verifyNoInteractions(categoryService);
        }

        @Test
        void activate_returns401() throws Exception {

            mockMvc.perform(post("/api/v1/categories/1/activate"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401));

            verifyNoInteractions(categoryService);
        }
    }

    @Nested
    @WithMockUser(roles = "ADMIN")
    class WritesAsAdmin {

        @Test
        void create_returns201WithLocationAndBody() throws Exception {
            when(categoryService.addCategory(any(CategoryCreateRequest.class)))
                    .thenReturn(new CategoryResponse(1L, "Running Shoes"));

            mockMvc.perform(post("/api/v1/categories")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "  Running   Shoes "}
                                    """))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", "http://localhost/api/v1/categories/1"))
                    .andExpect(jsonPath("$.id").value(1))
                    .andExpect(jsonPath("$.name").value("Running Shoes"));

            verify(categoryService).addCategory(argThat(request -> request.name().equalsIgnoreCase("Running Shoes")));
        }

        @Test
        void create_blankName_returns400WithMessage() throws Exception {
            mockMvc.perform(post("/api/v1/categories")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                        {"name":  "       "}
                                    """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("Category name is required")));

            verifyNoInteractions(categoryService);
        }

        @Test
        void create_tooLongName_returns400WithMessage() throws Exception {
            String name = "a".repeat(Category.MAX_NAME_LENGTH + 1);

            mockMvc.perform(post("/api/v1/categories")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\": \"" + name + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("100")));

            verifyNoInteractions(categoryService);
        }

        @Test
        void create_malformedJson_returns400() throws Exception {
            mockMvc.perform(post("/api/v1/categories")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\": "))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void create_duplicate_returns409() throws Exception {
            when(categoryService.addCategory(any(CategoryCreateRequest.class)))
                    .thenThrow(new ResourceConflictException("Category already exists"));

            mockMvc.perform(post("/api/v1/categories")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "Shoes"}
                                    """))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Category already exists"));
        }

        @Test
        void update_returns200WithTheUpdatedCategory() throws Exception {
            when(categoryService.updateCategory(eq(1L), any(CategoryUpdateRequest.class)))
                    .thenReturn(new CategoryResponse(1L, "Trail Shoes"));

            mockMvc.perform(put("/api/v1/categories/1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "Trail Shoes"}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Trail Shoes"));
        }

        @Test
        void update_unknown_returns404() throws Exception {
            when(categoryService.updateCategory(eq(99L), any(CategoryUpdateRequest.class)))
                    .thenThrow(new ResourceNotFoundException("Category not found with ID: 99"));

            mockMvc.perform(put("/api/v1/categories/99")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "Trail Shoes"}
                                    """))
                    .andExpect(status().isNotFound());
        }

        @Test
        void delete_returns204() throws Exception {
            mockMvc.perform(delete("/api/v1/categories/1"))
                    .andExpect(status().isNoContent());

            verify(categoryService).deleteCategory(1L);
        }

        @Test
        void delete_withActiveProducts_returns409() throws Exception {
            String message = "Category 1 still has active products and cannot be archived";
            doThrow(new ResourceConflictException(message))
                    .when(categoryService).deleteCategory(1L);

            mockMvc.perform(delete("/api/v1/categories/1"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(containsString("active products")));
        }

        @Test
        void activate_returns200() throws Exception {
            when(categoryService.activateCategory(7L)).thenReturn(new CategoryResponse(7L, "Shoes"));

            mockMvc.perform(post("/api/v1/categories/7/activate"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(7));
        }
    }
}