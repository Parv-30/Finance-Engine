package com.financeengine.support;

import com.financeengine.FinanceEngineApplication;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;

/**
 * What runs in the process of a {@link ChildApplication}: the application, without the components
 * that tests declare. It ends itself if the test's process goes away.
 */
public final class ChildMain {

    private static final CountDownLatch RELEASE = new CountDownLatch(1);

    private ChildMain() {
    }

    public static void main(String[] args) throws SQLException {
        run(args);
    }

    /** @param additions what a test adds to the application, such as a workflow */
    public static ConfigurableApplicationContext run(String[] args, ApplicationContextInitializer<?>... additions)
            throws SQLException {
        endWithTheParent();
        SpringApplication application = new SpringApplication(FinanceEngineApplication.class);
        application.addInitializers(context -> context.getBeanFactory()
                .registerSingleton("excludeTestComponents", new TestClassesFilter()));
        application.addInitializers(additions);
        ConfigurableApplicationContext context = application.run(args);
        reportDatabase(context.getBean(DataSource.class));
        return context;
    }

    /** Blocks until the test calls {@link ChildApplication#release()}. */
    public static void awaitRelease() throws InterruptedException {
        RELEASE.await();
    }

    // The input closes when the parent dies, however it dies.
    private static void endWithTheParent() {
        Thread.ofPlatform().daemon().name("parent-watch").start(() -> {
            try {
                while (System.in.read() != -1) {
                    RELEASE.countDown();
                }
            } catch (IOException e) {
                // A broken pipe means the same as a closed one.
            }
            Runtime.getRuntime().halt(1);
        });
    }

    private static void reportDatabase(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select current_database()")) {
            result.next();
            System.out.println(ChildApplication.CONNECTED_TO + result.getString(1));
        }
    }

    private static final class TestClassesFilter extends TypeExcludeFilter {

        private final Path testClasses = testClasses();

        @Override
        public boolean match(MetadataReader reader, MetadataReaderFactory factory) throws IOException {
            return reader.getResource().isFile()
                    && reader.getResource().getFile().toPath().startsWith(testClasses);
        }

        private static Path testClasses() {
            try {
                return Path.of(ChildMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            } catch (URISyntaxException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof TestClassesFilter;
        }

        @Override
        public int hashCode() {
            return TestClassesFilter.class.hashCode();
        }
    }
}
