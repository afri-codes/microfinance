package tz.com.microfinace.payment.services;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * ISO 20022 messages (BP-58, ADR-10): builds a pacs.008.001.08 credit transfer with structured addresses, and reads
 * pacs.002 status reports, inbound pacs.008 credits, and camt.054/camt.053 entries. Parsing refuses DTDs and
 * external entities (XXE) and reads elements by local name, so the namespace version does not matter.
 */
public final class Iso20022 {
    private Iso20022() {
    }

    public record Party(String name, String account, String agent, String town, String country) {
    }

    public record CreditTransfer(String msgId, String endToEndId, String uetr, BigDecimal amount, String currency, LocalDate settlementDate, Party debtor,
                                 Party creditor, String remittance) {
    }

    public record Status(String originalEndToEndId, String status, String reasonCode, String reasonText) {
        public boolean accepted() {
            return "ACSC".equals(status) || "ACCC".equals(status) || "ACSP".equals(status);
        }

        public boolean rejected() {
            return "RJCT".equals(status);
        }
    }

    public record Entry(String endToEndId, BigDecimal amount, String currency, boolean credit, String counterpartyName, String counterpartyAccount,
                        String remittance, LocalDate bookingDate) {
    }

    public static String pacs008(CreditTransfer t) {
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        x.append("<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:pacs.008.001.08\"><FIToFICstmrCdtTrf><GrpHdr>");
        tag(x, "MsgId", t.msgId());
        tag(x, "CreDtTm", OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        tag(x, "NbOfTxs", "1");
        x.append("<SttlmInf><SttlmMtd>CLRG</SttlmMtd></SttlmInf></GrpHdr><CdtTrfTxInf><PmtId>");
        tag(x, "InstrId", t.endToEndId());
        tag(x, "EndToEndId", t.endToEndId());
        tag(x, "UETR", t.uetr());
        x.append("</PmtId><IntrBkSttlmAmt Ccy=\"").append(esc(t.currency())).append("\">").append(t.amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                .append("</IntrBkSttlmAmt>");
        tag(x, "IntrBkSttlmDt", t.settlementDate().toString());
        tag(x, "ChrgBr", "SLEV");
        party(x, "Dbtr", t.debtor());
        x.append("<DbtrAgt><FinInstnId><BICFI>").append(esc(t.debtor().agent())).append("</BICFI></FinInstnId></DbtrAgt>");
        x.append("<CdtrAgt><FinInstnId>").append(t.creditor().agent().matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?")
                ? "<BICFI>" + esc(t.creditor().agent()) + "</BICFI>" : "<ClrSysMmbId><MmbId>" + esc(t.creditor().agent()) + "</MmbId></ClrSysMmbId>").append("</FinInstnId></CdtrAgt>");
        party(x, "Cdtr", t.creditor());
        x.append("<RmtInf>");
        tag(x, "Ustrd", t.remittance());
        x.append("</RmtInf></CdtTrfTxInf></FIToFICstmrCdtTrf></Document>");
        return x.toString();
    }

    private static void party(StringBuilder x, String role, Party p) {
        x.append('<').append(role).append('>');
        tag(x, "Nm", p.name());
        x.append("<PstlAdr>");
        tag(x, "TwnNm", p.town() == null ? "NOTPROVIDED" : p.town());
        tag(x, "Ctry", p.country() == null ? "TZ" : p.country());
        x.append("</PstlAdr></").append(role).append('>');
        x.append('<').append(role).append("Acct><Id><Othr><Id>").append(esc(p.account())).append("</Id></Othr></Id></").append(role).append("Acct>");
    }

    public static List<Status> pacs002(String xml) {
        List<Status> out = new ArrayList<>();
        for (Element tx : elements(parse(xml).getDocumentElement(), "TxInfAndSts")) {
            Element rsn = first(tx, "StsRsnInf");
            out.add(new Status(text(tx, "OrgnlEndToEndId"), text(tx, "TxSts"), rsn == null ? null : text(rsn, "Cd"), rsn == null ? null : text(rsn, "AddtlInf")));
        }
        return out;
    }

    /** Credit transfers received (inbound pacs.008). */
    public static List<CreditTransfer> inboundPacs008(String xml) {
        List<CreditTransfer> out = new ArrayList<>();
        Element root = parse(xml).getDocumentElement();
        for (Element tx : elements(root, "CdtTrfTxInf")) {
            Element amt = first(tx, "IntrBkSttlmAmt");
            Element dbtr = first(tx, "Dbtr"), dbtrAcct = first(tx, "DbtrAcct"), cdtr = first(tx, "Cdtr"), cdtrAcct = first(tx, "CdtrAcct");
            out.add(new CreditTransfer(text(root, "MsgId"), text(tx, "EndToEndId"), text(tx, "UETR"), new BigDecimal(amt.getTextContent().trim()), amt.getAttribute("Ccy"),
                    LocalDate.parse(text(tx, "IntrBkSttlmDt")), new Party(dbtr == null ? null : text(dbtr, "Nm"), dbtrAcct == null ? null : text(dbtrAcct, "Id"), null, null, null),
                    new Party(cdtr == null ? null : text(cdtr, "Nm"), cdtrAcct == null ? null : text(cdtrAcct, "Id"), null, null, null), text(tx, "Ustrd")));
        }
        return out;
    }

    /** Entries of a camt.054 notification or camt.053 statement. */
    public static List<Entry> camtEntries(String xml) {
        List<Entry> out = new ArrayList<>();
        for (Element n : elements(parse(xml).getDocumentElement(), "Ntry")) {
            Element amt = first(n, "Amt");
            boolean credit = "CRDT".equals(text(n, "CdtDbtInd"));
            Element party = credit ? first(n, "Dbtr") : first(n, "Cdtr");
            Element acct = credit ? first(n, "DbtrAcct") : first(n, "CdtrAcct");
            String date = text(first(n, "BookgDt"), "Dt");
            out.add(new Entry(text(n, "EndToEndId"), new BigDecimal(amt.getTextContent().trim()), amt.getAttribute("Ccy"), credit, party == null ? null : text(party, "Nm"),
                    acct == null ? null : text(acct, "Id"), text(n, "Ustrd"), date == null ? null : LocalDate.parse(date)));
        }
        return out;
    }

    static Document parse(String xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            DocumentBuilder b = f.newDocumentBuilder();
            return b.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalArgumentException("Not a readable ISO 20022 message: " + e.getMessage(), e);
        }
    }

    private static List<Element> elements(Element root, String local) {
        List<Element> out = new ArrayList<>();
        NodeList all = root.getElementsByTagNameNS("*", local);
        for (int i = 0; i < all.getLength(); i++) out.add((Element) all.item(i));
        if (local.equals(root.getLocalName())) out.add(0, root);
        return out;
    }

    private static Element first(Element in, String local) {
        if (in == null) return null;
        NodeList all = in.getElementsByTagNameNS("*", local);
        return all.getLength() == 0 ? null : (Element) all.item(0);
    }

    private static String text(Element in, String local) {
        Element e = first(in, local);
        if (e == null) return null;
        for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c.getNodeType() == Node.ELEMENT_NODE) return deepText(e); // e.g. an account: Id/Othr/Id or Id/IBAN
        }
        String t = e.getTextContent();
        return t == null ? null : t.trim();
    }

    /** The last element under e that holds text directly. */
    private static String deepText(Element e) {
        NodeList kids = e.getElementsByTagNameNS("*", "*");
        for (int i = kids.getLength() - 1; i >= 0; i--) {
            Node n = kids.item(i);
            if (n.getFirstChild() != null && n.getFirstChild().getNodeType() == Node.TEXT_NODE && !n.getTextContent().isBlank()) return n.getTextContent().trim();
        }
        return e.getTextContent().trim();
    }

    private static void tag(StringBuilder x, String name, String value) {
        if (value == null || value.isBlank()) return;
        x.append('<').append(name).append('>').append(esc(value)).append("</").append(name).append('>');
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
    }
}
