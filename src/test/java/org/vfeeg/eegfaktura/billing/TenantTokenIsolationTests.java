package org.vfeeg.eegfaktura.billing;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.vfeeg.eegfaktura.billing.controller.HomeController;
import org.vfeeg.eegfaktura.billing.model.BillingConfigDTO;
import org.vfeeg.eegfaktura.billing.rest.BillingConfigResource;
import org.vfeeg.eegfaktura.billing.security.JwtSecurityConfig;
import org.vfeeg.eegfaktura.billing.service.BillingConfigService;
import org.vfeeg.eegfaktura.billing.service.FileDataService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A user may only act for tenants listed in their token.
 *
 * Runs the real security configuration and servlet filters, because the check depends on their
 * order. Only the token validation (JwtDecoder) and the services are replaced.
 */
@WebMvcTest({BillingConfigResource.class, HomeController.class})
@Import(JwtSecurityConfig.class)
class TenantTokenIsolationTests {

    private static final String OWN = "TE100100";
    private static final String FOREIGN = "TE999999";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    JwtDecoder jwtDecoder;
    @MockitoBean
    BillingConfigService billingConfigService;
    @MockitoBean
    FileDataService fileDataService;

    @BeforeEach
    void setUp() {
        // Every token belongs to an EEG_ADMIN of OWN, and every tenant has a configuration.
        when(jwtDecoder.decode(anyString())).thenAnswer(inv -> Jwt.withTokenValue(inv.getArgument(0))
                .header("alg", "RS256")
                .claim("preferred_username", "tester")
                .claim("tenant", List.of(OWN))
                .claim("access_groups", List.of("/EEG_ADMIN"))
                .build());
        when(billingConfigService.getByTenantId(anyString())).thenAnswer(inv -> {
            BillingConfigDTO dto = new BillingConfigDTO();
            dto.setTenantId(inv.getArgument(0));
            return dto;
        });
    }

    @Test
    @DisplayName("Foreign tenant in path AND header is rejected, because the token does not list it")
    void foreignTenantInPathAndHeaderIsRejected() throws Exception {
        request(configOf(FOREIGN), FOREIGN).andExpect(status().isForbidden());

        verify(billingConfigService, never()).getByTenantId(any());
    }

    @Test
    @DisplayName("Foreign tenant only in the path is stopped by TenantContext.validateTenant")
    void foreignTenantOnlyInPathIsRejected() throws Exception {
        assertThat(request(configOf(FOREIGN), OWN).andReturn().getResponse().getStatus()).isNotEqualTo(200);

        verify(billingConfigService, never()).getByTenantId(any());
    }

    @Test
    @DisplayName("Own tenant is served")
    void ownTenantIsServed() throws Exception {
        request(configOf(OWN), OWN).andExpect(status().isOk()).andExpect(jsonPath("$.tenantId").value(OWN));
    }

    @Test
    @DisplayName("Own tenant is served regardless of upper and lower case")
    void ownTenantInDifferentCaseIsServed() throws Exception {
        request(configOf(OWN), OWN.toLowerCase()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Blank tenant header counts as no tenant: paths without a tenant still work")
    void blankTenantIsAcceptedWhereNoTenantIsNeeded() throws Exception {
        request("/", "").andExpect(status().isOk());
        request("/", "  ").andExpect(status().isOk());
    }

    @Test
    @DisplayName("Blank tenant header gives no access to tenant data")
    void blankTenantGivesNoAccessToTenantData() throws Exception {
        assertThat(request(configOf(OWN), " ").andReturn().getResponse().getStatus()).isNotEqualTo(200);

        verify(billingConfigService, never()).getByTenantId(any());
    }

    private static String configOf(String tenant) {
        return "/api/billingConfigs/tenant/" + tenant;
    }

    private ResultActions request(String path, String tenantHeader) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer token").header("Tenant", tenantHeader));
    }
}
