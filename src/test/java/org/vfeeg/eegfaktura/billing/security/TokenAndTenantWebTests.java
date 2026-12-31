package org.vfeeg.eegfaktura.billing.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.vfeeg.eegfaktura.billing.controller.HomeController;
import org.vfeeg.eegfaktura.billing.rest.Endpoint;
import org.vfeeg.eegfaktura.billing.rest.FileDataResource;
import org.vfeeg.eegfaktura.billing.rest.TestTokens;
import org.vfeeg.eegfaktura.billing.rest.WebSliceTest;
import org.vfeeg.eegfaktura.billing.model.FileDataDTO;
import org.vfeeg.eegfaktura.billing.service.FileDataService;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.vfeeg.eegfaktura.billing.rest.TestTokens.FOREIGN;
import static org.vfeeg.eegfaktura.billing.rest.TestTokens.OWN;

/**
 * The token check and {@code TenantAuthorizationFilter} through the real security chain: which tokens
 * authenticate, and for which tenants. {@code GET /} is public, every other path needs {@code ROLE_EEG_ADMIN}.
 */
@WebMvcTest(controllers = {FileDataResource.class, HomeController.class})
class TokenAndTenantWebTests extends WebSliceTest {

    @Autowired
    MockMvc mvc;
    @MockitoBean
    FileDataService fileDataService;

    private ResultActions getFile(String authorization) throws Exception {
        FileDataDTO file = new FileDataDTO();
        file.setTenantId(OWN);
        file.setName("a.pdf");
        file.setMimeType("application/pdf");
        file.setData(new byte[]{1});
        when(fileDataService.get(Endpoint.ID)).thenReturn(file);
        return mvc.perform(get("/api/fileData/" + Endpoint.ID)
                .header("Tenant", OWN).header(HttpHeaders.AUTHORIZATION, authorization));
    }

    @Test
    void validAdminTokenIsAccepted() throws Exception {
        getFile(TestTokens.admin()).andExpect(status().isOk());
    }

    @Test
    void keycloakGroupPathWithSlashIsTheSameRole() throws Exception {
        getFile(TestTokens.bearer(TestTokens.token(List.of(OWN), List.of("/EEG_ADMIN")))).andExpect(status().isOk());
    }

    @Test
    void otherAuthorizationSchemeIsIgnored() throws Exception {
        getFile("Basic dXNlcjpwYXNzd29yZA==").andExpect(status().isUnauthorized());
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() throws Exception {
        getFile(TestTokens.bearer(TestTokens.signedWithForeignKey())).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        getFile(TestTokens.bearer(TestTokens.expired())).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenOfAnotherIssuerIsRejected() throws Exception {
        getFile(TestTokens.bearer(TestTokens.ofAnotherIssuer())).andExpect(status().isUnauthorized());
    }

    // tracking billing 261205-mm4: exp is required, not only checked when present
    @Test
    void tokenWithoutExpiryIsRejected() throws Exception {
        getFile(TestTokens.bearer(TestTokens.withoutExpiry())).andExpect(status().isUnauthorized());
    }

    /**
     * A token without a {@code tenant} claim authenticates since upstream #54 (the claim is read
     * optionally), but it grants no tenant: the filter refuses the Tenant header like a
     * foreign tenant, before any resource runs.
     */
    @Test
    void tokenWithoutTenantClaimIsRefusedForAnyTenant() throws Exception {
        getFile(TestTokens.bearer(TestTokens.withoutTenantClaim())).andExpect(status().isForbidden());
        verify(fileDataService, never()).get(any());
    }

    @Test
    void garbageTokenIsRejected() throws Exception {
        getFile("Bearer not.a.jwt").andExpect(status().isUnauthorized());
    }

    @Test
    void tenantContextIsClearedAfterTheRequest() throws Exception {
        getFile(TestTokens.admin()).andExpect(status().isOk());
        assertThat(TenantContext.getCurrentTenant(), nullValue());
    }

    /**
     * The filter refuses a Tenant header that is not in the token before any resource runs (upstream
     * #50): path and record are not enough, the caller chooses them together with the header.
     */
    @Test
    void foreignTenantHeaderIsRefusedByTheFilter() throws Exception {
        mvc.perform(get("/api/fileData/" + Endpoint.ID)
                        .header("Tenant", FOREIGN).header(HttpHeaders.AUTHORIZATION, TestTokens.admin()))
                .andExpect(status().isForbidden());
        verify(fileDataService, never()).get(any());
    }

    @Test
    void ownTenantHeaderIsComparedCaseInsensitively() throws Exception {
        FileDataDTO file = new FileDataDTO();
        file.setTenantId(OWN);
        file.setName("a.pdf");
        file.setMimeType("application/pdf");
        file.setData(new byte[]{1});
        when(fileDataService.get(Endpoint.ID)).thenReturn(file);
        mvc.perform(get("/api/fileData/" + Endpoint.ID)
                        .header("Tenant", OWN.toLowerCase()).header(HttpHeaders.AUTHORIZATION, TestTokens.admin()))
                .andExpect(status().isOk());
    }

    /** Without a Tenant header the filter lets the request through; paths without a tenant still work. */
    @Test
    void requestWithoutTenantHeaderPassesTheFilter() throws Exception {
        mvc.perform(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.admin())).andExpect(status().isOk());
    }

    /** A blank header counts as none: paths without a tenant work, tenant data stays closed. */
    @Test
    void blankTenantHeaderCountsAsNone() throws Exception {
        mvc.perform(get("/").header("Tenant", " ").header(HttpHeaders.AUTHORIZATION, TestTokens.admin()))
                .andExpect(status().isOk());
        FileDataDTO file = new FileDataDTO();
        file.setTenantId(OWN);
        when(fileDataService.get(Endpoint.ID)).thenReturn(file);
        mvc.perform(get("/api/fileData/" + Endpoint.ID)
                        .header("Tenant", " ").header(HttpHeaders.AUTHORIZATION, TestTokens.admin()))
                .andExpect(status().isForbidden());
    }

    @Test
    void homePageIsPublic() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string("Hello World!"));
    }
}
