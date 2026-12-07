package uz.sinf.parollar;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Excel (.xlsx) va CSV fayllardan ism/login/parol ustunlarini o'qiydi. Tashqi kutubxonasiz. */
final class Sheet {
    private Sheet() {}

    /** Har bir qator — [ism, login, parol]. */
    static List<String[]> parse(byte[] bytes, String nameHint, File cacheDir) {
        String n = nameHint == null ? "" : nameHint.toLowerCase();
        try {
            if (n.endsWith(".xlsx") || (bytes.length > 2 && bytes[0] == 'P' && bytes[1] == 'K')) {
                return parseXlsx(bytes, cacheDir);
            }
        } catch (Exception ignored) {
        }
        return parseCsv(new String(bytes, StandardCharsets.UTF_8));
    }

    // -------------------------------------------------- CSV
    private static List<String[]> parseCsv(String text) {
        List<String[]> rows = new ArrayList<>();
        if (text.startsWith("﻿")) text = text.substring(1);   // BOM
        for (String line : text.split("\r?\n")) {
            if (line.trim().isEmpty()) continue;
            char sep = pickSep(line);
            List<String> cells = splitCsv(line, sep);
            String name = get(cells, 0), login = get(cells, 1), pass = get(cells, 2);
            // 3 ustundan ortig'i bo'lsa, qolgani parolga qo'shiladi
            for (int i = 3; i < cells.size(); i++) pass += sep + cells.get(i);
            rows.add(new String[]{name, login, pass});
        }
        return rows;
    }

    private static char pickSep(String line) {
        for (char c : new char[]{'\t', ';', ','}) {
            if (line.indexOf(c) >= 0) return c;
        }
        return ',';
    }

    private static List<String> splitCsv(String line, char sep) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                    else q = false;
                } else cur.append(c);
            } else if (c == '"') {
                q = true;
            } else if (c == sep) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else cur.append(c);
        }
        out.add(cur.toString().trim());
        return out;
    }

    private static String get(List<String> l, int i) {
        return i < l.size() ? l.get(i) : "";
    }

    // -------------------------------------------------- XLSX
    private static List<String[]> parseXlsx(byte[] bytes, File cacheDir) throws Exception {
        File tmp = File.createTempFile("sheet", ".xlsx", cacheDir);
        try (OutputStream os = new FileOutputStream(tmp)) {
            os.write(bytes);
        }
        try (ZipFile zf = new ZipFile(tmp)) {
            List<String> shared = sharedStrings(zf);
            ZipEntry ws = firstSheet(zf);
            if (ws == null) return new ArrayList<>();
            return rows(zf, ws, shared);
        } finally {
            tmp.delete();
        }
    }

    private static ZipEntry firstSheet(ZipFile zf) {
        ZipEntry best = zf.getEntry("xl/worksheets/sheet1.xml");
        if (best != null) return best;
        String bestName = null;
        java.util.Enumeration<? extends ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            String nm = e.getName();
            if (nm.startsWith("xl/worksheets/sheet") && nm.endsWith(".xml")) {
                if (bestName == null || nm.compareTo(bestName) < 0) { bestName = nm; best = e; }
            }
        }
        return best;
    }

    private static List<String> sharedStrings(ZipFile zf) throws Exception {
        List<String> out = new ArrayList<>();
        ZipEntry e = zf.getEntry("xl/sharedStrings.xml");
        if (e == null) return out;
        XmlPullParser xp = Xml.newPullParser();
        try (InputStream is = zf.getInputStream(e)) {
            xp.setInput(is, "UTF-8");
            StringBuilder cur = null;
            int ev = xp.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String nm = xp.getName();
                    if (nm.equals("si")) cur = new StringBuilder();
                    else if (nm.equals("t") && cur != null) cur.append(xp.nextText());
                } else if (ev == XmlPullParser.END_TAG && xp.getName().equals("si") && cur != null) {
                    out.add(cur.toString());
                    cur = null;
                }
                ev = xp.next();
            }
        }
        return out;
    }

    private static List<String[]> rows(ZipFile zf, ZipEntry ws, List<String> shared) throws Exception {
        List<String[]> rows = new ArrayList<>();
        XmlPullParser xp = Xml.newPullParser();
        try (InputStream is = zf.getInputStream(ws)) {
            xp.setInput(is, "UTF-8");
            String[] cells = null;
            int col = -1;
            String type = null;
            int ev = xp.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String nm = xp.getName();
                    if (nm.equals("row")) {
                        cells = new String[16];
                    } else if (nm.equals("c")) {
                        col = colOf(xp.getAttributeValue(null, "r"));
                        type = xp.getAttributeValue(null, "t");
                    } else if (nm.equals("v")) {
                        String v = xp.nextText();
                        String val = "s".equals(type) ? idx(shared, v) : v;
                        put(cells, col, val);
                    } else if (nm.equals("t") && "inlineStr".equals(type)) {
                        put(cells, col, xp.nextText());
                    }
                } else if (ev == XmlPullParser.END_TAG && xp.getName().equals("row") && cells != null) {
                    rows.add(new String[]{nz(cells, 0), nz(cells, 1), nz(cells, 2)});
                    cells = null;
                }
                ev = xp.next();
            }
        }
        return rows;
    }

    private static void put(String[] cells, int col, String val) {
        if (cells != null && col >= 0 && col < cells.length) cells[col] = val;
    }

    private static String nz(String[] cells, int i) {
        return (cells != null && i < cells.length && cells[i] != null) ? cells[i].trim() : "";
    }

    private static String idx(List<String> shared, String v) {
        try {
            int i = Integer.parseInt(v.trim());
            if (i >= 0 && i < shared.size()) return shared.get(i);
        } catch (Exception ignored) {
        }
        return "";
    }

    /** "B3" -> 1 (0 dan boshlab ustun raqami). */
    private static int colOf(String ref) {
        if (ref == null) return -1;
        int c = 0;
        boolean any = false;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (ch >= 'A' && ch <= 'Z') { c = c * 26 + (ch - 'A' + 1); any = true; }
            else if (ch >= 'a' && ch <= 'z') { c = c * 26 + (ch - 'a' + 1); any = true; }
            else break;
        }
        return any ? c - 1 : -1;
    }
}
