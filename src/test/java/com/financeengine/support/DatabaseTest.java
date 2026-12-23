package com.financeengine.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.annotation.AliasFor;

/**
 * An application test against the test database, with its tables emptied before each method.
 *
 * <p>Seed rows in a {@code @BeforeEach} method, not with {@code @Sql} or {@code @BeforeAll}: both
 * run before the tables are emptied, so their rows are gone when the test starts.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
// A made-up login password, so tests do not depend on the one in .env.
@SpringBootTest(properties = "APP_PASSWORD=" + DatabaseTest.APP_PASSWORD)
@ExtendWith(DatabaseCleanupExtension.class)
public @interface DatabaseTest {

    String APP_PASSWORD = "test-only-app-password";

    /** A real server, when asked for, always takes a random port. */
    @AliasFor(annotation = SpringBootTest.class)
    WebEnvironment webEnvironment() default WebEnvironment.MOCK;
}
