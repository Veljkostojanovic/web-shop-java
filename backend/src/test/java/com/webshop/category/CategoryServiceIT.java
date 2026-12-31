package com.webshop.category;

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


class CategoryServiceIT extends IntegrationTest {

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private Fixtures fixtures;

    @Test
    void withoutAUser_creatingIsRefused() {
        assertThatThrownBy(() -> categoryService.addCategory(new CategoryCreateRequest("Shoes")))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
        assertThat(categoryRepository.count()).isZero();
    }

    @Test
    @WithMockUser(roles = "USER")
    void regularUser_cannotCreate() {
        assertThatThrownBy(() -> categoryService.addCategory(new CategoryCreateRequest("Shoes")))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(categoryRepository.count()).isZero();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_creates_andTheSameNameInAnotherCaseIsRefused() {
        categoryService.addCategory(new CategoryCreateRequest("Shoes"));

        assertThatThrownBy(() -> categoryService.addCategory(new CategoryCreateRequest("SHOES")))
                .isInstanceOf(ResourceConflictException.class);
        assertThat(categoryRepository.count()).isEqualTo(1);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void deleting_isRefusedWhileTheCategoryHasActiveProducts() {
        Category shoes = fixtures.category();
        fixtures.product(shoes, 5);

        assertThatThrownBy(() -> categoryService.deleteCategory(shoes.getId()))
                .isInstanceOf(ResourceConflictException.class);
        assertThat(categoryRepository.findById(shoes.getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void archiving_succeedsOnceItsProductsAreArchived_andHidesItPublicly() {
        Category shoes = fixtures.category();
        fixtures.archivedProduct(shoes);

        categoryService.deleteCategory(shoes.getId());

        assertThat(categoryService.getAllCategories(PageRequest.of(0, 20)).getContent()).isEmpty();
        assertThat(categoryService.adminSearch(CategoryStatus.ARCHIVED, PageRequest.of(0, 20)).getContent())
                .extracting(CategoryAdminResponse::name)
                .containsExactly(shoes.getName());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void activation_bringsAnArchivedCategoryBack() {
        Category shoes = fixtures.archive(fixtures.category());

        categoryService.activateCategory(shoes.getId());

        assertThat(categoryService.getCategoryById(shoes.getId()).name()).isEqualTo(shoes.getName());
    }
}
