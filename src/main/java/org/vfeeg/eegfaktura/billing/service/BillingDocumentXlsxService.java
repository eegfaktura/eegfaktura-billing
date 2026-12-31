package org.vfeeg.eegfaktura.billing.service;

import jakarta.transaction.Transactional;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.vfeeg.eegfaktura.billing.domain.BillingDocument;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentItem;
import org.vfeeg.eegfaktura.billing.domain.MeteringPointType;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentItemRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

@Service
@Transactional

public class BillingDocumentXlsxService {

    private final BillingDocumentRepository billingDocumentRepository;
    private final BillingDocumentItemRepository billingDocumentItemRepository;

    public BillingDocumentXlsxService(BillingDocumentRepository billingDocumentRepository,
                                      BillingDocumentItemRepository billingDocumentItemRepository) {
        this.billingDocumentRepository = billingDocumentRepository;
        this.billingDocumentItemRepository = billingDocumentItemRepository;
    }

    /** One column of a sheet: header, value of a row and whether the cells carry the date style. */
    private record Column<R>(String header, Function<R, Object> value, boolean date) {

        static <R> Column<R> of(String header, Function<R, Object> value) {
            return new Column<>(header, value, false);
        }

        static <R> Column<R> dateOf(String header, Function<R, Object> value) {
            return new Column<>(header, value, true);
        }

        /** The same column for rows that hold the row of this column's type. */
        <S> Column<S> via(Function<S, R> row) {
            return new Column<>(header, source -> value.apply(row.apply(source)), date);
        }
    }

    private static String nullToEmpty(String text) {
        return text != null ? text : "";
    }

    /** The first columns of both sheets: the document, its recipient and its issuer. */
    private static final List<Column<BillingDocument>> DOCUMENT_COLUMNS = List.of(
            Column.of("Dokumenttyp", d -> BillingDocument.getDocumentTypeName(d.getBillingDocumentType())),
            Column.of("Nummer", BillingDocument::getDocumentNumber),
            Column.dateOf("Datum", BillingDocument::getDocumentDate),
            Column.of("Abrechnung", BillingDocument::getClearingPeriodIdentifier),
            Column.of("Empfänger Name", BillingDocument::getRecipientName),
            Column.of("Empfänger Mitgliedsnummer", BillingDocument::getRecipientParticipantNumber),
            Column.of("Empfänger Adresse 1", BillingDocument::getRecipientAddressLine1),
            Column.of("Empfänger Adresse 2", BillingDocument::getRecipientAddressLine2),
            Column.of("Empfänger Adresse 3", BillingDocument::getRecipientAddressLine3),
            Column.of("Empfänger Kontoeigner", BillingDocument::getRecipientBankOwner),
            Column.of("Empfänger Konto IBAN", BillingDocument::getRecipientBankIban),
            Column.dateOf("Empfänger Mandatsausstellung", BillingDocument::getRecipientSepaMandateIssueDate),
            Column.of("Empfänger Mandatsreferenz", BillingDocument::getRecipientSepaMandateReference),
            Column.of("Empfänger Einzugsart", BillingDocument::getRecipientSepaDirectDebit),
            Column.of("Ersteller Name", BillingDocument::getIssuerName),
            Column.of("Ersteller BankName", BillingDocument::getIssuerBankName),
            Column.of("Ersteller IBAN", BillingDocument::getIssuerBankIBAN),
            Column.of("Ersteller Creditor Id", BillingDocument::getIssuerBankCreditorId));

    /** The last columns of both sheets (the header "Vorame" is the one the community knows). */
    private static final List<Column<BillingDocument>> NAME_COLUMNS = List.of(
            Column.of("Empfänger Vorame", d -> nullToEmpty(d.getRecipientFirstname())),
            Column.of("Empfänger Nachname", d -> nullToEmpty(d.getRecipientLastname())));

