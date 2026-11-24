package tz.com.microfinace.migration.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import tz.com.microfinace.migration.entities.MigrationKind;

import java.util.*;

/** RFC 4180 CSV (quoted cells, doubled quotes, line breaks inside quotes), checked against the template's columns. */
public final class MigrationCsv {
    public static final int MAX_ROWS = 50_000;

    private MigrationCsv() {
    }

    /** One data line: its line number in the file (header = 1) and its values by column. Blank lines are skipped. */
    public record Line(int lineNo, Map<String, String> values) {
    }

    public static List<Line> parse(MigrationKind kind, String text) {
        List<List<String>> records = records(text.startsWith("﻿") ? text.substring(1) : text);
        if (records.isEmpty()) throw new AfriException("The file is empty", ResponseEnum.VALIDATION_ERROR);
        List<String> header = records.get(0).stream().map(h -> h.trim().toLowerCase(Locale.ROOT)).toList();
        Set<String> known = new LinkedHashSet<>();
        MigrationTemplates.columns(kind).forEach(c -> known.add(c.name()));
        List<String> unknown = header.stream().filter(h -> !h.isEmpty() && !known.contains(h)).toList();
        if (!unknown.isEmpty()) {
            throw new AfriException("Unknown column(s) " + unknown + " for " + kind + "; the template has " + known, ResponseEnum.VALIDATION_ERROR);
        }
        List<String> missing = MigrationTemplates.columns(kind).stream().filter(c -> c.required() && !header.contains(c.name()))
                .map(MigrationTemplates.Column::name).toList();
        if (!missing.isEmpty()) throw new AfriException("Missing required column(s) " + missing, ResponseEnum.VALIDATION_ERROR);
        if (new HashSet<>(header).size() != header.size()) throw new AfriException("A column appears twice", ResponseEnum.VALIDATION_ERROR);

        List<Line> lines = new ArrayList<>();
        for (int r = 1; r < records.size(); r++) {
            List<String> rec = records.get(r);
            if (rec.stream().allMatch(String::isBlank)) continue;
            if (rec.size() > header.size()) {
                throw new AfriException("Line " + (r + 1) + " has " + rec.size() + " cells; the header has " + header.size(), ResponseEnum.VALIDATION_ERROR);
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) {
                String v = i < rec.size() ? rec.get(i).trim() : "";
                if (!header.get(i).isEmpty() && !v.isEmpty()) values.put(header.get(i), v);
            }
            lines.add(new Line(r + 1, values));
        }
        if (lines.isEmpty()) throw new AfriException("The file has a header but no data lines", ResponseEnum.VALIDATION_ERROR);
        if (lines.size() > MAX_ROWS) throw new AfriException("Up to " + MAX_ROWS + " lines per file; split it and upload the further parts with append=true", ResponseEnum.VALIDATION_ERROR);
        return lines;
    }

    static List<List<String>> records(String text) {
        List<List<String>> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false, any = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else if (ch == '"') quoted = false;
                else cell.append(ch);
            } else if (ch == '"') {
                quoted = true;
                any = true;
            } else if (ch == ',') {
                row.add(cell.toString());
                cell.setLength(0);
                any = true;
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString());
                out.add(row);
                row = new ArrayList<>();
                cell.setLength(0);
                any = false;
            } else {
                cell.append(ch);
                any = true;
            }
        }
        if (quoted) throw new AfriException("A quoted cell is not closed", ResponseEnum.VALIDATION_ERROR);
        if (any || cell.length() > 0) {
            row.add(cell.toString());
            out.add(row);
        }
        return out;
    }

    /** An exported cell: quoted when needed, and defused when a spreadsheet would run it as a formula. */
    static String cell(Object value) {
        String s = value == null ? "" : value.toString();
        return quote(!s.isEmpty() && "=+@".indexOf(s.charAt(0)) >= 0 && !s.matches("\\+\\d+") ? "'" + s : s);
    }

    static String quote(String s) {
        return s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }
}
