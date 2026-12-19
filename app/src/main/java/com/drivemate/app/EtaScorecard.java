package com.drivemate.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Comparison item 4.3: how close our own time estimates were on this phone's finished trips. */
final class EtaScorecard {
    private EtaScorecard() {}

    static String summary(List<String> lines) {
        List<Double> errors = new ArrayList<>();
        List<Double> minutes = new ArrayList<>();
        for (String l : lines) {
            double pct = number(l, "\"error_pct\":"), p = number(l, "\"predicted_s\":"), a = number(l, "\"actual_s\":");
            if (Double.isNaN(pct) || Double.isNaN(p) || Double.isNaN(a)) continue;
            errors.add(pct); minutes.add(Math.abs(a - p) / 60.0);
        }
        if (errors.size() < 3) return "Not enough finished trips yet to score our time estimates (" + errors.size() + " of 3).";
        int within = 0;
        for (double m : minutes) if (m <= 2.0) within++;
        double median = EtaAccuracy.percentile(errors, 50), p90 = EtaAccuracy.percentile(errors, 90);
        return String.format(Locale.ROOT, "Our estimates on your %d trips: %d within 2 min. Typical error %.0f%%, 9 in 10 within %.0f%%.",
                errors.size(), within, median, p90);
    }

    private static double number(String line, String key) {
        int i = line.indexOf(key);
        if (i < 0) return Double.NaN;
        i += key.length();
        int j = i;
        while (j < line.length() && "-0123456789.".indexOf(line.charAt(j)) >= 0) j++;
        try { return Double.parseDouble(line.substring(i, j)); } catch (NumberFormatException e) { return Double.NaN; }
    }
}
