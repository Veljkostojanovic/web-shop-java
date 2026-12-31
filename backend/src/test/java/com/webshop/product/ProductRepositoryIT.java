package com.webshop.product;

import com.webshop.category.Category;
import com.webshop.category.CategoryRepository;
import com.webshop.common.persistence.ConstraintViolations;
import com.webshop.config.JpaAuditingConfig;
import com.webshop.support.TestcontainersConfig;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static com.webshop.support.TestData.aProduct;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfig.class, JpaAuditingConfig.class})
class ProductRepositoryIT {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Category shoes;
    private Category bags;

    private static ProductFilterDto nameFilter(String name) {
        return new ProductFilterDto(name, null, null, null, null);
    }

    @BeforeEach
    void createCategories() {
        shoes = categoryRepository.saveAndFlush(new Category("Shoes"));
        bags = categoryRepository.saveAndFlush(new Category("Bags"));
    }

    private Product save(String name, String price, int stock, Category category) {
        return productRepository.saveAndFlush(
                aProduct().named(name).withPrice(price).withStock(stock).in(category).build());
    }

    private Product saveArchived(String name) {
        Product product = save(name, "10.00", 1, shoes);
        product.archive();
        productRepository.flush();
        return product;
    }

    private List<String> catalogNames(ProductFilterDto filter) {
        return productRepository.findAll(ProductSpecification.forCatalog(filter), Sort.by("name"))
                .stream().map(Product::getName).toList();
    }

    private List<String> adminNames(AdminProductFilter filter) {
        return productRepository.findAll(ProductSpecification.forAdmin(filter), Sort.by("name"))
                .stream().map(Product::getName).toList();
    }

    @Nested
    class CatalogSpecification {

        @Test
        void showsOnlyActiveProducts() {
            save("Trail Runner", "99.90", 5, shoes);
            saveArchived("Old Sandal");

            assertThat(catalogNames(null)).containsExactly("Trail Runner");
        }

        @Test
        void nameFilter_isACaseInsensitiveContains() {
            save("Trail Runner", "99.90", 5, shoes);
            save("Road Runner", "89.90", 5, shoes);
            save("Hiking Boot", "129.90", 5, shoes);

            assertThat(catalogNames(nameFilter("RUNNER"))).containsExactly("Road Runner", "Trail Runner");
        }

        @Test
        void nameFilter_treatsPercentLiterally() {
            save("50% Off Socks", "5.00", 5, shoes);
            save("500 Club Socks", "7.00", 5, shoes);

            assertThat(catalogNames(nameFilter("50%"))).containsExactly("50% Off Socks");
        }

        @Test
        void nameFilter_treatsUnderscoreLiterally() {
            save("Cap A_B", "15.00", 5, bags);
            save("Cap AxB", "15.00", 5, bags);

            assertThat(catalogNames(nameFilter("_"))).containsExactly("Cap A_B");
        }

        @Test
        void priceBounds_areInclusive() {
            save("Ten", "10.00", 5, shoes);
            save("Twenty", "20.00", 5, shoes);
            save("Thirty", "30.00", 5, shoes);
            ProductFilterDto tenToTwenty = new ProductFilterDto(null, null,
                    new BigDecimal("10.00"), new BigDecimal("20.00"), null);

            assertThat(catalogNames(tenToTwenty)).containsExactly("Ten", "Twenty");
        }

        @Test
        void filtersCombine_categoryAndMinimumStock() {
            save("Trail Runner", "99.90", 5, shoes);
            save("Sold Out Runner", "99.90", 0, shoes);
            save("Weekend Bag", "59.90", 5, bags);
            ProductFilterDto shoesInStock = new ProductFilterDto(null, shoes.getId(), null, null, 1);

            assertThat(catalogNames(shoesInStock)).containsExactly("Trail Runner");
        }

        @Test
        void paging_countsEveryMatch_butReturnsOnePage() {
            save("A", "10.00", 5, shoes);
            save("B", "10.00", 5, shoes);
            save("C", "10.00", 5, shoes);

            Page<Product> firstPage = productRepository.findAll(
                    ProductSpecification.forCatalog(null), PageRequest.of(0, 2, Sort.by("name")));

            assertThat(firstPage.getTotalElements()).isEqualTo(3);
            assertThat(firstPage.getContent()).extracting(Product::getName).containsExactly("A", "B");
        }
    }

