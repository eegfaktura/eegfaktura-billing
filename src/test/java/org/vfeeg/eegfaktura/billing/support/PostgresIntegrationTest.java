package org.vfeeg.eegfaktura.billing.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A Spring Boot test on the JVM-wide {@link PostgresContainerHolder}. The property source is declared here, once, so
 * every subclass without further context settings (mocks, properties, web environment) gets the same cached context
 * instead of starting its own.
 */
@SpringBootTest
public abstract class PostgresIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresContainerHolder.register(registry);
    }
}
