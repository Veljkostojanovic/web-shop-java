package com.webshop.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.util.concurrent.Callable;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
public abstract class IntegrationTest {

    private static final String CLEAN_TABLES =
            "TRUNCATE order_items, orders, cart_items, carts, products, categories RESTART IDENTITY CASCADE";

    private static final String CLEAN_TEST_USERS = "DELETE FROM users WHERE role <> 'ADMIN'";

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected StringRedisTemplate redis;

    protected static <T> T asAdmin(Callable<T> action) throws Exception {
        return runAs("ROLE_ADMIN", action);
    }

    protected static <T> T asUser(Callable<T> action) throws Exception {
        return runAs("ROLE_USER", action);
    }

    private static <T> T runAs(String authority, Callable<T> action) throws Exception {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new TestingAuthenticationToken("test-user", null, authority));
        SecurityContextHolder.setContext(context);
        try {
            return action.call();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute(CLEAN_TABLES);
        jdbc.execute(CLEAN_TEST_USERS);
        redis.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
    }
}
