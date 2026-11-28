package tz.com.microfinace.reporting.services;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import tz.com.microfinace.reporting.entities.RegulatoryReturn;
import tz.com.microfinace.tenant.dto.TenantResponse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Excel and XBRL renderings of a regulatory return (BP-40 "export in the required format: XBRL, XML, Excel, PDF").
 * The XBRL instance names each figure {@code <prefix>:<SectionItem>} in the regulator's namespace
 * ({@code regulatory.xbrl.namespace}); map those names to the regulator's taxonomy before the first live filing.
 */
final class RegulatoryFormats {
    private RegulatoryFormats() {
    }

    /** One sheet with the figures, then one sheet per section table. */
    static byte[] excel(RegulatoryReturn x, TenantResponse t, Map<String, Object> data) {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle bold = wb.createCellStyle();
            Font f = wb.createFont();
            f.setBold(true);
            bold.setFont(f);
            Sheet summary = wb.createSheet("Return");
            int r = 0;
            r = row(summary, r, bold, "Institution", t.getLegalName());
            r = row(summary, r, bold, "Licence", t.getLicenceNo());
            r = row(summary, r, bold, "Template", x.getTemplateCode());
            r = row(summary, r, bold, "Period", x.getPeriod());
            r = row(summary, r, bold, "Reporting date", String.valueOf(x.getReportingDate()));
            r = row(summary, r, bold, "Version", String.valueOf(x.getVersion()));
            r++;
            r = row(summary, r, bold, "Section", "Item", "Value");
            for (Map.Entry<String, Object> s : data.entrySet()) {
                for (Map.Entry<?, ?> m : ((Map<?, ?>) ((Map<?, ?>) s.getValue()).get("metrics")).entrySet()) {
                    Row row = summary.createRow(r++);
                    row.createCell(0).setCellValue(s.getKey());
                    row.createCell(1).setCellValue(String.valueOf(m.getKey()));
                    value(row.createCell(2), m.getValue());
                }
            }
            for (int i = 0; i < 3; i++) summary.autoSizeColumn(i);
            for (Map.Entry<String, Object> s : data.entrySet()) {
                Map<?, ?> table = (Map<?, ?>) ((Map<?, ?>) s.getValue()).get("table");
                if (table == null) continue;
                Sheet sheet = wb.createSheet(safeName(s.getKey()));
                List<?> cols = (List<?>) table.get("columns");
                Row head = sheet.createRow(0);
                for (int i = 0; i < cols.size(); i++) {
                    Cell c = head.createCell(i);
                    c.setCellValue(String.valueOf(cols.get(i)));
                    c.setCellStyle(bold);
                }
                int n = 1;
                for (Object rowData : (List<?>) table.get("rows")) {
                    Row row = sheet.createRow(n++);
                    List<?> cells = (List<?>) rowData;
                    for (int i = 0; i < cells.size(); i++) value(row.createCell(i), cells.get(i));
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String xbrl(RegulatoryReturn x, TenantResponse t, Map<String, Object> data, String namespace, String prefix, String currency) {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        b.append("<xbrli:xbrl xmlns:xbrli=\"http://www.xbrl.org/2003/instance\" xmlns:link=\"http://www.xbrl.org/2003/linkbase\"")
                .append(" xmlns:xlink=\"http://www.w3.org/1999/xlink\" xmlns:iso4217=\"http://www.xbrl.org/2003/iso4217\"")
                .append(" xmlns:").append(prefix).append("=\"").append(esc(namespace)).append("\">\n");
        b.append("  <link:schemaRef xlink:type=\"simple\" xlink:href=\"").append(esc(namespace)).append("/").append(esc(x.getTemplateCode())).append(".xsd\"/>\n");
        b.append("  <xbrli:context id=\"c\"><xbrli:entity><xbrli:identifier scheme=\"").append(esc(namespace)).append("/licence\">")
                .append(esc(t.getLicenceNo() == null ? t.getCode() : t.getLicenceNo())).append("</xbrli:identifier></xbrli:entity>")
                .append("<xbrli:period><xbrli:instant>").append(x.getReportingDate()).append("</xbrli:instant></xbrli:period></xbrli:context>\n");
        b.append("  <xbrli:unit id=\"ccy\"><xbrli:measure>iso4217:").append(esc(currency)).append("</xbrli:measure></xbrli:unit>\n");
        b.append("  <xbrli:unit id=\"pure\"><xbrli:measure>xbrli:pure</xbrli:measure></xbrli:unit>\n");
        for (Map.Entry<String, Object> s : data.entrySet()) {
            for (Map.Entry<?, ?> m : ((Map<?, ?>) ((Map<?, ?>) s.getValue()).get("metrics")).entrySet()) {
                String concept = prefix + ":" + concept(s.getKey(), String.valueOf(m.getKey()));
                Object v = m.getValue();
                BigDecimal n = number(v);
                if (n != null) {
                    boolean ratio = String.valueOf(m.getKey()).toLowerCase().matches(".*(ratio|percent|rate|count|number).*");
                    b.append("  <").append(concept).append(" contextRef=\"c\" unitRef=\"").append(ratio ? "pure" : "ccy").append("\" decimals=\"")
                            .append(ratio ? "4" : "2").append("\">").append(n.toPlainString()).append("</").append(concept).append(">\n");
                } else if (v != null) {
                    b.append("  <").append(concept).append(" contextRef=\"c\">").append(esc(String.valueOf(v))).append("</").append(concept).append(">\n");
                }
            }
        }
        return b.append("</xbrli:xbrl>\n").toString();
    }

    static String concept(String section, String item) {
        String raw = (section + "_" + item).replaceAll("[^A-Za-z0-9]+", "_");
        StringBuilder out = new StringBuilder();
        for (String part : raw.split("_")) if (!part.isEmpty()) out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        return Character.isDigit(out.charAt(0)) ? "R" + out : out.toString();
    }

    private static int row(Sheet s, int r, CellStyle bold, String... values) {
        Row row = s.createRow(r);
        for (int i = 0; i < values.length; i++) {
            Cell c = row.createCell(i);
            c.setCellValue(values[i] == null ? "" : values[i]);
            if (i == 0) c.setCellStyle(bold);
        }
        return r + 1;
    }

    private static void value(Cell c, Object v) {
        BigDecimal n = number(v);
        if (n != null) c.setCellValue(n.doubleValue());
        else c.setCellValue(v == null ? "" : String.valueOf(v));
    }

    private static BigDecimal number(Object v) {
        if (v instanceof Number) return new BigDecimal(v.toString());
        if (v instanceof String s && s.matches("-?\\d+(\\.\\d+)?")) return new BigDecimal(s);
        return null;
    }

    private static String safeName(String s) {
        String n = s.replaceAll("[\\\\/?*\\[\\]:]", "_");
        return n.length() > 31 ? n.substring(0, 31) : n;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
