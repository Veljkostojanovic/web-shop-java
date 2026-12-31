package com.webshop.cache;

import com.webshop.category.CategoryChangedEvent;
import com.webshop.product.ProductsChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class CatalogCacheEvictionListener {

    private final CacheManager cacheManager;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProductsChanged(ProductsChangedEvent event) {
        Cache products = cacheManager.getCache(CacheNames.PRODUCT);
        if (products == null) {
            return;
        }
        for (Long productId : event.productIds()) {
            safely("evict product " + productId, () -> products.evict(productId));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCategoryChanged(CategoryChangedEvent event) {
        Cache categories = cacheManager.getCache(CacheNames.CATEGORY);
        if (categories != null) {
            safely("evict category " + event.categoryId(), () -> categories.evict(event.categoryId()));
        }

        if (event.renamed()) {
            Cache products = cacheManager.getCache(CacheNames.PRODUCT);
            if (products != null) {
                safely("clear product cache after category rename", products::clear);
            }
        }
    }

    private static void safely(String action, Runnable cacheOperation) {
        try {
            cacheOperation.run();
        } catch (RuntimeException e) {
            log.warn("Cache operation failed ({}); entry expires with its TTL: {}", action, e.getMessage());
        }
    }
}