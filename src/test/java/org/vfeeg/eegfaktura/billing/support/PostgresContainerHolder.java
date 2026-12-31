package org.vfeeg.eegfaktura.billing.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One PostgreSQL container for the whole test JVM.
 *
 * <p>Started once in the static initializer and never stopped by a test class (Testcontainers' Ryuk
 * removes it when the JVM ends). {@code @Container} on a static field of a shared base class would
 * restart the container per subclass while the cached Spring context still points at the old port.
 * Usage in a test class: {@code @DynamicPropertySource static void db(DynamicPropertyRegistry r)
 * { PostgresContainerHolder.register(r); }}.
 */
public final class PostgresContainerHolder {

    /**
     * Version and digest fixed, as in the CI of eegfaktura-keycloak (15.19-alpine, published before 2026-10-09);
     * the major version is that of the production database.
     */
    public static final String IMAGE =
            "postgres:15.19-alpine@sha256:f7d23353e1b15400d22ebe31189f4d314b87a4c129cc400c8c2d8d4ca127bf81";

    public static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
                    .withUsername("sa")
                    .withPassword("sa");

    static {
        POSTGRES.start();
    }

    private PostgresContainerHolder() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
