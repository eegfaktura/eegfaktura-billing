package org.vfeeg.eegfaktura.billing.service;

import jakarta.persistence.EntityManager;
import org.vfeeg.eegfaktura.billing.repos.BillingConfigRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingMailTemplateFileRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingMailTemplateRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingMasterdataRepository;
import org.vfeeg.eegfaktura.billing.repos.FileDataRepository;
import org.vfeeg.eegfaktura.billing.util.AppProperties;

/** The {@link MailTemplateService} with its collaborators wired by hand, as Spring does. */
final class MailTemplateServices {

    private MailTemplateServices() {
    }

    static MailTemplateService create(MailTemplateCatalog catalog, MailHtmlPolicy policy,
                                      MailTemplateRenderer renderer, BillingMailTemplateRepository templateRepository,
                                      BillingMailTemplateFileRepository fileRepository,
                                      FileDataRepository fileDataRepository,
                                      BillingMasterdataRepository masterdataRepository,
                                      BillingConfigRepository configRepository, EmailService emailService,
                                      AppProperties appProperties, EntityManager entityManager) {
        MailTemplateFiles files = new MailTemplateFiles(fileRepository, fileDataRepository, entityManager);
        return new MailTemplateService(catalog, policy, renderer, templateRepository, emailService, appProperties,
                files, new MailTemplateValidation(policy, renderer),
                new MailTemplateValues(masterdataRepository, configRepository),
                new MailTemplateSending(catalog, policy, renderer, templateRepository, files));
    }
}
