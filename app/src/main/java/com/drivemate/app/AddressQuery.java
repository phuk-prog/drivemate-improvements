package com.drivemate.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Word-based matching for offline place and address search (Phase 3.4). A query is split into words that can be in any
 * order ("bradgate 34" finds "34 Bradgate Road, LE7 7AA"), road abbreviations match their full word ("rd" finds "Road"),
 * and every query word must start a word of the row. A number is matched as a whole word unless it is still being
 * typed (the last word). Pure Java so the rules can be unit tested.
 */
final class AddressQuery {
    private static final Map<String, String[]> ALTERNATIVES = new HashMap<>();
    static {
        String[][] pairs = {{"rd", "road"}, {"st", "street", "saint"}, {"ave", "avenue"}, {"av", "avenue"}, {"ln", "lane"}, {"dr", "drive"},
            {"cl", "close"}, {"ct", "court"}, {"pl", "place"}, {"sq", "square"}, {"cres", "crescent"}, {"gdns", "gardens"}, {"grn", "green"},
            {"pk", "park"}, {"ter", "terrace"}, {"wy", "way"}, {"mt", "mount"}, {"nth", "north"}, {"sth", "south"}, {"cres", "crescent"}};
        for (String[] p : pairs) ALTERNATIVES.put(p[0], p);
    }

    /** Each query word with the spellings that count as a match for it. */
    final List<String[]> words = new ArrayList<>();
    final boolean[] isNumber;
    final String raw;

    private AddressQuery(String raw, List<String> tokens) {
        this.raw = raw;
        isNumber = new boolean[tokens.size()];
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            isNumber[i] = t.matches("\\d+[a-z]?");
            String[] alt = ALTERNATIVES.get(t);
            words.add(alt != null && !isNumber[i] ? alt : new String[]{t});
        }
    }

    private AddressQuery(AddressQuery base, List<String[]> expanded) {
        raw = base.raw; isNumber = base.isNumber; words.addAll(expanded);
    }

    /** Edit distance allowed for a typed word: none for short words, 1 for 4 to 8 letters, 2 for longer ones. */
    static int editLimit(int length) { return length < 4 ? 0 : length < 9 ? 1 : 2; }

    /** True when a and b differ by at most d single-letter edits (insert, delete, replace, or swap of two neighbours). */
    static boolean within(String a, String b, int d) {
        int n = a.length(), m = b.length();
        if (Math.abs(n - m) > d) return false;
        int[] two = new int[m + 1], prev = new int[m + 1], cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i; int best = cur[0];
            for (int j = 1; j <= m; j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + c);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) v = Math.min(v, two[j - 2] + 1);
                cur[j] = v; if (v < best) best = v;
            }
            if (best > d) return false;
            int[] t = two; two = prev; prev = cur; cur = t;
        }
        return prev[m] <= d;
    }

    /** The same query with each word of 4+ letters also matching mapped words within a small edit distance (the last word may be half typed). */
    AddressQuery fuzzy(Iterable<String> vocabulary) {
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            String[] base = words.get(i); String t = base[0]; int d = isNumber[i] ? 0 : editLimit(t.length());
            if (d == 0) { out.add(base); continue; }
            boolean last = i == words.size() - 1; java.util.LinkedHashSet<String> alt = new java.util.LinkedHashSet<>(Arrays.asList(base));
            for (String w : vocabulary) {
                if (alt.size() > 60) break;
                if (within(t, w, d) || (last && w.length() > t.length() && within(t, w.substring(0, t.length()), d))) alt.add(w);
            }
            out.add(alt.toArray(new String[0]));
        }
        return new AddressQuery(this, out);
    }

    /** Lower-case letters and digits only; everything else separates words. */
    static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        StringBuilder w = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toLowerCase(text.charAt(i));
            if (Character.isLetterOrDigit(c)) w.append(c);
            else if (c == '\'' || c == '’') continue;   // "St John's" -> "st johns"
            else if (w.length() > 0) { out.add(w.toString()); w.setLength(0); }
        }
        if (w.length() > 0) out.add(w.toString());
        return out;
    }

    static AddressQuery parse(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return new AddressQuery(q, split(q));
    }

    boolean empty() { return words.isEmpty(); }

    /** The longest word is the most selective one to look up first. */
    int anchor() {
        int best = 0;
        for (int i = 1; i < words.size(); i++) if (words.get(i)[0].length() > words.get(best)[0].length()) best = i;
        return best;
    }

    /** True when every query word starts some word of the row (a finished number must equal the word). */
    boolean matches(List<String> rowWords) {
        for (int i = 0; i < words.size(); i++) {
            boolean last = i == words.size() - 1, found = false;
            for (String alt : words.get(i)) {
                for (String w : rowWords) {
                    if (isNumber[i] && !last ? w.equals(alt) : w.startsWith(alt)) { found = true; break; }
                }
                if (found) break;
            }
            if (!found) return false;
        }
        return true;
    }

    /** 0 best: the row starts with the typed text; 1 the words are in the typed order; 2 any order. */
    int tier(String rowLower, List<String> rowWords) {
        if (rowLower.startsWith(raw)) return 0;
        int at = 0;
        for (int i = 0; i < words.size(); i++) {
            boolean hit = false;
            for (int j = at; j < rowWords.size() && !hit; j++) {
                for (String alt : words.get(i)) if (rowWords.get(j).startsWith(alt)) { hit = true; at = j + 1; break; }
            }
            if (!hit) return 2;
        }
        return 1;
    }
}
