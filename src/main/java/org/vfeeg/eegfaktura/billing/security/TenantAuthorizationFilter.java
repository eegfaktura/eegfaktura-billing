package org.vfeeg.eegfaktura.billing.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Refuses a request whose {@code Tenant} header names a tenant that is not in the token.
 *
 * <p>Must run after {@link TenantFilter} ({@code @Order(1)}), which fills {@link TenantContext}. Do not add it to the
 * Spring Security chain: that one runs earlier (order -100), when {@code TenantContext} is still empty and the check
 * would never refuse anything. The chain still surrounds this filter, so it answers the exception with 403.
 *
 * <p>No or a blank header is not refused here: the resources compare the tenant with
 * {@link TenantContext#validateTenant}, and paths without a tenant (e.g. "/") must work without one. The realm role
 * "superuser" (operator/support) may request every tenant, as in backend and energystore.
 */
@Slf4j
@Component
@Order(2)
public class TenantAuthorizationFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                                    final FilterChain chain) throws ServletException, IOException {
        final Authority current = TenantContext.getCurrentTenant();
        final String requestedTenant = current == null ? null : current.getAuthority();

        if (requestedTenant != null && !requestedTenant.isBlank()
                && SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthentication authentication
                && !authentication.isSuperuser()
                && !authentication.hasTenant(requestedTenant)) {
            // neither the user name (no user tracking, decided 2026-10-29) nor the raw header
            log.warn("Token does not grant the requested tenant");
            throw new AccessDeniedException("User not granted permission for the requested tenant");
        }

        chain.doFilter(request, response);
    }
}
