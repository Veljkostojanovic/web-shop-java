package com.webshop.cart;

import com.webshop.category.Category;
import com.webshop.category.CategoryRepository;
import com.webshop.common.persistence.ConstraintViolations;
import com.webshop.config.JpaAuditingConfig;
import com.webshop.product.Product;
import com.webshop.product.ProductRepository;
import com.webshop.support.TestcontainersConfig;
import com.webshop.user.User;
import com.webshop.user.UserRepository;
import jakarta.persistence.PersistenceUnitUtil;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.webshop.support.TestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfig.class, JpaAuditingConfig.class})
class CartRepositoryIT {

    private static final String INSERT_ITEM = "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (?, ?, ?)";

    @Autowired
    private CartRepository cartRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private TestEntityManager em;

    @Autowired
    private JdbcTemplate jdbc;

    private User ana;
    private Product shoe;
    private Product bag;

    @BeforeEach
    void setUp() {
        ana = userRepository.saveAndFlush(aUser().build());
        Category category = categoryRepository.saveAndFlush(aCategory());
        shoe = productRepository.saveAndFlush(aProduct().in(category).build());
        bag = productRepository.saveAndFlush(aProduct().in(category).build());
    }

    private Cart cartOf(User user, Product... products) {
        Cart cart = new Cart(user.getId());
        for (Product product : products) {
            cart.addItem(product, 1);
        }
        return cartRepository.saveAndFlush(cart);
    }

    @Test
    void insertIfAbsent_isIdempotent_soEachUserHasExactlyOneCart() {
        cartRepository.insertIfAbsent(ana.getId());
        cartRepository.insertIfAbsent(ana.getId());

        assertThat(cartRepository.count()).isEqualTo(1);
        assertThat(cartRepository.findByUserIdForUpdate(ana.getId())).isPresent();
    }

    @Test
    void findWithItems_loadsItemsAndTheirProducts_inOneGo() {
        cartOf(ana, shoe, bag);
        em.clear();

        Cart loaded = cartRepository.findWithItemsByUserId(ana.getId()).orElseThrow();

        PersistenceUnitUtil util = em.getEntityManager().getEntityManagerFactory().getPersistenceUnitUtil();
        assertThat(util.isLoaded(loaded, "items")).isTrue();
        assertThat(loaded.getItems()).hasSize(2)
                .allSatisfy(item -> assertThat(Hibernate.isInitialized(item.getProduct())).isTrue());
    }

    @Test
    void findProductIdsByUserId_returnsOnlyThatUsersProducts() {
        User bob = userRepository.saveAndFlush(aUser().build());
        cartOf(ana, shoe);
        cartOf(bob, bag);

        assertThat(cartRepository.findProductIdsByUserId(ana.getId())).containsExactly(shoe.getId());
    }

    @Test
    void secondCartForTheSameUser_isRejectedByTheDatabase() {
        cartOf(ana);

        assertThatThrownBy(() -> cartRepository.saveAndFlush(new Cart(ana.getId())))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class, error ->
                        assertThat(ConstraintViolations.isViolationOf(error, "uk_carts_user")).isTrue());
    }

    @Test
    void sameProductTwiceInOneCart_isRejectedByTheDatabase() {
        Cart cart = cartOf(ana, shoe);

        assertThatThrownBy(() -> jdbc.update(INSERT_ITEM, cart.getId(), shoe.getId(), 1))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void quantityAbove300_isRejectedByTheDatabase() {
        Cart cart = cartOf(ana);

        assertThatThrownBy(() -> jdbc.update(INSERT_ITEM, cart.getId(), shoe.getId(), 301))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingACart_deletesItsItems() {
        Cart cart = cartOf(ana, shoe, bag);

        jdbc.update("DELETE FROM carts WHERE id = ?", cart.getId());

        Integer remaining = jdbc.queryForObject(
                "SELECT count(*) FROM cart_items WHERE cart_id = ?", Integer.class, cart.getId());
        assertThat(remaining).isZero();
    }
}
