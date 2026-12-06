package org.vfeeg.eegfaktura.billing.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.Claim;
import com.auth0.jwt.interfaces.DecodedJWT;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.vfeeg.eegfaktura.billing.util.AppProperties;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.security.cert.CertificateFactory;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class JwtTokenService {

    /** The verifier of the key file as it was on {@code modified}. */
    private record KeyVerifier(FileTime modified, JWTVerifier verifier) {
    }

    private final AppProperties appProperties;
    private volatile KeyVerifier keyVerifier;

    public JwtTokenService(final AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    public JwtAuthentication validateTokenAndGetAuthentication(final String token) {
        JwtAuthentication jwtAuthentication = null;
        try {
            DecodedJWT jwt = verifier().verify(token.replace("Bearer ", ""));

            ArrayList<Authority> authorities = new ArrayList<>();
            // tenant und access_groups koennen fehlen (z. B. Betreiber-Konten ohne eigene
            // Gemeinschaft); dann bleibt die Liste leer statt das ganze Token zu verwerfen.
            for (String tenant : strings(jwt.getClaim("tenant"))) {
                authorities.add(new Authority(tenant));
            }
            for (String accessGroup : strings(jwt.getClaim("access_groups"))) {
                authorities.add(new Authority("ROLE_" + accessGroup.replace("/", "")));
            }

            String username = jwt.getClaim("preferred_username").asString();
            if (username == null) {
                throw new IllegalArgumentException("no preferred_username");
            }

            // email: Empfaenger der Testmail "an mich" (Mail-Texte); fehlt der Claim, bleibt er leer.
            String email = text(jwt.getClaim("email"));

            // azp: the Keycloak client that requested the token, only for the log (client.id)
            String clientId = text(jwt.getClaim("azp"));

            jwtAuthentication = new JwtAuthentication(username, authorities, hasRealmRole(jwt, "superuser"), email,
                    clientId);
        } catch (Exception e) {
            // expired or invalid tokens are routine (the access line shows the refusal): one debug line, type only -
            // the message of a decode error can quote the token's decoded content
            log.atDebug().addKeyValue("error.type", e.getClass().getName()).log("Token rejected");
        }
        return jwtAuthentication;
    }

    static boolean hasRealmRole(final DecodedJWT jwt, final String role) {
        Map<String, Object> realmAccess = jwt.getClaim("realm_access").asMap();
        return realmAccess != null && realmAccess.get("roles") instanceof List<?> roles && roles.contains(role);
    }

    /** The strings of an array claim: none for a missing claim or one that is no array, an error for any other element. */
    private static List<String> strings(final Claim claim) {
        List<Object> elements = claim.asList(Object.class);
        if (elements == null) {
            return List.of();
        }
        List<String> strings = new ArrayList<>();
        for (Object element : elements) {
            if (!(element instanceof String string)) {
                throw new IllegalArgumentException("claim element is no string");
            }
            strings.add(string);
        }
        return strings;
    }

    private static String text(final Claim claim) {
        Object value = claim.as(Object.class);
        return value == null ? null : value.toString();
    }

    /**
     * The verifier of the key file; built again only when the file changed (a replaced key is picked up without a
     * restart), so a request does not parse the certificate. The modification time suffices: a replaced key is a
     * new file (k8s secret swap, rotation), which always carries a new time.
     */
    private JWTVerifier verifier() throws Exception {
        final Path path = Paths.get(appProperties.getJwtPublicKeyFile());
        final FileTime modified = Files.getLastModifiedTime(path);
        KeyVerifier current = keyVerifier;
        if (current == null || !current.modified().equals(modified)) {
            var certificate = CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(Files.readAllBytes(path)));
            current = new KeyVerifier(modified, JWT.require(
                    Algorithm.RSA256((RSAPublicKey) certificate.getPublicKey(), null))
                    .withClaimPresence("exp") // java-jwt checks exp only when present; a token without one is refused
                    .acceptLeeway(60).build());
            keyVerifier = current;
        }
        return current.verifier();
    }

}
