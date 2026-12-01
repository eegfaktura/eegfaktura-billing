package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentItem;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentItemType;
import org.vfeeg.eegfaktura.billing.domain.MeteringPointType;
import org.vfeeg.eegfaktura.billing.model.DoBillingResults;
import org.vfeeg.eegfaktura.billing.model.MeteringPoint;
import org.vfeeg.eegfaktura.billing.model.ParticipantAmount;
import org.vfeeg.eegfaktura.billing.support.BillingRunFixture;
import org.vfeeg.eegfaktura.billing.support.BillingScenarioBase;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.vfeeg.eegfaktura.billing.domain.BillingDocumentType.CREDIT_NOTE;
import static org.vfeeg.eegfaktura.billing.domain.BillingDocumentType.INVOICE;
import static org.vfeeg.eegfaktura.billing.support.DocumentReaders.columnTexts;
import static org.vfeeg.eegfaktura.billing.support.DocumentReaders.header;

/**
 * Hint from the pilot group: the export column "Pos. Zählpunkttyp" was empty on the metering point fee rows.
 * The fee item now stores the meter's type; kWh outputs recognise energy items by their item type.
 * In the service package for the PDF rows ({@code buildGroupedItemRows} is package-private).
 */
class MeteringPointFeeTypeTests extends BillingScenarioBase {

    /** Columns of sheet "Details" (pinned by their header text). */
    private static final int TYPE = 18;
    private static final int TEXT = 19;
    private static final int UNIT = 21;

    @Autowired
    BillingDocumentXlsxService xlsxService;

    /**
     * Participant 1: consumer C1 (200 kWh × 10 ct + 20 % = 24.00, fee 3.00 + 0.60) and producer P1
     * (100 kWh × 8 ct = 8.00 credit, fee 1.50 + 0.30). Both fees go on the invoice.
     */
    @Test
    void feeItemsCarryTheMeterTypeWithoutBecomingEnergy() throws IOException {
        BillingRunFixture world = insert(world()
                .master(consumer(1, "C1").tariffVat("20").meteringPointFee("3.00", "Zählpunkt C1", "0"), "200")
                .master(producer(1, "P1").meteringPointFee("1.50", "Zählpunkt P1", "20"), "100"), true);

        DoBillingResults results = bill(world, false);
        assertThat(results.getAbstractText(), is(RESULT_FINAL_OK));

        // items: the fees carry the type of their meter
        var docs = documents(results.getBillingRunId());
        List<BillingDocumentItem> invoiceItems = items(document(docs, 1, INVOICE).getId());
        assertThat(invoiceItems, hasSize(3));
        BillingDocumentItem energyC1 = find(invoiceItems, BillingDocumentItemType.ENERGY, "Anlage-Name: Anlage C1");
        BillingDocumentItem feeC1 = find(invoiceItems, BillingDocumentItemType.METERING_POINT_FEE,
                "Zählpunktgebühr: C1");
        BillingDocumentItem feeP1 = find(invoiceItems, BillingDocumentItemType.METERING_POINT_FEE,
                "Zählpunktgebühr: P1");
        assertThat(feeC1.getMeteringPointType(), is(MeteringPointType.CONSUMER));
        assertThat(feeP1.getMeteringPointType(), is(MeteringPointType.PRODUCER));
        assertThat(energyC1.getMeteringPointType(), is(MeteringPointType.CONSUMER));

        // PDF rows: no kWh on the fees, the C1 subtotal counts the energy only, P1 (fee only) has none
        List<Map<String, ?>> rows = new BillingPdfService(null, null)
                .buildGroupedItemRows(List.of(energyC1, feeC1, feeP1), Map.of());
        assertThat(rows.stream().map(r -> String.valueOf(r.get("rowType"))).toList(),
                is(List.of("H", "I", "I", "S", "H", "I")));
        assertThat(rows.get(1).get("amount"), is("200,00 kWh"));
        assertThat(rows.get(2).get("text"), is("Zählpunktgebühr"));
        assertThat(rows.get(2).get("amount"), is(""));
        assertThat(rows.get(3).get("amount"), is("<b>200,00 kWh</b>"));
        assertThat(rows.get(5).get("text"), is("Zählpunktgebühr"));
        assertThat(rows.get(5).get("amount"), is(""));

        // export: the type is filled on the fee rows, their unit stays empty
        byte[] xlsx = xlsxService.createXlsx(results.getBillingRunId());
        assertThat(header(xlsx, "Details", TYPE), is("Pos. Zählpunkttyp"));
        assertThat(header(xlsx, "Details", TEXT), is("Pos. Text"));
        assertThat(header(xlsx, "Details", UNIT), is("Pos. Mengeneinheit"));
        List<String> types = columnTexts(xlsx, "Details", TYPE);
        List<String> texts = columnTexts(xlsx, "Details", TEXT);
        List<String> units = columnTexts(xlsx, "Details", UNIT);
        List<String> detailRows = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            detailRows.add(types.get(i) + " | " + texts.get(i).lines().findFirst().orElse("") + " | " + units.get(i));
        }
        assertThat(detailRows, containsInAnyOrder(
                "Verbraucher | Anlage-Name: Anlage C1 | kWh",
                "Verbraucher | Zählpunktgebühr: C1 | ",
                "Erzeuger | Zählpunktgebühr: P1 | ",
                "Erzeuger | Anlage-Name: Anlage P1 | kWh"));
        assertThat(items(document(docs, 1, CREDIT_NOTE).getId()), hasSize(1));

        // participant amounts: per meter the energy only, the fees in their own sum
        assertThat(results.getParticipantAmounts(), hasSize(1));
        ParticipantAmount amount = results.getParticipantAmounts().get(0);
        Map<String, BigDecimal> perMeter = amount.getMeteringPoints().stream()
                .collect(Collectors.toMap(MeteringPoint::getId, MeteringPoint::getAmount));
        assertThat(perMeter.keySet(), containsInAnyOrder("C1", "P1"));
        assertThat(perMeter.get("C1"), comparesEqualTo(new BigDecimal("24.00")));
        assertThat(perMeter.get("P1"), comparesEqualTo(new BigDecimal("-8.00")));
        assertThat(amount.getMeteringPointFeeSum(), comparesEqualTo(new BigDecimal("5.40")));
    }

    /** The one item of the given item type whose text starts with the given text. */
    private static BillingDocumentItem find(List<BillingDocumentItem> items, BillingDocumentItemType itemType,
                                           String text) {
        List<BillingDocumentItem> found = items.stream()
                .filter(i -> i.getItemType() == itemType && i.getText().startsWith(text)).toList();
        assertThat(itemType + " " + text, found, hasSize(1));
        return found.get(0);
    }
}
