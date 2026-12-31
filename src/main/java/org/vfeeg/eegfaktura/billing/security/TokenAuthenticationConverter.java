package org.vfeeg.eegfaktura.billing.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads user, tenants and roles from a token that Spring Security has already verified (signature, issuer, expiry).
 * A token whose claims are unusable is refused like an invalid one (401).
 */
class TokenAuthenticationConverter implements Converter<Jwt, JwtAuthentication> {

    @Override
    public JwtAuthentication convert(final Jwt jwt) {
        List<Authority> authorities = new ArrayList<>();
        // tenant und access_groups koennen fehlen (z. B. Betreiber-Konten ohne eigene
        // Gemeinschaft); dann bleibt die Liste leer statt das ganze Token zu verwerfen.
        for (String tenant : strings(jwt, "tenant")) {
            authorities.add(new Authority(tenant));
        }
        for (String accessGroup : strings(jwt, "access_groups")) {
            authorities.add(new Authority("ROLE_" + accessGroup.replace("/", "")));
        }
        if (!(jwt.getClaims().get("preferred_username") instanceof String username)) {
            throw new InvalidBearerTokenException("no preferred_username");
        }
        // email: Empfaenger der Testmail "an mich" (Mail-Texte); fehlt der Claim, bleibt er leer.
        // azp: the Keycloak client that requested the token, only for the log (client.id)
        return new JwtAuthentication(username, authorities, hasRealmRole(jwt, "superuser"), text(jwt, "email"),
                text(jwt, "azp"));
    }

    private static boolean hasRealmRole(final Jwt jwt, final String role) {
        return jwt.getClaims().get("realm_access") instanceof Map<?, ?> realmAccess
                && realmAccess.get("roles") instanceof List<?> roles && roles.contains(role);
    }

    /**
     * The strings of an array claim: none for a missing claim or one that is no array, an error for any other element.
     * Not {@code Jwt.getClaimAsStringList}: that turns a single string into a list, so it would grant the tenant of a
     * Keycloak API client, and it converts numbers.
     */
    private static List<String> strings(final Jwt jwt, final String claim) {
        if (!(jwt.getClaims().get(claim) instanceof List<?> elements)) {
            return List.of();
        }
        List<String> strings = new ArrayList<>();
        for (Object element : elements) {
            if (!(element instanceof String string)) {
                throw new InvalidBearerTokenException("claim element is no string");
            }
            strings.add(string);
        }
        return strings;
    }

    private static String text(final Jwt jwt, final String claim) {
        Object value = jwt.getClaims().get(claim);
        return value == null ? null : value.toString();
    }
}
