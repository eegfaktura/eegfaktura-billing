package org.vfeeg.eegfaktura.billing.rest;

import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.vfeeg.eegfaktura.billing.security.JwtSecurityConfig;

/**
 * Base of the {@code @WebMvcTest} slices (M2): annotations only. Each subclass names its controller
 * with {@code @WebMvcTest(controllers = …)} and mocks the services with {@code @MockitoBean}.
 *
 * <p>Imported for real: the security chain of production ({@code JwtSecurityConfig}), which verifies the tokens of
 * {@link TestTokens} through its local issuer. {@code TenantFilter}, {@code TenantAuthorizationFilter} and
 * {@code RestExceptionHandler} are picked up by the slice and run in their real order (security chain, then
 * {@code TenantFilter}, then {@code TenantAuthorizationFilter}).
 */
@Import(JwtSecurityConfig.class)
public abstract class WebSliceTest {

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        TestTokens.registerIssuer(registry);
    }
}