    @Nested
    class AdminSpecification {

        @Test
        void withoutStatus_returnsEveryStatus() {
            save("Trail Runner", "99.90", 5, shoes);
            saveArchived("Old Sandal");
            AdminProductFilter anyStatus = new AdminProductFilter(null, null, null, null, null, null);

            assertThat(adminNames(anyStatus)).containsExactly("Old Sandal", "Trail Runner");
        }

        @Test
        void withArchivedStatus_returnsOnlyArchived() {
            save("Trail Runner", "99.90", 5, shoes);
            saveArchived("Old Sandal");
            AdminProductFilter archivedOnly = new AdminProductFilter(null, null, null, null, null,
                    ProductStatus.ARCHIVED);

            assertThat(adminNames(archivedOnly)).containsExactly("Old Sandal");
        }
    }

    @Nested
    class Queries {

        @Test
        void findById_loadsTheCategoryInTheSameQuery() {
            Product saved = save("Trail Runner", "99.90", 5, shoes);
            entityManager.clear();

            Product loaded = productRepository.findById(saved.getId()).orElseThrow();

            assertThat(Hibernate.isInitialized(loaded.getCategory())).isTrue();
        }

        @Test
        void findByIdForUpdate_doesNotFetchTheCategory() {
            Product saved = save("Trail Runner", "99.90", 5, shoes);
            entityManager.clear();

            Product locked = productRepository.findByIdForUpdate(saved.getId()).orElseThrow();

            assertThat(Hibernate.isInitialized(locked.getCategory())).isFalse();
        }

        @Test
        void findAllByIdInWithLock_returnsRowsOrderedById() {
            Product first = save("A", "10.00", 5, shoes);
            Product second = save("B", "10.00", 5, shoes);
            Product third = save("C", "10.00", 5, shoes);

            List<Product> locked = productRepository.findAllByIdInWithLock(
                    List.of(third.getId(), first.getId(), second.getId()));

            assertThat(locked).extracting(Product::getId)
                    .containsExactly(first.getId(), second.getId(), third.getId());
        }

        @Test
        void existsByCategoryIdAndStatus_onlyCountsThatStatus() {
            save("Trail Runner", "99.90", 5, shoes);
            Product archivedBag = save("Old Bag", "19.90", 5, bags);
            archivedBag.archive();
            productRepository.flush();

            assertThat(productRepository.existsByCategoryIdAndStatus(shoes.getId(), ProductStatus.ACTIVE))
                    .isTrue();
            assertThat(productRepository.existsByCategoryIdAndStatus(bags.getId(), ProductStatus.ACTIVE))
                    .isFalse();
        }

        @Test
        void existsByNameIgnoreCaseAndIdNot_ignoresTheProductItself() {
            Product runner = save("Trail Runner", "99.90", 5, shoes);
            Product boot = save("Hiking Boot", "129.90", 5, shoes);

            assertThat(productRepository.existsByNameIgnoreCaseAndIdNot("TRAIL RUNNER", runner.getId()))
                    .isFalse();
            assertThat(productRepository.existsByNameIgnoreCaseAndIdNot("TRAIL RUNNER", boot.getId()))
                    .isTrue();
        }
    }

    @Nested
    class DatabaseConstraints {

        @Test
        void uniqueIndex_rejectsTheSameNameInAnotherCase_andTheServiceRecognisesIt() {
            save("Trail Runner", "99.90", 5, shoes);

            assertThatThrownBy(() -> save("TRAIL RUNNER", "89.90", 5, shoes))
                    .isInstanceOfSatisfying(DataIntegrityViolationException.class, error ->
                            assertThat(ConstraintViolations.isViolationOf(error, "uk_products_name")).isTrue());
        }

        @Test
        void negativeStock_isRejectedByTheDatabaseToo() {
            Product product = save("Trail Runner", "99.90", 5, shoes);

            String makeStockNegative = "UPDATE products SET stock = -1 WHERE id = ?";

            assertThatThrownBy(() -> jdbc.update(makeStockNegative, product.getId()))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void auditing_fillsTimestamps() {
            Product product = save("Trail Runner", "99.90", 5, shoes);

            assertThat(product.getCreatedAt()).isNotNull();
            assertThat(product.getUpdatedAt()).isNotNull();
        }
    }
}
