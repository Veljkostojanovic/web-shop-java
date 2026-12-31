package com.webshop.order;

import com.webshop.category.Category;
import com.webshop.category.CategoryRepository;
import com.webshop.config.JpaAuditingConfig;
import com.webshop.product.Product;
import com.webshop.product.ProductRepository;
import com.webshop.support.TestcontainersConfig;
import com.webshop.user.User;
import com.webshop.user.UserRepository;
import jakarta.persistence.PersistenceUnitUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static com.webshop.support.TestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfig.class, JpaAuditingConfig.class})
class OrderRepositoryIT {

    private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant FEB = Instant.parse("2026-02-01T00:00:00Z");
    private static final Instant MAR = Instant.parse("2026-03-01T00:00:00Z");

    @Autowired
    private OrderRepository orderRepository;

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
    private User bob;
    private Category category;

    @BeforeEach
    void setUp() {
        ana = userRepository.saveAndFlush(aUser().build());
        bob = userRepository.saveAndFlush(aUser().build());
        category = categoryRepository.saveAndFlush(aCategory());
    }

    private Product product(String price) {
        return productRepository.saveAndFlush(aProduct().in(category).withPrice(price).build());
    }

    private OrderEntity order(User user, String price, int quantity) {
        OrderEntity order = new OrderEntity(user);
        order.addLine(product(price), quantity);
        return orderRepository.saveAndFlush(order);
    }

    private OrderEntity orderPlacedAt(User user, Instant placedAt) {
        OrderEntity order = order(user, "10.00", 1);
        jdbc.update("UPDATE orders SET created_at = ? WHERE id = ?", Timestamp.from(placedAt), order.getId());
        return order;
    }

    private List<Long> idsMatching(Specification<OrderEntity> spec) {
        em.clear();
        return orderRepository.findAll(spec, PageRequest.of(0, 50, Sort.by("id"))).stream()
                .map(OrderEntity::getId)
                .toList();
    }

    @Nested
    class Specifications {

        @Test
        void customerSearch_onlyEverReturnsTheirOwnOrders() {
            OrderEntity anas = order(ana, "10.00", 1);
            order(bob, "10.00", 1);

            assertThat(idsMatching(OrderSpecification.forCustomer(ana.getId(), null)))
                    .containsExactly(anas.getId());
        }

        @Test
        void adminSearch_withoutFilter_returnsEveryone_andCanNarrowToOneUser() {
            OrderEntity anas = order(ana, "10.00", 1);
            OrderEntity bobs = order(bob, "10.00", 1);
            AdminOrderFilter onlyBob = new AdminOrderFilter(bob.getId(), null, null, null, null, null);

            assertThat(idsMatching(OrderSpecification.forAdmin(null))).containsExactly(anas.getId(), bobs.getId());
            assertThat(idsMatching(OrderSpecification.forAdmin(onlyBob))).containsExactly(bobs.getId());
        }

        @Test
        void statusFilter_matchesOnlyThatStatus() {
            order(ana, "10.00", 1);
            OrderEntity paid = order(ana, "10.00", 1);
            paid.markPaid();
            orderRepository.saveAndFlush(paid);
            OrderFilter onlyPaid = new OrderFilter(OrderStatus.PAID, null, null, null, null);

            assertThat(idsMatching(OrderSpecification.forCustomer(ana.getId(), onlyPaid)))
                    .containsExactly(paid.getId());
        }

        @Test
        void dateRange_includesTheStart_andExcludesTheEnd() {
            OrderEntity january = orderPlacedAt(ana, JAN);
            OrderEntity february = orderPlacedAt(ana, FEB);
            orderPlacedAt(ana, MAR);
            OrderFilter janToMar = new OrderFilter(null, JAN, MAR, null, null);

            assertThat(idsMatching(OrderSpecification.forCustomer(ana.getId(), janToMar)))
                    .containsExactly(january.getId(), february.getId());
        }

