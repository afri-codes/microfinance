package tz.com.microfinace.documentGeneration.services;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.util.Matrix;
import tz.com.microfinace.documentGeneration.dto.KeyFacts;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Renders the offer letter with its key facts statement (BP-21, BP-64), and the signed copy: every page turned into an
 * image so the text cannot be edited, a signature page added and a watermark across each page.
 */
public final class OfferPdf {
    /** Text weight; bold is drawn as filled and stroked text of the one embedded font. */
    private enum Weight { REGULAR, BOLD }

    private static final Weight REGULAR = Weight.REGULAR, BOLD = Weight.BOLD;
    /** Liberation Sans, shipped inside PDFBox: embedding it means rendering never searches the system's fonts. */
    private static final String FONT = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static final float MARGIN = 50, WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private OfferPdf() {
    }

    /** What the signature page records. */
    public record Signature(String method, String signedAt, String phoneMasked, String takenBy, String offerSha256, String reference) {
    }

    public static byte[] offer(KeyFacts k) {
        boolean sw = "sw".equals(k.language());
        try (PDDocument doc = new PDDocument()) {
            Writer w = new Writer(doc);
            w.text(k.lender(), BOLD, 16);
            w.text(line(k.lenderPhone(), k.lenderEmail()), REGULAR, 9);
            w.gap(10);
            boolean m = k.murabaha(); // BP-67: a sale at cost plus a fixed profit, so no "loan" or "interest"
            w.text(m ? (sw ? "OFA YA MAUZO YA MURABAHA NA TAARIFA MUHIMU" : "MURABAHA SALE OFFER AND KEY FACTS STATEMENT")
                    : sw ? "BARUA YA OFA YA MKOPO NA TAARIFA MUHIMU" : "LOAN OFFER AND KEY FACTS STATEMENT", BOLD, 13);
            w.text((sw ? "Ofa " : "Offer ") + k.offerNo() + "   " + (sw ? "Ombi " : "Application ") + k.applicationNo() + "   "
                    + (sw ? "Tarehe " : "Date ") + DATE.format(k.issuedOn()), REGULAR, 9);
            w.text((sw ? "Ofa hii inaisha tarehe " : "This offer expires on ") + DATE.format(k.expiresOn()), BOLD, 10);
            w.gap(8);
            w.text((sw ? "Mkopaji: " : "Borrower: ") + k.borrower() + " (" + k.customerNo() + ")", REGULAR, 10);
            w.text((sw ? "Bidhaa: " : "Product: ") + k.product() + (k.purpose() == null ? "" : "   " + (sw ? "Lengo: " : "Purpose: ") + k.purpose()), REGULAR, 10);

            w.heading(m ? (sw ? "1. Bei ya mauzo" : "1. The sale price") : sw ? "1. Gharama ya mkopo" : "1. What the loan costs");
            if (m) {
                w.pair(sw ? "Bei ya gharama ya mali" : "Cost price of the asset", money(k.currency(), k.amount()));
                w.pair(sw ? "Faida (imewekwa sasa, haiongezeki)" : "Profit (fixed now, never increased)", money(k.currency(), k.totalInterest()));
                w.pair(sw ? "Kiwango cha faida (bapa, kwa mwaka)" : "Profit rate (flat, per year)", pct(k.annualRate()));
                w.pair(sw ? "Gharama kwa mwaka (APR)" : "Annual percentage rate (APR)", pct(k.apr()));
                w.pair(sw ? "Jumla ya ada" : "Total fees", money(k.currency(), k.totalFees()));
                w.pair(sw ? "BEI YA MAUZO UTAKAYOLIPA" : "SALE PRICE YOU WILL PAY", money(k.currency(), k.totalPayable()), true);
                w.text(sw ? "Taasisi inanunua mali na kuimiliki kabla ya kukuuzia. Hakuna riba." : "The institution buys and owns the asset before selling it to you. No interest is charged.",
                        REGULAR, 8);
            } else {
            w.pair(sw ? "Kiasi cha mkopo" : "Loan amount", money(k.currency(), k.amount()));
            if (k.refinancePayoff() != null) w.pair(sw ? "Kulipa mkopo uliopo" : "Pays off your current loan", money(k.currency(), k.refinancePayoff()));
            w.pair(sw ? "Kiasi utakachopokea" : "Amount you receive", money(k.currency(), k.netReceived()));
            w.pair(sw ? "Riba kwa mwaka" : "Interest rate (per year)", pct(k.annualRate()) + "  (" + k.interestMethod() + ")");
            w.pair(sw ? "Gharama ya mkopo kwa mwaka (APR)" : "Annual percentage rate (APR)", pct(k.apr()));
            w.pair(sw ? "Jumla ya riba" : "Total interest", money(k.currency(), k.totalInterest()));
            w.pair(sw ? "Jumla ya ada" : "Total fees", money(k.currency(), k.totalFees()));
            w.pair(sw ? "JUMLA UTAKAYOLIPA" : "TOTAL YOU WILL REPAY", money(k.currency(), k.totalPayable()), true);
            }

            w.heading(sw ? "2. Marejesho" : "2. Repayment");
            w.pair(sw ? "Idadi ya marejesho" : "Number of instalments", k.instalments() + "  (" + k.frequency() + ")");
            w.pair(sw ? "Rejesho" : "Instalment", money(k.currency(), k.instalmentAmount()));
            w.pair(sw ? "Rejesho la kwanza / la mwisho" : "First / last instalment",
                    (k.firstDueDate() == null ? "-" : DATE.format(k.firstDueDate())) + "  /  " + (k.lastDueDate() == null ? "-" : DATE.format(k.lastDueDate())));
            w.text(sw ? "Tarehe zinahesabiwa kuanzia siku mkopo utakapotolewa." : "Dates are counted from the day the loan is paid out.", REGULAR, 8);
            w.gap(4);
            float[] cols = {30, 80, 85, 75, 60, 85, 80};
            w.row(cols, BOLD, "#", sw ? "Tarehe" : "Due", m ? (sw ? "Gharama" : "Cost") : sw ? "Mtaji" : "Principal",
                    m ? (sw ? "Faida" : "Profit") : sw ? "Riba" : "Interest", sw ? "Ada" : "Fees", sw ? "Jumla" : "Total", sw ? "Salio" : "Balance");
            for (KeyFacts.Row r : k.schedule()) {
                w.row(cols, REGULAR, String.valueOf(r.number()), DATE.format(r.dueDate()), num(r.principal()), num(r.interest()), num(r.fees()),
                        num(r.total()), num(r.balanceAfter()));
            }

            w.heading(sw ? "3. Ada" : "3. Fees");
            if (k.fees().isEmpty()) w.text(sw ? "Hakuna ada." : "No fees.", REGULAR, 10);
            for (KeyFacts.Fee f : k.fees()) w.pair(f.name() + " - " + f.when(), money(k.currency(), f.amount()));

            w.heading(sw ? "4. Ukichelewa kulipa" : "4. If you pay late");
            if (k.penalties().isEmpty()) w.text(sw ? "Hakuna adhabu ya kuchelewa." : "No late-payment penalty.", REGULAR, 10);
            for (String p : k.penalties()) w.text("- " + p, REGULAR, 10);
            w.text(sw ? "Kuchelewa kulipa kunaongeza gharama na kunaweza kuathiri uwezo wako wa kukopa siku zijazo."
                    : "Paying late costs you more and can affect your ability to borrow in future.", REGULAR, 10);

            w.heading(sw ? "5. Haki zako" : "5. Your rights");
            w.text("- " + k.earlyRepayment(), REGULAR, 10);
            if (k.refinanceNote() != null) w.text("- " + k.refinanceNote(), REGULAR, 10);
            if (k.coolingOff() != null) w.text("- " + k.coolingOff(), BOLD, 10);
            w.text("- " + (sw ? "Una haki ya kuuliza swali lolote kabla ya kusaini. Malalamiko: " : "You may ask any question before signing. Complaints: ")
                    + line(k.lenderPhone(), k.lenderEmail()), REGULAR, 10);
            w.text("- " + (sw ? "Usisaini kama hujaelewa masharti haya." : "Do not sign unless you understand these terms."), REGULAR, 10);
            w.gap(10);
            w.text(sw ? "Kwa kusaini, unakubali masharti ya ofa hii na unathibitisha umeelewa taarifa hizi muhimu."
                    : "By signing you accept the terms of this offer and confirm that you understood these key facts.", BOLD, 10);
            w.close();
            info(doc, k.lender(), "Loan offer " + k.offerNo());
            return bytes(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The restructure addendum (BP-24): the change, the old remaining schedule, the new one and the consequences. */
    public static byte[] addendum(tz.com.microfinace.documentGeneration.dto.Addendum a) {
        boolean sw = "sw".equals(a.language());
        try (PDDocument doc = new PDDocument()) {
            Writer w = new Writer(doc);
            w.text(a.lender(), BOLD, 16);
            w.text(line(a.lenderPhone(), a.lenderEmail()), REGULAR, 9);
            w.gap(10);
            w.text(sw ? "NYONGEZA YA MKATABA WA MKOPO: MABADILIKO YA MAREJESHO" : "LOAN AGREEMENT ADDENDUM: CHANGE OF REPAYMENT TERMS", BOLD, 13);
            w.text((sw ? "Mkopo " : "Loan ") + a.loanNo() + "   " + (sw ? "Tarehe " : "Date ") + DATE.format(a.issuedOn()) + "   "
                    + (sw ? "Kumbukumbu " : "Reference ") + a.reference(), REGULAR, 9);
            w.gap(8);
            w.text((sw ? "Mkopaji: " : "Borrower: ") + a.borrower() + " (" + a.customerNo() + ")", REGULAR, 10);
            w.text((sw ? "Aina ya mabadiliko: " : "Type of change: ") + changeType(a.type(), sw), REGULAR, 10);
            w.text((sw ? "Sababu: " : "Reason: ") + a.reason(), REGULAR, 10);

            w.heading(sw ? "1. Kiasi kinachodaiwa leo" : "1. What is owed today");
            w.pair(sw ? "Mtaji uliobaki" : "Principal outstanding", money(a.currency(), a.principalOutstanding()));
            w.pair(sw ? "Riba iliyochelewa" : "Overdue interest", money(a.currency(), a.overdueInterest())
                    + (a.arrearsCapitalised() ? (sw ? "  (inaongezwa kwenye mtaji)" : "  (added to the principal)") : (sw ? "  (kwenye rejesho la kwanza)" : "  (due with the first new instalment)")));
            w.pair(sw ? "Adhabu" : "Penalties", money(a.currency(), a.penalties()) + (a.penaltiesWaived() ? (sw ? "  (zimesamehewa)" : "  (waived)") : ""));
            w.pair(sw ? "Mtaji mpya" : "New principal", money(a.currency(), a.newPrincipal()), true);

            w.heading(sw ? "2. Masharti mapya" : "2. The new terms");
            w.pair(sw ? "Riba kwa mwaka" : "Interest rate (per year)", pct(a.rate()));
            w.pair(sw ? "Idadi ya marejesho" : "Number of instalments", String.valueOf(a.tenure()));
            w.pair(sw ? "Rejesho (zamani / sasa)" : "Instalment (was / now)", money(a.currency(), a.oldInstalment()) + "  /  " + money(a.currency(), a.newInstalment()));
            w.pair(sw ? "Jumla ya kulipa (zamani / sasa)" : "Total to repay (was / now)", money(a.currency(), a.oldTotal()) + "  /  " + money(a.currency(), a.newTotal()), true);
            BigDecimal more = a.newTotal().subtract(a.oldTotal());
            if (more.signum() > 0) {
                w.text(sw ? "Mabadiliko haya yanaongeza gharama ya mkopo kwa " + money(a.currency(), more) + "."
                        : "This change makes the loan cost " + money(a.currency(), more) + " more in total.", BOLD, 10);
            }
            float[] cols = {30, 80, 85, 75, 60, 60, 85};
            w.heading(sw ? "3. Ratiba mpya" : "3. The new schedule");
            w.row(cols, BOLD, "#", sw ? "Tarehe" : "Due", sw ? "Mtaji" : "Principal", sw ? "Riba" : "Interest", sw ? "Ada" : "Fees", sw ? "Adhabu" : "Penalty", sw ? "Jumla" : "Total");
            for (var r : a.newSchedule()) w.row(cols, REGULAR, String.valueOf(r.number()), DATE.format(r.dueDate()), num(r.principal()), num(r.interest()), num(r.fees()), num(r.penalties()), num(r.total()));
            w.heading(sw ? "4. Ratiba inayobadilishwa (kilichobaki)" : "4. The schedule it replaces (what is left)");
            w.row(cols, BOLD, "#", sw ? "Tarehe" : "Due", sw ? "Mtaji" : "Principal", sw ? "Riba" : "Interest", sw ? "Ada" : "Fees", sw ? "Adhabu" : "Penalty", sw ? "Jumla" : "Total");
            for (var r : a.oldRemaining()) w.row(cols, REGULAR, String.valueOf(r.number()), DATE.format(r.dueDate()), num(r.principal()), num(r.interest()), num(r.fees()), num(r.penalties()), num(r.total()));

            w.heading(sw ? "5. Unachopaswa kujua" : "5. What you should know");
            w.text("- " + (sw ? "Masharti mengine ya mkataba wa awali yanabaki kama yalivyo, pamoja na wadhamini na dhamana."
                    : "All other terms of the original agreement stay as they are, including guarantors and collateral."), REGULAR, 10);
            w.text("- " + (sw ? "Mkopo uliobadilishwa unaripotiwa hivyo na unabaki kwenye daraja lake la hatari hadi ulipe marejesho kadhaa kwa wakati."
                    : "A restructured loan is reported as such and keeps its risk class until you make several payments on time."), REGULAR, 10);
            w.text("- " + (sw ? "Mabadiliko yanaanza baada ya kuidhinishwa na taasisi. Usisaini kama hujaelewa." : "The change takes effect once the lender approves it. Do not sign unless you understand it."), REGULAR, 10);
            w.gap(24);
            w.text((sw ? "Sahihi ya mkopaji" : "Borrower's signature") + " ______________________________   " + (sw ? "Tarehe" : "Date") + " ____________", REGULAR, 10);
            w.gap(14);
            w.text((sw ? "Kwa niaba ya " : "For ") + a.lender() + " ______________________________", REGULAR, 10);
            w.close();
            info(doc, a.lender(), "Restructure addendum " + a.loanNo());
            return bytes(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A savings statement (BP-42 view accounts: statements, PDF download). */
    public record StatementRow(java.time.LocalDate date, String reference, String description, BigDecimal debit, BigDecimal credit, BigDecimal balance) {
    }

    public static byte[] statement(String lender, String customer, String customerNo, String accountNo, String currency, java.time.LocalDate from,
                                   java.time.LocalDate to, BigDecimal opening, List<StatementRow> rows, BigDecimal closing, boolean sw) {
        try (PDDocument doc = new PDDocument()) {
            Writer w = new Writer(doc);
            w.text(lender, BOLD, 16);
            w.gap(6);
            w.text(sw ? "TAARIFA YA AKAUNTI" : "ACCOUNT STATEMENT", BOLD, 13);
            w.text((sw ? "Mteja: " : "Customer: ") + customer + " (" + customerNo + ")", REGULAR, 10);
            w.text((sw ? "Akaunti: " : "Account: ") + accountNo + "   " + currency, REGULAR, 10);
            w.text((sw ? "Kipindi: " : "Period: ") + DATE.format(from) + " - " + DATE.format(to), REGULAR, 10);
            w.gap(6);
            w.pair(sw ? "Salio la mwanzo" : "Opening balance", money(currency, opening));
            float[] cols = {70, 110, 150, 75, 75, 85};
            w.gap(4);
            w.row(cols, BOLD, sw ? "Tarehe" : "Date", sw ? "Kumbukumbu" : "Reference", sw ? "Maelezo" : "Description", sw ? "Kutoa" : "Debit", sw ? "Kuweka" : "Credit",
                    sw ? "Salio" : "Balance");
            for (StatementRow r : rows) {
                w.row(cols, REGULAR, DATE.format(r.date()), r.reference() == null ? "" : r.reference(), r.description() == null ? "" : r.description(),
                        r.debit() == null ? "" : num(r.debit()), r.credit() == null ? "" : num(r.credit()), num(r.balance()));
            }
            w.gap(4);
            w.pair(sw ? "Salio la mwisho" : "Closing balance", money(currency, closing), true);
            w.close();
            info(doc, lender, "Statement " + accountNo);
            return bytes(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A table of a report (regulatory return, social performance report). */
    public record ReportTable(String title, List<String> headers, List<List<String>> rows) {
    }

    /** A plain report: title lines, then each section as a key/value list or a table (BP-40, BP-66). */
    public static byte[] report(String lender, String title, List<String> lines, List<ReportTable> tables) {
        try (PDDocument doc = new PDDocument()) {
            Writer w = new Writer(doc);
            w.text(lender, BOLD, 16);
            w.gap(6);
            w.text(title, BOLD, 13);
            for (String l : lines) w.text(l, REGULAR, 10);
            for (ReportTable t : tables) {
                w.gap(8);
                w.heading(t.title());
                if (t.headers().isEmpty()) {
                    for (List<String> r : t.rows()) w.pair(r.get(0), r.size() > 1 ? r.get(1) : "");
                    continue;
                }
                float[] cols = new float[t.headers().size()];
                java.util.Arrays.fill(cols, WIDTH / cols.length);
                w.row(cols, BOLD, t.headers().toArray(String[]::new));
                for (List<String> r : t.rows()) w.row(cols, REGULAR, r.toArray(String[]::new));
            }
            w.close();
            info(doc, lender, title);
            return bytes(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The signed copy: the offer pages as images, a signature page, and a watermark on every page. */
    public static byte[] signed(byte[] offerPdf, Signature s, String watermark) {
        try (PDDocument source = PDDocument.load(offerPdf); PDDocument out = new PDDocument()) {
            // the signature page is written as text first, then flattened with the rest
            PDDocument sigDoc = new PDDocument();
            Writer w = new Writer(sigDoc);
            w.text("ELECTRONIC SIGNATURE / SAHIHI YA KIELEKTRONIKI", BOLD, 13);
            w.gap(6);
            w.pair("Method / Njia", s.method());
            w.pair("Signed at / Imesainiwa", s.signedAt());
            if (s.phoneMasked() != null) w.pair("One-time code sent to", s.phoneMasked());
            w.pair("Taken by (staff)", s.takenBy());
            w.pair("Reference", s.reference());
            w.gap(6);
            w.text("SHA-256 of the offer the customer was shown:", REGULAR, 9);
            w.text(s.offerSha256(), BOLD, 9);
            w.gap(6);
            w.text("The customer confirmed they understood the key facts before signing (BP-64).", REGULAR, 10);
            w.text("This copy is an image of each page and cannot be edited. Its SHA-256 is recorded by the lender at signing.", REGULAR, 9);
            w.close();

            PDFRenderer renderer = new PDFRenderer(source), sigRenderer = new PDFRenderer(sigDoc);
            List<BufferedImage> pages = new ArrayList<>();
            for (int i = 0; i < source.getNumberOfPages(); i++) pages.add(renderer.renderImageWithDPI(i, 150, ImageType.RGB));
            pages.add(sigRenderer.renderImageWithDPI(0, 150, ImageType.RGB));
            sigDoc.close();
            PDFont watermarkFont = font(out);
            for (BufferedImage img : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                out.addPage(page);
                PDImageXObject image = JPEGFactory.createFromImage(out, img, 0.85f);
                try (PDPageContentStream cs = new PDPageContentStream(out, page)) {
                    cs.drawImage(image, 0, 0, PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight());
                    PDExtendedGraphicsState light = new PDExtendedGraphicsState();
                    light.setNonStrokingAlphaConstant(0.12f);
                    cs.setGraphicsStateParameters(light);
                    cs.beginText();
                    cs.setFont(watermarkFont, 34);
                    cs.setNonStrokingColor(0.6f, 0f, 0f);
                    cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(40), 90, 180));
                    cs.showText(clean(watermark));
                    cs.endText();
                }
            }
            info(out, "", "Signed " + s.reference());
            return bytes(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- layout

    /** Writes top to bottom on A4 pages, wrapping long lines and starting new pages as needed. */
    private static final class Writer {
        private final PDDocument doc;
        private final PDFont font;
        private PDPageContentStream cs;
        private float y;

        Writer(PDDocument doc) throws IOException {
            this.doc = doc;
            this.font = font(doc);
            newPage();
        }

        void text(String s, Weight weight, float size) throws IOException {
            for (String line : wrap(clean(s), font, size, WIDTH)) {
                need(size + 4);
                show(MARGIN, line, weight, size);
                y -= size + 4;
            }
        }

        void heading(String s) throws IOException {
            gap(8);
            need(40);
            text(s, BOLD, 11);
            gap(2);
        }

        void pair(String label, String value) throws IOException {
            pair(label, value, false);
        }

        void pair(String label, String value, boolean strong) throws IOException {
            need(14);
            show(MARGIN, clean(label), strong ? BOLD : REGULAR, 10);
            show(MARGIN + 260, clean(value), BOLD, 10);
            y -= 14;
        }

        void row(float[] widths, Weight weight, String... cells) throws IOException {
            need(12);
            float x = MARGIN;
            for (int i = 0; i < cells.length; i++) {
                show(x, clean(cells[i]), weight, 8);
                x += widths[i];
            }
            y -= 12;
        }

        void gap(float h) {
            y -= h;
        }

        void close() throws IOException {
            cs.close();
        }

        private void need(float h) throws IOException {
            if (y - h < MARGIN) newPage();
        }

        private void newPage() throws IOException {
            if (cs != null) cs.close();
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            cs = new PDPageContentStream(doc, page);
            y = PDRectangle.A4.getHeight() - MARGIN;
        }

        private void show(float x, String s, Weight weight, float size) throws IOException {
            cs.beginText();
            cs.setFont(font, size);
            cs.setRenderingMode(weight == Weight.BOLD ? RenderingMode.FILL_STROKE : RenderingMode.FILL);
            cs.setLineWidth(size / 30f);
            cs.newLineAtOffset(x, y);
            cs.showText(s);
            cs.endText();
        }
    }

    private static PDFont font(PDDocument doc) throws IOException {
        try (var in = OfferPdf.class.getResourceAsStream(FONT)) {
            if (in == null) throw new IOException("Font not found: " + FONT);
            return PDType0Font.load(doc, in);
        }
    }

    static List<String> wrap(String s, PDFont font, float size, float width) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : s.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (font.getStringWidth(candidate) / 1000 * size > width && !current.isEmpty()) {
                lines.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        lines.add(current.toString());
        return lines;
    }

    /** The standard PDF fonts cover Latin-1: anything else becomes a close ASCII character or '?'. */
    static String clean(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '–' || c == '—') out.append('-');
            else if (c == '‘' || c == '’') out.append('\'');
            else if (c == '“' || c == '”') out.append('"');
            else if (c == '\t' || c == '\n' || c == '\r') out.append(' ');
            else if (c >= 32 && c <= 126 || c >= 160 && c <= 255) out.append(c);
            else out.append('?');
        }
        return out.toString();
    }

    private static String changeType(String type, boolean sw) {
        return switch (type) {
            case "TENURE_EXTENSION" -> sw ? "Kuongeza muda wa mkopo" : "Longer repayment period";
            case "INSTALMENT_REDUCTION" -> sw ? "Kupunguza rejesho" : "Lower instalments";
            case "MORATORIUM_PRINCIPAL" -> sw ? "Kulipa riba tu kwa muda" : "Interest only for a time";
            case "MORATORIUM_FULL" -> sw ? "Kusitisha marejesho kwa muda" : "Repayments paused for a time";
            case "RATE_CHANGE" -> sw ? "Kubadilisha riba" : "Change of interest rate";
            default -> type;
        };
    }

    private static String money(String currency, BigDecimal v) {
        return currency + " " + num(v);
    }

    private static String num(BigDecimal v) {
        if (v == null) return "-";
        DecimalFormat f = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ENGLISH));
        return f.format(v.setScale(2, RoundingMode.HALF_UP));
    }

    private static String pct(BigDecimal v) {
        return v == null ? "-" : v.setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    private static String line(String phone, String email) {
        return String.join("  ", java.util.stream.Stream.of(phone, email).filter(x -> x != null && !x.isBlank()).toList());
    }

    private static void info(PDDocument doc, String author, String title) {
        PDDocumentInformation i = doc.getDocumentInformation();
        i.setAuthor(author);
        i.setTitle(title);
        // a fixed date keeps the bytes of a document a pure function of its content
        Calendar fixed = Calendar.getInstance();
        fixed.setTimeInMillis(0);
        i.setCreationDate(fixed);
        i.setModificationDate(fixed);
    }

    private static byte[] bytes(PDDocument doc) throws IOException {
        // PDFBox would write a file ID from the clock; one from the content keeps equal documents byte-identical
        ByteArrayOutputStream draft = new ByteArrayOutputStream();
        org.apache.pdfbox.cos.COSArray fixed = new org.apache.pdfbox.cos.COSArray();
        fixed.add(new org.apache.pdfbox.cos.COSString(new byte[16]));
        fixed.add(new org.apache.pdfbox.cos.COSString(new byte[16]));
        doc.getDocument().getTrailer().setItem(org.apache.pdfbox.cos.COSName.ID, fixed);
        doc.save(draft);
        byte[] id;
        try {
            id = java.util.Arrays.copyOf(java.security.MessageDigest.getInstance("MD5").digest(draft.toByteArray()), 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        org.apache.pdfbox.cos.COSArray ids = new org.apache.pdfbox.cos.COSArray();
        ids.add(new org.apache.pdfbox.cos.COSString(id));
        ids.add(new org.apache.pdfbox.cos.COSString(id));
        doc.getDocument().getTrailer().setItem(org.apache.pdfbox.cos.COSName.ID, ids);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        return out.toByteArray();
    }
}
