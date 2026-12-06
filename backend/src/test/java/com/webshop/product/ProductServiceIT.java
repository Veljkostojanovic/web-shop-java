package com.webshop.product;

import com.webshop.category.Category;
import com.webshop.common.exceptions.ResourceConflictException;
import com.webshop.common.exceptions.ResourceNotFoundException;
import com.webshop.support.Fixtures;
import com.webshop.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductServiceIT extends IntegrationTest {

    private static final PageRequest FIRST_PAGE = PageRequest.of(0, 20);

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private Fixtures fixtures;

    @Test
    void anyone_canSearchTheCatalog_andSeesOnlyActiveProducts() {
        Category shoes = fixtures.category();
        Product active = fixtures.product(shoes, 5);
        fixtures.archivedProduct(shoes);

        assertThat(productService.search(null, FIRST_PAGE).getContent())
                .extracting(ProductResponse::name)
                .containsExactly(active.getName());
    }

    @Test
    @WithMockUser(roles = "USER")
    void regularUser_cannotAddProducts() {
        Category shoes = fixtures.category();
        ProductCreateRequest request =
                new ProductCreateRequest("Trail Runner", null, new BigDecimal("99.90"), 5, shoes.getId());

        assertThatThrownBy(() -> productService.addProduct(request))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(productRepository.count()).isZero();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void admin_addsAProduct_andItAppearsInTheCatalog() {
        Category shoes = fixtures.category();

        productService.addProduct(
                new ProductCreateRequest("Trail Runner", null, new BigDecimal("99.90"), 5, shoes.getId()));

        assertThat(productService.search(null, FIRST_PAGE).getContent())
                .extracting(ProductResponse::name)
                .containsExactly("Trail Runner");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void archivedProduct_disappearsPublicly_butAdminsStillSeeIt() {
        Product product = fixtures.product(5);

        productService.deleteProduct(product.getId());

        assertThatThrownBy(() -> productService.getProductById(product.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(productService.getProductForAdmin(product.getId()).status())
                .isEqualTo(ProductStatus.ARCHIVED);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void archivedProduct_cannotBeActivated_whileItsCategoryIsArchived() {
        Category shoes = fixtures.category();
        Product product = fixtures.archivedProduct(shoes);
        fixtures.archive(shoes);

        assertThatThrownBy(() -> productService.activateProduct(product.getId()))
                .isInstanceOf(ResourceConflictException.class);
        assertThat(productService.getProductForAdmin(product.getId()).status())
                .isEqualTo(ProductStatus.ARCHIVED);
    }

    @Test
    void concurrentStockAdjustments_areBothApplied() throws Exception {
        Product product = fixtures.product(10);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            Future<ProductResponse> plusFive = pool.submit(() -> {
                go.await();
                return asAdmin(() -> productService.adjustStock(product.getId(), 5));
            });
            Future<ProductResponse> plusThree = pool.submit(() -> {
                go.await();
                return asAdmin(() -> productService.adjustStock(product.getId(), 3));
            });

            go.countDown();
            plusFive.get(10, TimeUnit.SECONDS);
            plusThree.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(productRepository.findById(product.getId()).orElseThrow().getStock()).isEqualTo(18);
    }
}
