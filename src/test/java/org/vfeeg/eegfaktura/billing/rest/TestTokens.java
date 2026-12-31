package org.vfeeg.eegfaktura.billing.rest;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import com.sun.net.httpserver.HttpServer;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * The identity provider of the tests: signs bearer tokens with a key pair generated at class load (never committed: the
 * secret scan refuses any private key) and serves the OIDC discovery document and the public key on a free local port.
 * {@link #registerIssuer} points the service to it, so tokens are verified as in production, through
 * {@code spring.security.oauth2.resourceserver.jwt.issuer-uri}.
 */
public final class TestTokens {

    /** The {@code iss} claim and the address of the discovery document. */
    public static final String ISSUER;

    public static final String OWN = "RC100001";
    public static final String FOREIGN = "RC999999";
    public static final String ADMIN_GROUP = "EEG_ADMIN";

    private static final Algorithm ALGORITHM;

    static {
        try {
            KeyPair keys = generateKeys();
            ALGORITHM = algorithm(keys);
            ISSUER = startIssuer((RSAPublicKey) keys.getPublic());
        } catch (Exception e) {
            throw new IllegalStateException("cannot start the test-only token issuer", e);
        }
    }

    private TestTokens() {
    }

    public static void registerIssuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
    }

    /** "Bearer …" of an EEG_ADMIN of the own community. */
    public static String admin() {
        return bearer(token(List.of(OWN), List.of(ADMIN_GROUP)));
    }

    /** "Bearer …" of a user of the own community without the role EEG_ADMIN. */
    public static String userWithoutAdminRole() {
        return bearer(token(List.of(OWN), List.of("EEG_USER")));
    }

    /** "Bearer …" of an EEG_ADMIN of the own community, issued to the Keycloak client {@code azp}, with an e-mail. */
    public static String adminOfClient(String azp, String email) {
        return bearer(claims(List.of(OWN), List.of(ADMIN_GROUP))
                .withClaim("azp", azp).withClaim("email", email).sign(ALGORITHM));
    }

    /** "Bearer …" of an EEG_ADMIN of the own community with the realm role "superuser" (operator/support). */
    public static String superuserAdmin() {
        return bearer(claims(List.of(OWN), List.of(ADMIN_GROUP))
                .withClaim("realm_access", java.util.Map.of("roles", List.of("superuser"))).sign(ALGORITHM));
    }

    public static String bearer(String token) {
        return "Bearer " + token;
    }

    public static String token(List<String> tenants, List<String> accessGroups) {
        return claims(tenants, accessGroups).sign(ALGORITHM);
    }

    /** Valid claims, expired two minutes ago (the service accepts 60 s leeway). */
    public static String expired() {
        return claims(List.of(OWN), List.of(ADMIN_GROUP))
                .withIssuedAt(Instant.now().minusSeconds(600))
                .withExpiresAt(Instant.now().minusSeconds(120))
                .sign(ALGORITHM);
    }

    /** Valid claims, signed with a key the service does not know. */
    public static String signedWithForeignKey() throws Exception {
        return claims(List.of(OWN), List.of(ADMIN_GROUP)).sign(algorithm(generateKeys()));
    }

    /** Valid claims and signature, but issued by another realm. */
    public static String ofAnotherIssuer() {
        return claims(List.of(OWN), List.of(ADMIN_GROUP)).withIssuer(ISSUER + "-other").sign(ALGORITHM);
    }

    /** Correctly signed, but without {@code exp}: such a token would never expire. */
    public static String withoutExpiry() {
        return JWT.create().withIssuer(ISSUER)
                .withArrayClaim("tenant", new String[]{OWN})
                .withArrayClaim("access_groups", new String[]{ADMIN_GROUP})
                .withClaim("preferred_username", "test-admin")
                .withIssuedAt(Instant.now())
                .sign(ALGORITHM);
    }

    /** Correctly signed, but without the {@code tenant} claim. */
    public static String withoutTenantClaim() {
        return JWT.create().withIssuer(ISSUER)
                .withArrayClaim("access_groups", new String[]{ADMIN_GROUP})
                .withClaim("preferred_username", "test-admin")
                .withExpiresAt(Instant.now().plusSeconds(600))
                .sign(ALGORITHM);
    }

    private static JWTCreator.Builder claims(List<String> tenants, List<String> accessGroups) {
        return JWT.create().withIssuer(ISSUER)
                .withArrayClaim("tenant", tenants.toArray(String[]::new))
                .withArrayClaim("access_groups", accessGroups.toArray(String[]::new))
                .withClaim("preferred_username", "test-admin")
                .withIssuedAt(Instant.now())
                .withExpiresAt(Instant.now().plusSeconds(600));
    }

    private static KeyPair generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static Algorithm algorithm(KeyPair keys) {
        return Algorithm.RSA256((RSAPublicKey) keys.getPublic(), (RSAPrivateKey) keys.getPrivate());
    }

    /** Daemon threads of the JDK server: it ends with the test JVM. */
    private static String startIssuer(RSAPublicKey key) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        String issuer = "http://localhost:" + server.getAddress().getPort() + "/realms/test";
        serve(server, "/realms/test/.well-known/openid-configuration", """
                {"issuer":"%s","jwks_uri":"%s/certs","subject_types_supported":["public"]}""".formatted(issuer, issuer));
        serve(server, "/realms/test/certs", """
                {"keys":[{"kty":"RSA","use":"sig","alg":"RS256","n":"%s","e":"%s"}]}"""
                .formatted(base64(key.getModulus()), base64(key.getPublicExponent())));
        server.start();
        return issuer;
    }

    private static void serve(HttpServer server, String path, String json) {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        server.createContext(path, exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
    }

    /** Unsigned big-endian, as a JWK wants it. */
    private static String base64(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes);
    }
}
