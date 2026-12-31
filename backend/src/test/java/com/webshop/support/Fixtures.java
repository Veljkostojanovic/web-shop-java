package com.webshop.support;

import com.webshop.cart.Cart;
import com.webshop.cart.CartRepository;
import com.webshop.category.Category;
import com.webshop.category.CategoryRepository;
import com.webshop.order.OrderEntity;
import com.webshop.order.OrderRepository;
import com.webshop.product.Product;
import com.webshop.product.ProductRepository;
import com.webshop.user.User;
import com.webshop.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;


@Component
public class Fixtures {

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final UserRepository users;
    private final CartRepository carts;
    private final OrderRepository orders;
    private final PasswordEncoder passwordEncoder;

    public Fixtures(CategoryRepository categories, ProductRepository products, UserRepository users,
                    CartRepository carts, OrderRepository orders, PasswordEncoder passwordEncoder) {
        this.categories = categories;
        this.products = products;
        this.users = users;
        this.carts = carts;
        this.orders = orders;
        this.passwordEncoder = passwordEncoder;
    }

    public Category category() {
        return categories.saveAndFlush(TestData.aCategory());
    }

    public Category archive(Category category) {
        category.archive();
        return categories.saveAndFlush(category);
    }

    public Product product(Category category, int stock) {
        return products.saveAndFlush(TestData.aProduct().in(category).withStock(stock).build());
    }

    public Product product(int stock) {
        return product(category(), stock);
    }

    public Product archivedProduct(Category category) {
        Product product = TestData.aProduct().in(category).build();
        product.archive();
        return products.saveAndFlush(product);
    }

    public User user() {
        return users.saveAndFlush(TestData.aUser().build());
    }

    public User user(String username, String rawPassword) {
        return users.saveAndFlush(TestData.aUser()
                .named(username)
                .withPasswordHash(passwordEncoder.encode(rawPassword))
                .build());
    }

    public User disable(User user) {
        user.disable();
        return users.saveAndFlush(user);
    }

    public Cart cartWith(User user, Product product, int quantity) {
        Cart cart = new Cart(user.getId());
        cart.addItem(product, quantity);
        return carts.saveAndFlush(cart);
    }

    public OrderEntity order(User user, Product product, int quantity) {
        OrderEntity order = new OrderEntity(user);
        order.addLine(product, quantity);
        return orders.saveAndFlush(order);
    }
}
