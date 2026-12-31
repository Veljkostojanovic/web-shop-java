package com.webshop.cache;

import com.webshop.category.Category;
import com.webshop.category.CategoryService;
import com.webshop.category.CategoryUpdateRequest;
import com.webshop.common.exceptions.DomainValidationException;
import com.webshop.order.OrderService;
import com.webshop.product.Product;
import com.webshop.product.ProductService;
import com.webshop.support.Fixtures;
import com.webshop.support.IntegrationTest;
import com.webshop.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogCacheIT extends IntegrationTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private Fixtures fixtures;

    private static String productKey(Long id) {
        return CacheConfig.KEY_PREFIX + CacheNames.PRODUCT + "::" + id;
    }

    private static String categoryKey(Long id) {
        return CacheConfig.KEY_PREFIX + CacheNames.CATEGORY + "::" + id;
    }

    @Test
    void firstRead_fillsTheCache_andTheSecondRead_neverTouchesTheDatabase() {
        Product product = fixtures.product(5);

        productService.getProductById(product.getId());
        assertThat(redis.hasKey(productKey(product.getId()))).isTrue();

        jdbc.update("UPDATE products SET name = 'Changed behind the cache' WHERE id = ?", product.getId());

        assertThat(productService.getProductById(product.getId()).name()).isEqualTo(product.getName());
    }

    @Test
    void cachedValue_isPlainJson_underAVersionedKey_withATtl() {
        Product product = fixtures.product(5);

        productService.getProductById(product.getId());

        assertThat(redis.opsForValue().get(productKey(product.getId())))
                .startsWith("{")
                .contains("\"name\":\"" + product.getName() + "\"");
        assertThat(redis.getExpire(productKey(product.getId()))).isPositive();
    }

    @Test
    void adjustingStock_evictsTheProduct_afterCommit() throws Exception {
        Product product = fixtures.product(5);
        productService.getProductById(product.getId());

        asAdmin(() -> productService.adjustStock(product.getId(), 3));

        assertThat(redis.hasKey(productKey(product.getId()))).isFalse();
        assertThat(productService.getProductById(product.getId()).stock()).isEqualTo(8);
    }

    @Test
    void aFailedWrite_rollsBack_andKeepsTheCachedEntry() {
        Product product = fixtures.product(5);
        productService.getProductById(product.getId());

        assertThatThrownBy(() -> asAdmin(() -> productService.adjustStock(product.getId(), -50)))
                .isInstanceOf(DomainValidationException.class);

        assertThat(redis.hasKey(productKey(product.getId()))).isTrue();
    }

    @Test
    void placingAnOrder_evictsTheProductsWhoseStockChanged() throws Exception {
        Product product = fixtures.product(5);
        User ana = fixtures.user();
        fixtures.cartWith(ana, product, 2);
        productService.getProductById(product.getId());

        asUser(() -> orderService.createOrder(ana.getId()));

        assertThat(productService.getProductById(product.getId()).stock()).isEqualTo(3);
    }

    @Test
    void renamingACategory_evictsIt_andClearsEveryCachedProduct() throws Exception {
        Category shoes = fixtures.category();
        Product product = fixtures.product(shoes, 5);
        categoryService.getCategoryById(shoes.getId());
        productService.getProductById(product.getId());

        asAdmin(() -> categoryService.updateCategory(shoes.getId(), new CategoryUpdateRequest("Running shoes")));

        assertThat(redis.hasKey(categoryKey(shoes.getId()))).isFalse();
        assertThat(redis.hasKey(productKey(product.getId()))).isFalse();
        assertThat(productService.getProductById(product.getId()).category().name()).isEqualTo("Running shoes");
    }
}
