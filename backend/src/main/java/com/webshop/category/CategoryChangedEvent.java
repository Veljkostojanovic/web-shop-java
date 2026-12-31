package com.webshop.category;

public record CategoryChangedEvent(Long categoryId, boolean renamed) {
}