    private static final List<Column<BillingDocument>> LIST_COLUMNS = concat(DOCUMENT_COLUMNS, List.of(
            Column.of("UST Satz 1 (%)", BillingDocument::getVat1Percent),
            Column.of("UST Satz 1 Summe (Euro)", BillingDocument::getVat1SumInEuro),
            Column.of("UST Satz 2 (%)", BillingDocument::getVat2Percent),
            Column.of("UST Satz 2 Summe (Euro)", BillingDocument::getVat2SumInEuro),
            Column.of("Rechnungsbetrag Netto", BillingDocument::getNetAmountInEuro),
            Column.of("Rechnungsbetrag Brutto", BillingDocument::getGrossAmountInEuro),
            Column.of("Ersteller UID", BillingDocument::getIssuerVatId),
            Column.of("Empfänger UID", BillingDocument::getRecipientVatId)), NAME_COLUMNS);

    private static final List<Column<BillingDocumentItem>> DETAIL_COLUMNS = concat(
            DOCUMENT_COLUMNS.stream().map(c -> c.via(BillingDocumentItem::getBillingDocument)).toList(),
            List.of(
                    Column.<BillingDocumentItem>of("Pos. Zählpunkttyp", i -> i.getMeteringPointType() != null
                            ? i.getMeteringPointType() == MeteringPointType.PRODUCER ? "Erzeuger" : "Verbraucher"
                            : ""),
                    Column.of("Pos. Text", BillingDocumentXlsxService::xlsxPositionText),
                    Column.of("Pos. Menge", BillingDocumentItem::getAmount),
                    Column.of("Pos. Mengeneinheit", i -> BillingService.isEnergyItem(i) ? "kWh" : ""),
                    Column.of("Pos. Preis / Einheit", BillingDocumentItem::getPricePerUnit),
                    Column.of("Pos. Preis / Einheit Euro/Cent", i -> i.getPpuUnit() != null ? i.getPpuUnit() : "Ct"),
                    Column.of("Pos. Rabatt %", BillingDocumentItem::getDiscountPercent),
                    Column.of("Pos. Nettobetrag", BillingDocumentItem::getNetValue),
                    Column.of("Pos. UST %", BillingDocumentItem::getVatPercent),
                    Column.of("Pos. UST Betrag", BillingDocumentItem::getVatValueInEuro),
                    Column.of("Pos. Bruttobetrag", BillingDocumentItem::getGrossValue),
                    Column.of("Pos. Tarif", BillingDocumentXlsxService::xlsxPositionTariff)),
            NAME_COLUMNS.stream().map(c -> c.via(BillingDocumentItem::getBillingDocument)).toList());

    @SafeVarargs
    private static <R> List<Column<R>> concat(List<Column<R>>... parts) {
        return java.util.Arrays.stream(parts).flatMap(List::stream).toList();
    }

    /** The sheet: a bold header row, then one row per element. */
    private <R> void createSheet(XSSFWorkbook xssfWorkbook, String name, List<Column<R>> columns, List<R> rows,
                                 CellStyle style, CellStyle dateStyle) {
        XSSFSheet xssfSheet = xssfWorkbook.createSheet(name);
        Row header = xssfSheet.createRow(0);
        CellStyle headerStyle = xssfWorkbook.createCellStyle();
        XSSFFont font = xssfWorkbook.createFont();
        font.setBold(true);
        font.setFontHeight(12);
        headerStyle.setFont(font);
        for (int column = 0; column < columns.size(); column++) {
            createCell(header, column, columns.get(column).header(), headerStyle);
        }
        int rowCount = 1;
        for (R element : rows) {
            Row row = xssfSheet.createRow(rowCount++);
            for (int column = 0; column < columns.size(); column++) {
                Column<R> definition = columns.get(column);
                createCell(row, column, definition.value().apply(element), definition.date() ? dateStyle : style);
            }
        }
    }