        @Test
        void totalBounds_areInclusive() {
            OrderEntity ten = order(ana, "10.00", 1);
            OrderEntity twenty = order(ana, "20.00", 1);
            order(ana, "30.00", 1);
            OrderFilter tenToTwenty = new OrderFilter(null, null, null,
                    new BigDecimal("10.00"), new BigDecimal("20.00"));

            assertThat(idsMatching(OrderSpecification.forCustomer(ana.getId(), tenToTwenty)))
                    .containsExactly(ten.getId(), twenty.getId());
        }
    }

    @Nested
    class Lookups {

        @Test
        void findWithItemsByIdAndUserId_findsNothingForAnotherUser() {
            OrderEntity anas = order(ana, "10.00", 2);

            assertThat(orderRepository.findWithItemsByIdAndUserId(anas.getId(), ana.getId())).isPresent();
            assertThat(orderRepository.findWithItemsByIdAndUserId(anas.getId(), bob.getId())).isEmpty();
        }

        @Test
        void findWithItemsById_loadsTheLines() {
            OrderEntity order = order(ana, "10.00", 2);
            em.clear();

            OrderEntity loaded = orderRepository.findWithItemsById(order.getId()).orElseThrow();

            PersistenceUnitUtil util = em.getEntityManager().getEntityManagerFactory().getPersistenceUnitUtil();
            assertThat(util.isLoaded(loaded, "orderItems")).isTrue();
            assertThat(loaded.getOrderItems()).hasSize(1);
            assertThat(loaded.getTotalAmount()).isEqualByComparingTo("20.00");
        }

        @Test
        void findProductIdsByOrderId_returnsEveryLinesProduct() {
            Product shoe = product("10.00");
            Product bag = product("20.00");
            OrderEntity order = new OrderEntity(ana);
            order.addLine(shoe, 1);
            order.addLine(bag, 1);
            orderRepository.saveAndFlush(order);

            assertThat(orderRepository.findProductIdsByOrderId(order.getId()))
                    .containsExactlyInAnyOrder(shoe.getId(), bag.getId());
        }
    }

    @Nested
    class DatabaseGuarantees {

        @Test
        void unknownStatus_isRejected() {
            OrderEntity order = order(ana, "10.00", 1);

            assertThatThrownBy(() -> jdbc.update("UPDATE orders SET status = 'LOST' WHERE id = ?", order.getId()))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void negativeTotal_isRejected() {
            OrderEntity order = order(ana, "10.00", 1);

            assertThatThrownBy(() -> jdbc.update("UPDATE orders SET total_amount = -1 WHERE id = ?", order.getId()))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void auditing_andOptimisticLockingVersion_areSet() {
            OrderEntity order = order(ana, "10.00", 1);

            assertThat(order.getCreatedAt()).isNotNull();
            assertThat(order.getVersion()).isZero();
        }
    }

    @Nested
    class StripeSessionLookup {

        private OrderEntity withSession(OrderEntity order, String sessionId) {
            order.attachStripeSession(sessionId);
            return orderRepository.saveAndFlush(order);
        }

        @Test
        void findByStripeSessionIdForUpdate_findsExactlyThatOrder() {
            OrderEntity anas = withSession(order(ana, "10.00", 1), "cs_test_ana");
            withSession(order(bob, "10.00", 1), "cs_test_bob");
            em.clear();

            assertThat(orderRepository.findByStripeSessionIdForUpdate("cs_test_ana"))
                    .map(OrderEntity::getId)
                    .contains(anas.getId());
            assertThat(orderRepository.findByStripeSessionIdForUpdate("cs_test_unknown")).isEmpty();
        }

        @Test
        void oneStripeSession_canNeverBelongToTwoOrders() {
            withSession(order(ana, "10.00", 1), "cs_test_duplicate");
            OrderEntity second = order(bob, "10.00", 1);
            second.attachStripeSession("cs_test_duplicate");

            assertThatThrownBy(() -> orderRepository.saveAndFlush(second))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void manyOrdersWithoutASessionYet_areAllowed_becauseNullsAreDistinct() {
            order(ana, "10.00", 1);
            order(bob, "10.00", 1);

            Long withoutSession = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM orders WHERE stripe_session_id IS NULL", Long.class);
            assertThat(withoutSession).isEqualTo(2L);
        }
    }
}