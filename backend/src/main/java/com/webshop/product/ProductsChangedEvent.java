package com.webshop.product;

import java.util.Collection;
import java.util.List;

public record ProductsChangedEvent(List<Long> productIds) {

    public ProductsChangedEvent {
        productIds = List.copyOf(productIds);
    }

    public static ProductsChangedEvent of(Long productId) {
        return new ProductsChangedEvent(List.of(productId));
    }

    public static ProductsChangedEvent of(Collection<Long> productIds) {
        return new ProductsChangedEvent(List.copyOf(productIds));
    }
}