    private void createCell(Row row, int columnNumber, Object valueOfCell, CellStyle style) {
        Cell cell = row.createCell(columnNumber);
        if (valueOfCell instanceof Integer) {
            cell.setCellValue((Integer) valueOfCell);
        } else if (valueOfCell instanceof Long) {
            cell.setCellValue((Long) valueOfCell);
        } else if (valueOfCell instanceof String) {
            cell.setCellValue((String) valueOfCell);
        } else if (valueOfCell instanceof LocalDate){
            cell.setCellValue((LocalDate) valueOfCell);
        } else if (valueOfCell instanceof BigDecimal) {
            cell.setCellValue(((BigDecimal)valueOfCell)
                    .setScale(2, RoundingMode.HALF_UP).doubleValue());
        }
        cell.setCellStyle(style);
    }

    /**
     * Spalte "Pos. Text": fuer Erzeuger-/Verbraucher-Positionen nur die
     * Anlagen-/Zaehlpunkt-Zeilen (Anlage-Name / Anlage-Nr. / ZP), ohne das
     * ZVT-Fensterlabel ("Tarif: ...") und den freeKWh-Zusatz ("Menge (...").
     */
    private static String xlsxPositionText(BillingDocumentItem item) {
        String text = item.getText();
        if (text == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n")) {
            if (line.startsWith("Tarif:") || line.startsWith("Menge (")) continue;
            if (sb.length() > 0) sb.append("\n");
            sb.append(line);
        }
        return sb.toString();
    }

    /**
     * Spalte "Pos. Tarif": bei zeitbasierten Positionen die Auspraegung als
     * "<Tarifname> - <Zeitraum-Name>" (Basis / Zeitraum-1 / Zeitraum-2); bei
     * Einfach-Positionen unveraendert der Tarifname.
     */
    private static String xlsxPositionTariff(BillingDocumentItem item) {
        String tariffName = item.getTariffName() != null ? item.getTariffName() : "";
        String text = item.getText();
        if (text != null) {
            for (String line : text.split("\n")) {
                if (line.startsWith("Tarif:")) {
                    String zone = line.substring("Tarif:".length()).trim();
                    int p = zone.indexOf(" (");        // Zeiten "(HH:MM - HH:MM)" abschneiden
                    String zoneName = p > 0 ? zone.substring(0, p).trim() : zone;
                    if (zoneName.isEmpty()) zoneName = zone; // leerer Fenstername -> ganze Auspraegung
                    return tariffName.isEmpty() ? zoneName : tariffName + " - " + zoneName;
                }
            }
        }
        return tariffName;
    }

    public byte[] createXlsx (UUID billingRunId) throws IOException {

        List<BillingDocument> billingDocuments = billingDocumentRepository.findByBillingRunId(billingRunId);
        List<BillingDocumentItem> billingDocumentItems = billingDocumentItemRepository.findByBillingRunId(billingRunId);

        XSSFWorkbook xssfWorkbook = new XSSFWorkbook();

        CellStyle style = xssfWorkbook.createCellStyle();
        XSSFFont font = xssfWorkbook.createFont();
        font.setFontHeight(10);
        style.setFont(font);

        CellStyle dateStyle = xssfWorkbook.createCellStyle();
        CreationHelper createHelper = xssfWorkbook.getCreationHelper();
        short format = createHelper.createDataFormat().getFormat("dd.mm.yy");
        XSSFFont dateStylefont = xssfWorkbook.createFont();
        dateStylefont.setFontHeight(10);
        dateStyle.setDataFormat(format);
        dateStyle.setFont(dateStylefont);

        createSheet(xssfWorkbook, "Liste", LIST_COLUMNS, billingDocuments, style, dateStyle);
        createSheet(xssfWorkbook, "Details", DETAIL_COLUMNS, billingDocumentItems, style, dateStyle);

        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        xssfWorkbook.write(byteArrayOutputStream);
        xssfWorkbook.close();
        byteArrayOutputStream.close();

        return byteArrayOutputStream.toByteArray();
    }
}
