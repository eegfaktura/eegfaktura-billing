package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.vfeeg.eegfaktura.billing.domain.*;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentItemRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The export of a run as XLSX against a stored export (golden file, made by the code before the columns became lists,
 * CQ 261205-mm3-4): the same sheets, shared strings, styles and cells. Only {@code docProps/core.xml} (time of
 * creation) is not compared.
 */
class BillingDocumentXlsxGoldenTests {

    @Test
    void theExportEqualsTheStoredExport() throws Exception {
        BillingDocumentRepository docs = mock(BillingDocumentRepository.class);
        BillingDocumentItemRepository itemRepo = mock(BillingDocumentItemRepository.class);
        UUID run = UUID.randomUUID();
        List<BillingDocument> documents = new ArrayList<>();
        List<BillingDocumentItem> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            BillingDocument d = new BillingDocument();
            d.setBillingDocumentType(BillingDocumentType.values()[i % BillingDocumentType.values().length]);
            d.setDocumentNumber(i == 3 ? null : "R" + i);
            d.setDocumentDate(i == 2 ? null : LocalDate.of(2026, 1 + i, 3));
            d.setClearingPeriodIdentifier("Abr_YM-2026-" + (i + 1));
            d.setRecipientName("Name " + i);
            d.setRecipientParticipantNumber("M" + i);
            d.setRecipientAddressLine1("Str " + i);
            d.setRecipientAddressLine2(i % 2 == 0 ? "1010 Wien" : null);
            d.setRecipientBankOwner("Owner");
            d.setRecipientBankIban("AT61" + i);
            d.setRecipientSepaMandateIssueDate(i % 2 == 0 ? LocalDate.of(2025, 5, 5) : null);
            d.setRecipientSepaMandateReference("MR" + i);
            d.setRecipientSepaDirectDebit(i % 2 == 0 ? "CORE" : null);
            d.setIssuerName("EEG");
            d.setIssuerBankName("Bank");
            d.setIssuerBankIBAN("AT99");
            d.setIssuerBankCreditorId("C1");
            d.setVat1Percent(new BigDecimal("20")); d.setVat1SumInEuro(new BigDecimal("1.005"));
            if (i % 2 == 1) { d.setVat2Percent(new BigDecimal("10")); d.setVat2SumInEuro(new BigDecimal("0.5")); }
            d.setNetAmountInEuro(new BigDecimal("10.126")); d.setGrossAmountInEuro(new BigDecimal("12.0"));
            d.setIssuerVatId("ATU1"); d.setRecipientVatId(i % 3 == 0 ? "ATU2" : null);
            d.setRecipientFirstname(i % 2 == 0 ? "Anna" : null); d.setRecipientLastname(i % 3 == 0 ? "Muster" : null);
            documents.add(d);
            for (int j = 0; j < 3; j++) {
                BillingDocumentItem it = new BillingDocumentItem();
                it.setBillingDocument(d);
                it.setMeteringPointId(j == 2 ? null : "AT00" + j);
                it.setMeteringPointType(j == 0 ? MeteringPointType.PRODUCER : j == 1 ? MeteringPointType.CONSUMER : null);
                it.setText(j == 0 ? "Anlage-Name: A\nAT00\nTarif: Zeit-1 (06:00 - 10:00)\nMenge (1 kWh) = x" : "Text " + j);
                it.setTariffName(j == 1 ? null : "Tarif");
                it.setAmount(new BigDecimal("3.456")); it.setPricePerUnit(new BigDecimal("12.5"));
                it.setPpuUnit(j == 0 ? null : "€");
                it.setDiscountPercent(new BigDecimal("5")); it.setNetValue(new BigDecimal("1")); it.setVatPercent(new BigDecimal("20"));
                it.setVatValueInEuro(new BigDecimal("0.2")); it.setGrossValue(new BigDecimal("1.2"));
                it.setItemType(j == 2 ? BillingDocumentItemType.PARTICIPANT_FEE : BillingDocumentItemType.ENERGY);
                items.add(it);
            }
        }
        when(docs.findByBillingRunId(run)).thenReturn(documents);
        when(itemRepo.findByBillingRunId(run)).thenReturn(items);
        byte[] xlsx = new BillingDocumentXlsxService(docs, itemRepo).createXlsx(run);

        try (ZipFile expected = zip(new ClassPathResource("golden/xlsx-export.xlsx").getContentAsByteArray());
             ZipFile actual = zip(xlsx)) {
            assertThat(names(actual), is(names(expected)));
            for (String name : names(expected)) {
                if (!name.equals("docProps/core.xml")) {
                    assertThat(name, text(actual, name), is(text(expected, name)));
                }
            }
        }
    }

    private static ZipFile zip(byte[] content) throws Exception {
        Path file = Files.createTempFile("xlsx-golden-", ".xlsx");
        file.toFile().deleteOnExit();
        Files.write(file, content);
        return new ZipFile(file.toFile());
    }

    // POI writes the XML header of docProps/app.xml with the platform line separator, so the golden file made on
    // Windows has CRLF there and the export in CI LF (billing 261206-mm1). Only the line separator is normalised.
    private static String text(ZipFile zip, String name) throws Exception {
        return new String(zip.getInputStream(zip.getEntry(name)).readAllBytes(), UTF_8).replace("\r\n", "\n");
    }

    private static List<String> names(ZipFile zip) {
        return Collections.list(zip.entries()).stream().map(ZipEntry::getName).toList();
    }
}
