package org.vfeeg.eegfaktura.billing.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.vfeeg.eegfaktura.billing.logging.LogContextFilter;

import java.util.Objects;

// the only security chain, in every profile: the former DevSecurityConfig (profile "dev") left every endpoint open
@Configuration
public class JwtSecurityConfig {

    // the tenant of the request is checked against the token by TenantAuthorizationFilter, after this chain
    @Bean
    public SecurityFilterChain configure(final HttpSecurity httpSecurity) throws Exception {
        return httpSecurity
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests((authorize) -> authorize
                        .requestMatchers("/", "/swagger-ui").permitAll()
                        .anyRequest().hasRole(UserRoles.EEG_ADMIN))
                .sessionManagement((session) -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer((oauth2) -> oauth2
                        .jwt((jwt) -> jwt.jwtAuthenticationConverter(new TokenAuthenticationConverter())))
                // tenant.id and client.id for the log, only after the token check
                .addFilterAfter(new LogContextFilter(), BearerTokenAuthenticationFilter.class)
                .build();
    }

    /** Spring Boot adds this to its own checks (signature, issuer, expiry), which accept a token without exp. */
    @Bean
    public OAuth2TokenValidator<Jwt> expiryRequired() {
        return new JwtClaimValidator<>(JwtClaimNames.EXP, Objects::nonNull);
    }

}
