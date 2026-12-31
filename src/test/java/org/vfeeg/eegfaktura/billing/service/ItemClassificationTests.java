package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.Test;
import org.vfeeg.eegfaktura.billing.domain.BillingDocument;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentItem;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentItemType;
import org.vfeeg.eegfaktura.billing.domain.MeteringPointType;
import org.vfeeg.eegfaktura.billing.model.ParticipantAmount;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.vfeeg.eegfaktura.billing.domain.BillingDocumentItemType.ENERGY;
import static org.vfeeg.eegfaktura.billing.domain.BillingDocumentItemType.JOINING_FEE;
import static org.vfeeg.eegfaktura.billing.domain.BillingDocumentItemType.METERING_POINT_FEE;
import static org.vfeeg.eegfaktura.billing.domain.BillingDocumentItemType.PARTICIPANT_FEE;
import static org.vfeeg.eegfaktura.billing.domain.MeteringPointType.CONSUMER;
import static org.vfeeg.eegfaktura.billing.domain.MeteringPointType.PRODUCER;

/**
 * What kind of item is it: the answer of every output (kWh in PDF and export, fee row in the PDF block, bucket of
 * the participant amounts) for each item variant written by a version of billing, with and without item type.
 * Pinned before the classification moved into one place (CQ 261205-mm1-1); the results must not change,
 * except the participant fee named like the metering-point fee, changed with 261205-mm2.
 */
class ItemClassificationTests {

    private static final String MP = "AT0030000000000000000000000000001";
    private static final String FEE_TEXT = BillingService.ZAEHLPUNKTGEBUEHR_TEXT + ": " + MP;

    private static BillingDocumentItem item(BillingDocumentItemType itemType, String meteringPointId,
                                            MeteringPointType meteringPointType, String text) {
        BillingDocumentItem item = new BillingDocumentItem();
        item.setItemType(itemType);
        item.setMeteringPointId(meteringPointId);
        item.setMeteringPointType(meteringPointType);
        item.setText(text);
        item.setAmount(new BigDecimal("12"));
        item.setNetValue(new BigDecimal("5"));
        item.setVatValueInEuro(BigDecimal.ZERO);
        item.setGrossValue(new BigDecimal("5"));
        return item;
    }

    /** "kWh output | PDF block row | participant amount bucket" of one item. */
    private static String outputs(BillingDocumentItem item) {
        String kWh = BillingService.isEnergyItem(item) ? "kWh" : "-";
        String pdf = "-";
        if (item.getMeteringPointId() != null) {
            List<Map<String, ?>> rows = new BillingPdfService(null, null)
                    .buildGroupedItemRows(List.of(item), Map.of());
            pdf = BillingService.ZAEHLPUNKTGEBUEHR_TEXT.equals(rows.get(1).get("text")) ? "fee row" : "item row";
        }
        ParticipantAmount amount = new ParticipantAmount();
        new ParticipantAmountService(null, null, null, null)
                .addParticipantAmountData(amount, new BillingDocument(), List.of(item));
        return kWh + " | " + pdf + " | " + bucket(amount);
    }

    private static String bucket(ParticipantAmount amount) {
        StringBuilder b = new StringBuilder();
        if (!amount.getMeteringPoints().isEmpty()) {
            b.append("energy ").append(amount.getMeteringPoints().get(0).getAmount().signum() > 0 ? "+" : "-");
        }
        if (amount.getParticipantFee().signum() != 0) b.append("participant fee");
        if (amount.getJoiningFee().signum() != 0) b.append("joining fee");
        if (amount.getMeteringPointFeeSum().signum() != 0) b.append("metering point fee");
        return b.toString();
    }

    @Test
    void itemsWithItemType() {
        assertEquals("kWh | item row | energy +", outputs(item(ENERGY, MP, CONSUMER, MP)));
        assertEquals("kWh | item row | energy -", outputs(item(ENERGY, MP, PRODUCER, "Anlage-Name: PV\n" + MP)));
        // since 1.15.0 the fee carries the meter type
        assertEquals("- | fee row | metering point fee",
                outputs(item(METERING_POINT_FEE, MP, CONSUMER, FEE_TEXT)));
        assertEquals("- | fee row | metering point fee",
                outputs(item(METERING_POINT_FEE, MP, null, FEE_TEXT)));
        assertEquals("- | - | participant fee", outputs(item(PARTICIPANT_FEE, null, null, "Mitgliedsbeitrag")));
        assertEquals("- | - | joining fee", outputs(item(JOINING_FEE, null, null, "Beitrittsgebühr")));
        // the community chooses the text of the joining fee (platform#260)
        assertEquals("- | - | joining fee",
                outputs(item(JOINING_FEE, null, null, BillingService.ZAEHLPUNKTGEBUEHR_TEXT + " einmalig")));
    }

    @Test
    void itemsWithoutItemType() {
        assertEquals("kWh | item row | energy +", outputs(item(null, MP, CONSUMER, MP + "\nTarif: Bezug")));
        assertEquals("kWh | item row | energy -", outputs(item(null, MP, PRODUCER, MP)));
        // an energy item without meter type shows no kWh but counts as energy (rules used until V1_18)
        assertEquals("- | item row | energy -", outputs(item(null, MP, null, MP)));
        // metering point fee with metering point (since ZVT) and without
        assertEquals("- | fee row | metering point fee", outputs(item(null, MP, null, FEE_TEXT)));
        assertEquals("- | - | metering point fee", outputs(item(null, null, null, FEE_TEXT)));
        // not written by any version: a meter type and the fee text
        assertEquals("- | fee row | metering point fee", outputs(item(null, MP, CONSUMER, FEE_TEXT)));
        assertEquals("- | - | participant fee", outputs(item(null, null, null, "Mitgliedsbeitrag")));
        // a legacy participant fee named Zählpunktgebühr… stays a metering point fee (known limit)
        assertEquals("- | - | metering point fee", outputs(item(null, null, null,
                BillingService.ZAEHLPUNKTGEBUEHR_TEXT + " Pauschale")));
    }

    /**
     * A participant fee whose name (chosen by the community) starts with „Zählpunktgebühr“ stays a participant fee:
     * the stored item type decides before the text (CQ 261205-mm2).
     */
    @Test
    void participantFeeNamedLikeTheMeteringPointFee() {
        assertEquals("- | - | participant fee", outputs(item(PARTICIPANT_FEE, null, null,
                BillingService.ZAEHLPUNKTGEBUEHR_TEXT + " Pauschale")));
    }
}
