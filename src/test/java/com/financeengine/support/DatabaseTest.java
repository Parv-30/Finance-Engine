package com.financeengine.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;

/** An application test against the test database, with its tables emptied before each method. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
// A made-up login password, so tests do not depend on the one in .env.
@SpringBootTest(properties = "APP_PASSWORD=test-only-app-password")
@ExtendWith(DatabaseCleanupExtension.class)
public @interface DatabaseTest {
}
