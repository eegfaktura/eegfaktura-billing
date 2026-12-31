package org.vfeeg.eegfaktura.billing.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** What {@code TokenAuthenticationConverter} reads from a verified token; {@code TokenAndTenantWebTests} covers which are valid. */
class TokenAuthenticationConverterTests {

    private static Jwt.Builder claims() {
        return Jwt.withTokenValue("x").header("alg", "RS256").claim("preferred_username", "anna");
    }

    private static JwtAuthentication convert(Jwt.Builder builder) {
        return new TokenAuthenticationConverter().convert(builder.build());
    }

    private static List<String> names(JwtAuthentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    void readsUserTenantsRolesEmailAndClient() {
        JwtAuthentication authentication = convert(claims().claim("tenant", List.of("RC1", "RC2"))
                .claim("access_groups", List.of("/EEG_ADMIN")).claim("email", "anna@example.at").claim("azp", "web"));

        assertThat(authentication.isAuthenticated(), is(true));
        assertThat(authentication.getName(), is("anna"));
        assertThat(names(authentication), contains("RC1", "RC2", "ROLE_EEG_ADMIN"));
        assertThat(authentication.getEmail(), is("anna@example.at"));
        assertThat(authentication.getClientId(), is("web"));
        assertThat(authentication.isSuperuser(), is(false));
    }

    @Test
    void missingTenantAndGroupsGiveNoAuthoritiesAndNoEmail() {
        JwtAuthentication authentication = convert(claims());

        assertThat(authentication.getAuthorities().isEmpty(), is(true));
        assertThat(authentication.getEmail(), is(nullValue()));
        assertThat(authentication.getClientId(), is(nullValue()));
    }

    /**
     * Documents the current, deliberately tolerant behaviour: a Keycloak API client sends {@code tenant} as a
     * single string, so such a token is not rejected; it just grants nothing. The open error is the missing
     * client binding (eegfaktura-dev tracking billing 261008-ca1), not this tolerance.
     */
    @Test
    void aTenantClaimThatIsNoArrayGrantsNothingButDoesNotReject_261008ca1() {
        assertThat(convert(claims().claim("tenant", "RC1")).getAuthorities().isEmpty(), is(true));
    }

    @Test
    void anElementThatIsNoStringRejectsTheToken() {
        assertThrows(InvalidBearerTokenException.class, () -> convert(claims().claim("tenant", List.of(1))));
        assertThrows(InvalidBearerTokenException.class, () -> convert(claims().claim("access_groups", List.of(1))));
    }

    @Test
    void aTokenWithoutUsernameIsRejected() {
        Jwt.Builder without = Jwt.withTokenValue("x").header("alg", "RS256").claim("sub", "1");
        assertThrows(InvalidBearerTokenException.class, () -> convert(without));
        assertThrows(InvalidBearerTokenException.class, () -> convert(claims().claim("preferred_username", 5)));
    }

    @Test
    void theRealmRoleSuperuserMakesASuperuser() {
        assertThat(superuser(Map.of("roles", List.of("offline_access", "superuser"))), is(true));
        assertThat(superuser(Map.of("roles", List.of("offline_access"))), is(false));
        assertThat(superuser(Map.of()), is(false));
        assertThat(convert(claims()).isSuperuser(), is(false));
    }

    private static boolean superuser(Map<String, Object> realmAccess) {
        return convert(claims().claim("realm_access", realmAccess)).isSuperuser();
    }
}
