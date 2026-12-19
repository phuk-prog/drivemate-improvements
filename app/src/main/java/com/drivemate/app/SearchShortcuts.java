package com.drivemate.app;

import java.util.Locale;

/** Category 10: words that mean a kind of place, and a gentle typo check for place names. */
final class SearchShortcuts {
    private SearchShortcuts() {}

    /** The kind of place a short query asks for ("petrol near me" -> "fuel"), or empty when it is a normal search. */
    static String category(String query) {
        if (query == null) return "";
        String q = query.toLowerCase(Locale.UK).trim();
        if (q.matches("(petrol|fuel|gas)( station)?s?( near me)?")) return "fuel";
        if (q.matches("(car ?park|parking)s?( near me)?")) return "parking";
        if (q.matches("(garage|car repair|mechanic)s?( near me)?")) return "repair";
        if (q.matches("(ev charg(er|ing)|charge ?point)s?( near me)?")) return "charging";
        return "";
    }

    /** True when two words differ by one letter added, dropped, changed or two neighbours swapped. Words under 5 letters must match exactly. */
    static boolean closeSpelling(String a, String b) {
        if (a == null || b == null) return false;
        a = a.toLowerCase(Locale.UK); b = b.toLowerCase(Locale.UK);
        if (a.equals(b)) return true;
        if (Math.min(a.length(), b.length()) < 5 || Math.abs(a.length() - b.length()) > 1) return false;
        int i = 0;
        while (i < a.length() && i < b.length() && a.charAt(i) == b.charAt(i)) i++;
        if (a.length() == b.length()) {
            if (a.substring(i + 1).equals(b.substring(i + 1))) return true;
            return i + 1 < a.length() && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i) && a.substring(i + 2).equals(b.substring(i + 2));
        }
        String longer = a.length() > b.length() ? a : b, shorter = a.length() > b.length() ? b : a;
        return longer.substring(i + 1).equals(shorter.substring(i));
    }
}
