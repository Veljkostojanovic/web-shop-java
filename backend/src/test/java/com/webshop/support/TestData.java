package com.webshop.support;

import com.webshop.category.Category;
import com.webshop.product.Product;
import com.webshop.user.User;
import com.webshop.user.UserRole;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

public final class TestData {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private TestData() {
    }

    public static String unique(String prefix) {
        return prefix + " " + SEQUENCE.incrementAndGet();
    }

    public static Category aCategory() {
        return new Category(unique("Category"));
    }

    public static ProductBuilder aProduct() {
        return new ProductBuilder();
    }

    public static UserBuilder aUser() {
        return new UserBuilder();
    }

    public static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    public static final class ProductBuilder {

        private String name = unique("Adidas Boston 13");
        private String description = "Light trail shoe";
        private BigDecimal price = new BigDecimal("99.90");
        private int stock = 10;
        private Category category;

        private ProductBuilder() {
        }

        public ProductBuilder named(String name) {
            this.name = name;
            return this;
        }

        public ProductBuilder withDescription(String description) {
            this.description = description;
            return this;
        }

        public ProductBuilder withPrice(String price) {
            this.price = new BigDecimal(price);
            return this;
        }

        public ProductBuilder withStock(int stock) {
            this.stock = stock;
            return this;
        }

        public ProductBuilder in(Category category) {
            this.category = category;
            return this;
        }

        public Product build() {
            return new Product(name, description, price, stock, category != null ? category : aCategory());
        }
    }

    public static final class UserBuilder {

        private static final String FAKE_HASH = "$2a$10$test-only-hash-never-used-to-log-in";

        private final int number = SEQUENCE.incrementAndGet();
        private String username = "user" + number;
        private String email = "user" + number + "@test.local";
        private String passwordHash = FAKE_HASH;
        private UserRole role = UserRole.USER;

        private UserBuilder() {
        }

        public UserBuilder named(String username) {
            this.username = username;
            this.email = username + "@test.local";
            return this;
        }

        public UserBuilder withEmail(String email) {
            this.email = email;
            return this;
        }

        public UserBuilder withPasswordHash(String passwordHash) {
            this.passwordHash = passwordHash;
            return this;
        }

        public UserBuilder admin() {
            this.role = UserRole.ADMIN;
            return this;
        }

        public User build() {
            return new User(email, username, passwordHash, role);
        }
    }
}
