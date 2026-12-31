package org.vfeeg.eegfaktura.billing.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Rejects requests for a tenant that is not listed in the token.
 *
 * Must run after TenantFilter (@Order(1)), which fills TenantContext. Do not add it to the Spring
 * Security chain: that chain runs earlier (order -100), when TenantContext is still empty.
 */
@Slf4j
@Component
@Profile("!dev")
@Order(2)
public class TenantAuthorizationFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Authority currentTenant = TenantContext.getCurrentTenant();

        if (authentication != null && authentication.isAuthenticated() && currentTenant != null
                && currentTenant.getAuthority() != null && !currentTenant.getAuthority().isBlank()) {
            if (!authentication.getAuthorities().contains(currentTenant)) {
                log.error("User {} not granted permission for tenant {}", authentication.getName(), currentTenant.getAuthority());
                throw new AccessDeniedException("User not granted permission for " + currentTenant.getAuthority());
            }
        }

        filterChain.doFilter(request, response);
    }
}
