package com.webshop.category;

import com.webshop.common.exceptions.BadRequestException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.product.ProductRepository;
import com.webshop.product.ProductStatus;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.*;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CategoryServiceImplTest {

    private static final Long ID = 1L;
    private static final Pageable FIRST_PAGE = PageRequest.of(0, 20);

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ApplicationEventPublisher events;

    @InjectMocks
    private CategoryServiceImpl service;

    private static DataIntegrityViolationException violationOf(String constraint) {
        SQLException sqlError = new SQLException("duplicate key value violates unique constraint");
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", sqlError, constraint));
    }

    private void givenActiveCategory(Category category) {
        when(categoryRepository.findByIdAndStatus(ID, CategoryStatus.ACTIVE)).thenReturn(Optional.of(category));
    }

    @Nested
    class AddCategory {

        @Test
        void savesAnActiveCategoryWithTheNormalizedName() {
            when(categoryRepository.existsByNameIgnoreCase("Running Shoes")).thenReturn(false);
            when(categoryRepository.saveAndFlush(any(Category.class))).thenAnswer(call -> call.getArgument(0));

            CategoryResponse response = service.addCategory(new CategoryCreateRequest("  Running   Shoes "));

            ArgumentCaptor<Category> saved = ArgumentCaptor.forClass(Category.class);
            verify(categoryRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getName()).isEqualTo("Running Shoes");
            assertThat(saved.getValue().isActive()).isTrue();
            assertThat(response.name()).isEqualTo("Running Shoes");
        }

        @Test
        void duplicateName_isRejectedWithoutSaving() {
            when(categoryRepository.existsByNameIgnoreCase("Shoes")).thenReturn(true);

            assertThatThrownBy(() -> service.addCategory(new CategoryCreateRequest("Shoes")))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Category already exists");
            verify(categoryRepository, never()).saveAndFlush(any(Category.class));
        }

        @Test
        void raceOnTheUniqueIndex_isTranslatedToConflict() {
            when(categoryRepository.existsByNameIgnoreCase("Shoes")).thenReturn(false);
            when(categoryRepository.saveAndFlush(any(Category.class)))
                    .thenThrow(violationOf("uk_categories_name_ci"));

            assertThatThrownBy(() -> service.addCategory(new CategoryCreateRequest("Shoes")))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessage("Category already exists");
        }

        @Test
        void otherIntegrityErrors_areNotHidden() {
            when(categoryRepository.existsByNameIgnoreCase("Shoes")).thenReturn(false);
            when(categoryRepository.saveAndFlush(any(Category.class)))
                    .thenThrow(violationOf("ck_categories_status"));

            assertThatThrownBy(() -> service.addCategory(new CategoryCreateRequest("Shoes")))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void nullRequest_isRejected() {
            assertThatThrownBy(() -> service.addCategory(null))
                    .isInstanceOf(BadRequestException.class);
            verifyNoInteractions(categoryRepository);
        }
    }

    @Nested
    class UpdateCategory {

        @Test
        void renamesTheActiveCategory() {
            Category shoes = new Category("Shoes");
            givenActiveCategory(shoes);
            when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Trail Shoes", ID)).thenReturn(false);

            CategoryResponse response = service.updateCategory(ID, new CategoryUpdateRequest(" Trail  Shoes "));

            assertThat(shoes.getName()).isEqualTo("Trail Shoes");
            assertThat(response.name()).isEqualTo("Trail Shoes");
            verify(categoryRepository).flush();
        }

        @Test
        void sameName_changesNothing() {
            Category shoes = new Category("Shoes");
            givenActiveCategory(shoes);

            CategoryResponse response = service.updateCategory(ID, new CategoryUpdateRequest("Shoes"));

            assertThat(response.name()).isEqualTo("Shoes");
            verify(categoryRepository, never()).existsByNameIgnoreCaseAndIdNot(anyString(), anyLong());
            verify(categoryRepository, never()).flush();
        }

        @Test
        void caseOnlyRename_isAllowed() {
            Category shoes = new Category("shoes");
            givenActiveCategory(shoes);
            when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Shoes", ID)).thenReturn(false);

            service.updateCategory(ID, new CategoryUpdateRequest("Shoes"));

            assertThat(shoes.getName()).isEqualTo("Shoes");
        }

        @Test
        void nameTakenByAnotherCategory_isRejectedAndKeepsTheOldName() {
            Category shoes = new Category("Shoes");
            givenActiveCategory(shoes);
            when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Bags", ID)).thenReturn(true);

            assertThatThrownBy(() -> service.updateCategory(ID, new CategoryUpdateRequest("Bags")))
                    .isInstanceOf(ResourceConflictException.class);
            assertThat(shoes.getName()).isEqualTo("Shoes");
        }

        @Test
        void missingOrArchivedCategory_isNotFound() {
            when(categoryRepository.findByIdAndStatus(ID, CategoryStatus.ACTIVE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateCategory(ID, new CategoryUpdateRequest("Bags")))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining(String.valueOf(ID));
        }

        @Test
        void raceOnTheUniqueIndex_isTranslatedToConflict() {
            Category shoes = new Category("Shoes");
            givenActiveCategory(shoes);
            when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Bags", ID)).thenReturn(false);
            doThrow(violationOf("uk_categories_name_ci")).when(categoryRepository).flush();

            assertThatThrownBy(() -> service.updateCategory(ID, new CategoryUpdateRequest("Bags")))
                    .isInstanceOf(ResourceConflictException.class);
        }

        @Test
        void nullRequest_isRejected() {
            assertThatThrownBy(() -> service.updateCategory(ID, null))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    class Reads {

        @Test
        void getCategoryById_returnsTheActiveCategory() {
            when(categoryRepository.findByIdAndStatus(ID, CategoryStatus.ACTIVE))
                    .thenReturn(Optional.of(new Category("Shoes")));

            assertThat(service.getCategoryById(ID).name()).isEqualTo("Shoes");
        }

        @Test
        void getCategoryById_missing_isNotFound() {
            when(categoryRepository.findByIdAndStatus(ID, CategoryStatus.ACTIVE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getCategoryById(ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void getAllCategories_withoutSort_sortsByNameThenId() {
            when(categoryRepository.findAllByStatus(eq(CategoryStatus.ACTIVE), any(Pageable.class)))
                    .thenReturn(Page.empty());

            service.getAllCategories(FIRST_PAGE);

            ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
            verify(categoryRepository).findAllByStatus(eq(CategoryStatus.ACTIVE), used.capture());
            assertThat(used.getValue().getSort())
                    .isEqualTo(Sort.by("name").and(Sort.by(Sort.Direction.ASC, "id")));
        }

        @Test
        void getAllCategories_keepsAnAllowedSortAndAddsTheTieBreaker() {
            when(categoryRepository.findAllByStatus(eq(CategoryStatus.ACTIVE), any(Pageable.class)))
                    .thenReturn(Page.empty());

            service.getAllCategories(PageRequest.of(2, 5, Sort.by(Sort.Direction.DESC, "name")));

            ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
            verify(categoryRepository).findAllByStatus(eq(CategoryStatus.ACTIVE), used.capture());
            assertThat(used.getValue().getPageNumber()).isEqualTo(2);
            assertThat(used.getValue().getPageSize()).isEqualTo(5);
            assertThat(used.getValue().getSort())
                    .isEqualTo(Sort.by(Sort.Direction.DESC, "name").and(Sort.by(Sort.Direction.ASC, "id")));
        }

        @Test
        void getAllCategories_unknownSortField_isRejected() {
            Pageable sortedByCreatedAt = PageRequest.of(0, 20, Sort.by("createdAt"));

            assertThatThrownBy(() -> service.getAllCategories(sortedByCreatedAt))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("createdAt");
            verifyNoInteractions(categoryRepository);
        }

        @Test
        void existsByNameIgnoreCase_normalizesBeforeQuerying() {
            when(categoryRepository.existsByNameIgnoreCase("running shoes")).thenReturn(true);

            assertThat(service.existsByNameIgnoreCase("  running   shoes ")).isTrue();
        }
    }

    @Nested
    class AdminSearch {

        @Test
        void withoutStatus_returnsEveryStatus() {
            Category archived = new Category("Winter Boots");
            archived.archive();
            when(categoryRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(archived)));

            Page<CategoryAdminResponse> page = service.adminSearch(null, FIRST_PAGE);

            assertThat(page.getContent()).extracting(CategoryAdminResponse::status)
                    .containsExactly(CategoryStatus.ARCHIVED);
            verify(categoryRepository, never()).findAllByStatus(any(), any(Pageable.class));
        }

        @Test
        void withStatus_filtersByThatStatus() {
            when(categoryRepository.findAllByStatus(eq(CategoryStatus.ARCHIVED), any(Pageable.class)))
                    .thenReturn(Page.empty());

            service.adminSearch(CategoryStatus.ARCHIVED, FIRST_PAGE);

            verify(categoryRepository).findAllByStatus(eq(CategoryStatus.ARCHIVED), any(Pageable.class));
            verify(categoryRepository, never()).findAll(any(Pageable.class));
        }

        @Test
        void adminMaySortByAuditFields() {
            when(categoryRepository.findAll(any(Pageable.class))).thenReturn(Page.empty());

            service.adminSearch(null, PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "updatedAt")));

            ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
            verify(categoryRepository).findAll(used.capture());
            assertThat(used.getValue().getSort().getOrderFor("updatedAt")).isNotNull();
        }
    }

    @Nested
    class Archive {

        @Test
        void categoryWithActiveProducts_isRejectedAndStaysActive() {
            Category shoes = new Category("Shoes");
            givenActiveCategory(shoes);
            when(productRepository.existsByCategoryIdAndStatus(ID, ProductStatus.ACTIVE)).thenReturn(true);

            assertThatThrownBy(() -> service.deleteCategory(ID))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessageContaining("active products");
            assertThat(shoes.isActive()).isTrue();
        }

        @Test
        void categoryWithoutActiveProducts_isArchived() {
            Category shoes = new Category("Shoes");
            givenActiveCategory(shoes);
            when(productRepository.existsByCategoryIdAndStatus(ID, ProductStatus.ACTIVE)).thenReturn(false);

            service.deleteCategory(ID);

            assertThat(shoes.getStatus()).isEqualTo(CategoryStatus.ARCHIVED);
        }

        @Test
        void missingCategory_isNotFound_andProductsAreNeverChecked() {
            when(categoryRepository.findByIdAndStatus(ID, CategoryStatus.ACTIVE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deleteCategory(ID))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(productRepository);
        }
    }

    @Nested
    class Activate {

        @Test
        void archivedCategory_becomesActive() {
            Category shoes = new Category("Shoes");
            shoes.archive();
            when(categoryRepository.findById(ID)).thenReturn(Optional.of(shoes));

            CategoryResponse response = service.activateCategory(ID);

            assertThat(shoes.isActive()).isTrue();
            assertThat(response.name()).isEqualTo("Shoes");
        }

        @Test
        void missingCategory_isNotFound() {
            when(categoryRepository.findById(ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.activateCategory(ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }
}
