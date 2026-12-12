package vn.ptit.spx.orderservice.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * UC07: Bộ đọc CSV tối giản theo RFC 4180 (hỗ trợ ô có dấu phẩy / xuống dòng nằm trong ngoặc kép,
 * ký tự "" thoát dấu ngoặc kép, BOM UTF-8 của Excel, tự nhận dấu phân cách ; khi file xuất từ Excel tiếng Việt).
 */
public final class CsvParser {

    private CsvParser() {}

    public static List<List<String>> parse(String content) {
        String text = content == null ? "" : content;
        if (text.startsWith("﻿")) text = text.substring(1);
        char delimiter = detectDelimiter(text);

        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == delimiter) {
                row.add(cell.toString().trim());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString().trim());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(c);
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString().trim());
            rows.add(row);
        }
        return rows;
    }

    private static char detectDelimiter(String text) {
        int end = text.indexOf('\n');
        String header = end >= 0 ? text.substring(0, end) : text;
        long commas = header.chars().filter(ch -> ch == ',').count();
        long semis = header.chars().filter(ch -> ch == ';').count();
        return semis > commas ? ';' : ',';
    }
}
