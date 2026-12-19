package com.drivemate.app;

/** Category 9 (Q26, Q30): one line for a motorway exit or junction from what is tagged, e.g. "Exit 12 · M60 · Stockport". */
final class ExitSignText {
    private ExitSignText() {}

    static String line(String exitNumber, String roadNumbers, String signpost) {
        StringBuilder s = new StringBuilder();
        append(s, exitNumber == null || exitNumber.trim().isEmpty() ? "" : "Exit " + exitNumber.trim());
        append(s, roadNumbers);
        append(s, signpost);
        return s.toString();
    }

    private static void append(StringBuilder s, String part) {
        if (part == null || part.trim().isEmpty()) return;
        if (s.length() > 0) s.append(" · ");
        s.append(part.trim());
    }
}
