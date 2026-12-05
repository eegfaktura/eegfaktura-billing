package org.vfeeg.eegfaktura.billing.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vfeeg.eegfaktura.billing.rest.TestTokens;
import org.vfeeg.eegfaktura.billing.util.AppProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/** Which tokens {@code JwtTokenService} accepts, and what it reads from them. */
class JwtTokenServiceTests {

    private final AppProperties properties = new AppProperties();
    private final JwtTokenService service = new JwtTokenService(properties);

    JwtTokenServiceTests() {
        properties.setJwtPublicKeyFile(TestTokens.CERT_FILE.toString());
    }

    private static JWTCreator.Builder claims() {
        return JWT.create().withClaim("preferred_username", "anna").withExpiresAt(Instant.now().plusSeconds(600));
    }

    private JwtAuthentication check(JWTCreator.Builder builder) {
        return service.validateTokenAndGetAuthentication(TestTokens.bearer(TestTokens.signed(builder)));
    }

    private static List<String> names(JwtAuthentication authentication) {
        return authentication.getAuthorities().stream().map(org.springframework.security.core.GrantedAuthority::getAuthority).toList();
    }

    @Test
    void readsUserTenantsRolesEmailAndClientOfAValidToken() {
        JwtAuthentication authentication = check(claims().withArrayClaim("tenant", new String[]{"RC1", "RC2"})
                .withArrayClaim("access_groups", new String[]{"/EEG_ADMIN"})
                .withClaim("email", "anna@example.at").withClaim("azp", "web"));

        assertThat(authentication, notNullValue());
        assertThat(authentication.getName(), is("anna"));
        assertThat(names(authentication), contains("RC1", "RC2", "ROLE_EEG_ADMIN"));
        assertThat(authentication.getEmail(), is("anna@example.at"));
        assertThat(authentication.getClientId(), is("web"));
        assertThat(authentication.isSuperuser(), is(false));
    }

    @Test
    void theTokenWithoutTheBearerPrefixIsAccepted() {
        assertThat(service.validateTokenAndGetAuthentication(TestTokens.signed(claims())), notNullValue());
    }

    @Test
    void missingTenantAndGroupsGiveNoAuthoritiesAndNoEmail() {
        JwtAuthentication authentication = check(claims());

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
        JwtAuthentication authentication = check(claims().withClaim("tenant", "RC1"));

        assertThat(authentication.getAuthorities().isEmpty(), is(true));
    }

    @Test
    void anElementThatIsNoStringRejectsTheToken() {
        assertThat(check(claims().withArrayClaim("tenant", new Integer[]{1})), is(nullValue()));
        assertThat(check(claims().withArrayClaim("access_groups", new Integer[]{1})), is(nullValue()));
    }

    @Test
    void aTokenWithoutUsernameIsRejected() {
        assertThat(check(JWT.create().withExpiresAt(Instant.now().plusSeconds(600))), is(nullValue()));
        assertThat(check(JWT.create().withClaim("preferred_username", 5).withExpiresAt(Instant.now().plusSeconds(600))),
                is(nullValue()));
    }

    // tracking billing 261205-mm4: exp is required, not only checked when present
    @Test
    void aTokenWithoutExpIsRejected() {
        assertThat(check(JWT.create().withClaim("preferred_username", "anna")), is(nullValue()));
    }

    @Test
    void theRealmRoleSuperuserMakesASuperuser() {
        assertThat(check(claims().withClaim("realm_access", Map.of("roles", List.of("offline_access", "superuser"))))
                .isSuperuser(), is(true));
        assertThat(check(claims().withClaim("realm_access", Map.of("roles", List.of("offline_access")))).isSuperuser(),
                is(false));
        assertThat(check(claims().withClaim("realm_access", Map.of())).isSuperuser(), is(false));
        assertThat(check(claims()).isSuperuser(), is(false));
    }

    @Test
    void foreignKeyExpiredAndGarbageTokensAreRejected() throws Exception {
        assertThat(service.validateTokenAndGetAuthentication(TestTokens.bearer(TestTokens.signedWithForeignKey())),
                is(nullValue()));
        assertThat(service.validateTokenAndGetAuthentication(TestTokens.bearer(TestTokens.expired())), is(nullValue()));
        assertThat(service.validateTokenAndGetAuthentication("Bearer not.a.jwt"), is(nullValue()));
        assertThat(service.validateTokenAndGetAuthentication(
                JWT.create().withClaim("preferred_username", "x").sign(Algorithm.HMAC256("secret"))), is(nullValue()));
    }

    @Test
    void theKeyFileIsReadAgainWhenItChanges(@TempDir Path dir) throws Exception {
        Path key = dir.resolve("cert.der");
        properties.setJwtPublicKeyFile(key.toString());
        String token = TestTokens.signed(claims());

        assertThat("no key file, no token", service.validateTokenAndGetAuthentication(token), is(nullValue()));

        Files.copy(TestTokens.CERT_FILE, key);
        assertThat("the file appeared", service.validateTokenAndGetAuthentication(token), notNullValue());

        Files.writeString(key, "no certificate");
        Files.setLastModifiedTime(key, FileTime.fromMillis(System.currentTimeMillis() + 5000));
        assertThat("the file was replaced", service.validateTokenAndGetAuthentication(token), is(nullValue()));
    }
}
