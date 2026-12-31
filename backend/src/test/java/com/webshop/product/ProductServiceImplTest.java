package com.webshop.product;

import com.webshop.category.Category;
import com.webshop.category.CategoryRepository;
import com.webshop.category.CategoryStatus;
import com.webshop.common.exceptions.BadRequestException;
import com.webshop.common.exceptions.DomainValidationException;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Optional;

import static com.webshop.support.TestData.aProduct;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceImplTest {

    private static final Long ID = 1L;
    private static final Long CATEGORY_ID = 3L;
    private static final Pageable FIRST_PAGE = PageRequest.of(0, 20);

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private ApplicationEventPublisher events;

    @InjectMocks
    private ProductServiceImpl service;

    private static DataIntegrityViolationException violationOf(String constraint) {
        SQLException sqlError = new SQLException("duplicate key value violates unique constraint");
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", sqlError, constraint));
    }

    private static ProductCreateRequest createRequest(String name) {
        return new ProductCreateRequest(name, "Light trail shoe", new BigDecimal("99.90"), 5, CATEGORY_ID);
    }

    private static ProductUpdateRequest updateRequest(String name) {
        return new ProductUpdateRequest(name, "New description", new BigDecimal("49.50"), CATEGORY_ID);
    }

    private void stubSearchResult() {
        when(productRepository.findAll(ArgumentMatchers.<Specification<Product>>any(), any(Pageable.class)))
                .thenReturn(Page.empty());
    }

    private Pageable capturedPageable() {
        ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
        verify(productRepository).findAll(ArgumentMatchers.<Specification<Product>>any(), used.capture());
        return used.getValue();
    }

    private void givenActiveProduct(Product product) {
        when(productRepository.findByIdAndStatus(ID, ProductStatus.ACTIVE)).thenReturn(Optional.of(product));
    }

    @Nested
    class Search {

        @Test
        void withoutSort_sortsById() {
            stubSearchResult();

            service.search(null, FIRST_PAGE);

            assertThat(capturedPageable().getSort()).isEqualTo(Sort.by("id"));
        }

        @Test
        void minPriceAboveMaxPrice_isRejectedBeforeQuerying() {
            ProductFilterDto filter = new ProductFilterDto(null, null,
                    new BigDecimal("50"), new BigDecimal("10"), null);

            assertThatThrownBy(() -> service.search(filter, FIRST_PAGE))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("minPrice");
            verifyNoInteractions(productRepository);
        }

        @Test
        void equalMinAndMaxPrice_isAllowed() {
            stubSearchResult();
            ProductFilterDto filter = new ProductFilterDto(null, null,
                    new BigDecimal("10"), new BigDecimal("10"), null);

            service.search(filter, FIRST_PAGE);

            capturedPageable();
        }

        @Test
        void sortingByStock_isNotAllowedForCustomers() {
            Pageable byStock = PageRequest.of(0, 20, Sort.by("stock"));

            assertThatThrownBy(() -> service.search(null, byStock))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    class AdminSearch {

        @Test
        void withoutSort_showsRecentlyUpdatedFirst() {
            stubSearchResult();

            service.adminSearch(null, FIRST_PAGE);

            assertThat(capturedPageable().getSort()).isEqualTo(
                    Sort.by(Sort.Direction.DESC, "updatedAt").and(Sort.by(Sort.Direction.ASC, "id")));
        }

        @Test
        void adminMaySortByStock() {
            stubSearchResult();

            service.adminSearch(null, PageRequest.of(0, 20, Sort.by("stock")));

            assertThat(capturedPageable().getSort().getOrderFor("stock")).isNotNull();
        }

        @Test
        void minPriceAboveMaxPrice_isRejected() {
            AdminProductFilter filter = new AdminProductFilter(null, null,
                    new BigDecimal("50"), new BigDecimal("10"), null, ProductStatus.ARCHIVED);

            assertThatThrownBy(() -> service.adminSearch(filter, FIRST_PAGE))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    class AddProduct {

        @Test
        void savesTheProductInItsActiveCategory() {
            Category shoes = new Category("Shoes");
            when(productRepository.existsByNameIgnoreCase("Trail Runner")).thenReturn(false);
            when(categoryRepository.findByIdAndStatus(CATEGORY_ID, CategoryStatus.ACTIVE))
                    .thenReturn(Optional.of(shoes));
            when(productRepository.saveAndFlush(any(Product.class))).thenAnswer(call -> call.getArgument(0));

            ProductResponse response = service.addProduct(createRequest("  Trail   Runner "));

            assertThat(response.name()).isEqualTo("Trail Runner");
            assertThat(response.price()).isEqualByComparingTo("99.90");
            assertThat(response.stock()).isEqualTo(5);
            assertThat(response.category().name()).isEqualTo("Shoes");
        }

        @Test
        void duplicateName_isRejected_beforeTheCategoryIsEvenLoaded() {
            when(productRepository.existsByNameIgnoreCase("Trail Runner")).thenReturn(true);

            assertThatThrownBy(() -> service.addProduct(createRequest("Trail Runner")))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessageContaining("Trail Runner");
            verifyNoInteractions(categoryRepository);
            verify(productRepository, never()).saveAndFlush(any(Product.class));
        }

        @Test
        void missingOrArchivedCategory_isNotFound() {
            when(productRepository.existsByNameIgnoreCase("Trail Runner")).thenReturn(false);
            when(categoryRepository.findByIdAndStatus(CATEGORY_ID, CategoryStatus.ACTIVE))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.addProduct(createRequest("Trail Runner")))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Category");
            verify(productRepository, never()).saveAndFlush(any(Product.class));
        }

        @Test
        void raceOnTheUniqueIndex_isTranslatedToConflict() {
            when(productRepository.existsByNameIgnoreCase("Trail Runner")).thenReturn(false);
            when(categoryRepository.findByIdAndStatus(CATEGORY_ID, CategoryStatus.ACTIVE))
                    .thenReturn(Optional.of(new Category("Shoes")));
            when(productRepository.saveAndFlush(any(Product.class)))
                    .thenThrow(violationOf("uk_products_name_ci"));

            assertThatThrownBy(() -> service.addProduct(createRequest("Trail Runner")))
                    .isInstanceOf(ResourceConflictException.class);
        }

        @Test
        void nullRequest_isRejected() {
            assertThatThrownBy(() -> service.addProduct(null))
                    .isInstanceOf(BadRequestException.class);
            verifyNoInteractions(productRepository, categoryRepository);
        }
    }

    @Nested
    class UpdateProduct {

        @Test
        void changesNameDescriptionPriceAndCategory() {
            Product product = aProduct().named("Old Name").build();
            Category bags = new Category("Bags");
            when(productRepository.existsByNameIgnoreCaseAndIdNot("New Name", ID)).thenReturn(false);
            givenActiveProduct(product);
            when(categoryRepository.findByIdAndStatus(CATEGORY_ID, CategoryStatus.ACTIVE))
                    .thenReturn(Optional.of(bags));

            ProductResponse response = service.updateProduct(ID, updateRequest("New Name"));

            assertThat(product.getName()).isEqualTo("New Name");
            assertThat(product.getDescription()).isEqualTo("New description");
            assertThat(product.getPrice()).isEqualByComparingTo("49.50");
            assertThat(product.getCategory()).isSameAs(bags);
            assertThat(response.category().name()).isEqualTo("Bags");
            verify(productRepository).flush();
            verify(events).publishEvent(ProductsChangedEvent.of(ID));
        }

        @Test
        void nameTakenByAnotherProduct_isRejected_withoutLoadingTheProduct() {
            when(productRepository.existsByNameIgnoreCaseAndIdNot("Taken", ID)).thenReturn(true);

            assertThatThrownBy(() -> service.updateProduct(ID, updateRequest("Taken")))
                    .isInstanceOf(ResourceConflictException.class);
            verify(productRepository, never()).findByIdAndStatus(anyLong(), any());
        }

        @Test
        void missingOrArchivedProduct_isNotFound() {
            when(productRepository.existsByNameIgnoreCaseAndIdNot("New Name", ID)).thenReturn(false);
            when(productRepository.findByIdAndStatus(ID, ProductStatus.ACTIVE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateProduct(ID, updateRequest("New Name")))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void raceOnTheUniqueIndex_isTranslatedToConflict() {
            when(productRepository.existsByNameIgnoreCaseAndIdNot("New Name", ID)).thenReturn(false);
            when(productRepository.findByIdAndStatus(ID, ProductStatus.ACTIVE))
                    .thenReturn(Optional.of(aProduct().build()));
            when(categoryRepository.findByIdAndStatus(CATEGORY_ID, CategoryStatus.ACTIVE))
                    .thenReturn(Optional.of(new Category("Bags")));
            doThrow(violationOf("uk_products_name_ci")).when(productRepository).flush();

            assertThatThrownBy(() -> service.updateProduct(ID, updateRequest("New Name")))
                    .isInstanceOf(ResourceConflictException.class)
                    .hasMessageContaining("New Name");
        }

        @Test
        void nullRequest_isRejected() {
            assertThatThrownBy(() -> service.updateProduct(ID, null))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    class AdjustStock {

        @Test
        void loadsTheProductWithARowLock_andAppliesTheDelta() {
            Product product = aProduct().withStock(10).build();
            when(productRepository.findByIdForUpdate(ID)).thenReturn(Optional.of(product));

            ProductResponse response = service.adjustStock(ID, -4);

            assertThat(response.stock()).isEqualTo(6);
            verify(productRepository, never()).findById(anyLong());
        }

        @Test
        void deltaBelowZero_isRejected_andKeepsTheStock() {
            Product product = aProduct().withStock(10).build();
            when(productRepository.findByIdForUpdate(ID)).thenReturn(Optional.of(product));

            assertThatThrownBy(() -> service.adjustStock(ID, -11))
                    .isInstanceOf(DomainValidationException.class);
            assertThat(product.getStock()).isEqualTo(10);
            verifyNoInteractions(events);
        }

        @Test
        void missingProduct_isNotFound() {
            when(productRepository.findByIdForUpdate(ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.adjustStock(ID, 5))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    class Lifecycle {

        @Test
        void delete_archivesTheProduct() {
            Product product = aProduct().build();
            givenActiveProduct(product);

            service.deleteProduct(ID);

            assertThat(product.getStatus()).isEqualTo(ProductStatus.ARCHIVED);
        }

        @Test
        void delete_missingProduct_isNotFound() {
            when(productRepository.findByIdAndStatus(ID, ProductStatus.ACTIVE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deleteProduct(ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void activate_findsArchivedProducts_andMakesThemActive() {
            Product product = aProduct().build();
            product.archive();
            when(productRepository.findById(ID)).thenReturn(Optional.of(product));

            service.activateProduct(ID);

            assertThat(product.isActive()).isTrue();
        }

        @Test
        void activate_missingProduct_isNotFound() {
            when(productRepository.findById(ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.activateProduct(ID))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    class Reads {

        @Test
        void getProductById_seesOnlyActiveProducts() {
            when(productRepository.findByIdAndStatus(ID, ProductStatus.ACTIVE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getProductById(ID))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(productRepository, never()).findById(anyLong());
        }

        @Test
        void getProductForAdmin_seesArchivedProducts_withTheirStatus() {
            Product product = aProduct().build();
            product.archive();
            when(productRepository.findById(ID)).thenReturn(Optional.of(product));

            ProductAdminResponse response = service.getProductForAdmin(ID);

            assertThat(response.status()).isEqualTo(ProductStatus.ARCHIVED);
        }

        @Test
        void existsByNameIgnoreCase_normalizesBeforeQuerying() {
            when(productRepository.existsByNameIgnoreCase("trail runner")).thenReturn(true);

            assertThat(service.existsByNameIgnoreCase("  trail   runner ")).isTrue();
        }
    }
}
