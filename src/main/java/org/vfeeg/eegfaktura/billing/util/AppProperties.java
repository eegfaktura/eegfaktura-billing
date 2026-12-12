package org.vfeeg.eegfaktura.billing.util;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;


@Configuration
@ConfigurationProperties(prefix = "app")
@Getter
@Setter
public class AppProperties {
    private String noReplyTo = "no-reply@eegfaktura.at";
    private String jwtPublicKeyFile = "";
    /** Ask the DNS before a mail run whether the member's domain takes mail (env BILLING_MAIL_DOMAIN_CHECK). */
    private boolean mailDomainCheck = true;
    /** DNS time of one mail run after which the remaining domains are not asked (env BILLING_MAIL_DOMAIN_CHECK_BUDGET_SECONDS). */
    private long mailDomainCheckBudgetSeconds = 30;
}
