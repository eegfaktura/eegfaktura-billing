package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.Test;
import org.vfeeg.eegfaktura.billing.domain.BillingDocument;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentItem;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentItemType;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentType;
import org.vfeeg.eegfaktura.billing.domain.MeteringPointType;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentItemRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.vfeeg.eegfaktura.billing.support.DocumentReaders.columnTexts;

/**
 * Items written before V1_18 have no item type; the metering point fee had no meter type either.
 * Such documents render and export as before: kWh only on the energy item.
 */
class MeteringPointFeeLegacyItemTests {

    private static BillingDocumentItem item(BillingDocumentItemType itemType, MeteringPointType type, String text,
                                            String amount) {
        BillingDocumentItem item = new BillingDocumentItem();
        item.setItemType(itemType);
        item.setMeteringPointId("AT001");
        item.setMeteringPointType(type);
        item.setText(text);
        item.setAmount(new BigDecimal(amount));
        item.setNetValue(BigDecimal.ONE);
        item.setGrossValue(BigDecimal.ONE);
        item.setVatValueInEuro(BigDecimal.ZERO);
        return item;
    }

    private static BillingDocumentItem oldEnergy() {
        return item(null, MeteringPointType.CONSUMER, "AT001\nTarif: Bezug", "114.05");
    }

    private static BillingDocumentItem oldFee() {
        return item(null, null, "Zählpunktgebühr: AT001", "1");
    }

    @Test
    void energyItemByItemTypeAndForOldItemsByTheLegacyRule() {
        assertTrue(BillingService.isEnergyItem(item(BillingDocumentItemType.ENERGY, MeteringPointType.PRODUCER,
                "P", "1")));
        assertFalse(BillingService.isEnergyItem(item(BillingDocumentItemType.METERING_POINT_FEE,
                MeteringPointType.CONSUMER, "Zählpunktgebühr: AT001", "1")));
        assertTrue(BillingService.isEnergyItem(oldEnergy()));
        assertFalse(BillingService.isEnergyItem(oldFee()));
        // an old item carrying a type and the fee text (not written by any version) is no energy item either
        assertFalse(BillingService.isEnergyItem(item(null, MeteringPointType.CONSUMER, "Zählpunktgebühr: AT001",
                "1")));
        assertFalse(BillingService.isEnergyItem(item(null, null, "Mitgliedsgebühr", "1")));
    }

    @Test
    void oldDocumentRendersAsBefore() {
        List<Map<String, ?>> rows = new BillingPdfService(null, null)
                .buildGroupedItemRows(List.of(oldEnergy(), oldFee()), Map.of());

        assertEquals(List.of("H", "I", "I", "S"), rows.stream().map(r -> String.valueOf(r.get("rowType"))).toList());
        assertEquals("114,05 kWh", rows.get(1).get("amount"));
        assertEquals("Zählpunktgebühr", rows.get(2).get("text"));
        assertEquals("", rows.get(2).get("amount"));
        assertEquals("<b>114,05 kWh</b>", rows.get(3).get("amount"));
    }

    @Test
    void oldDocumentExportsAsBefore() throws IOException {
        BillingDocument document = new BillingDocument();
        document.setBillingDocumentType(BillingDocumentType.INVOICE);
        BillingDocumentItem energy = oldEnergy();
        BillingDocumentItem fee = oldFee();
        energy.setBillingDocument(document);
        fee.setBillingDocument(document);
        UUID runId = UUID.randomUUID();
        BillingDocumentRepository documents = mock(BillingDocumentRepository.class);
        BillingDocumentItemRepository items = mock(BillingDocumentItemRepository.class);
        when(documents.findByBillingRunId(runId)).thenReturn(List.of(document));
        when(items.findByBillingRunId(runId)).thenReturn(List.of(energy, fee));

        byte[] xlsx = new BillingDocumentXlsxService(documents, items).createXlsx(runId);

        assertEquals(List.of("Verbraucher", ""), columnTexts(xlsx, "Details", 18)); // Pos. Zählpunkttyp
        assertEquals(List.of("kWh", ""), columnTexts(xlsx, "Details", 21));         // Pos. Mengeneinheit
    }
}
