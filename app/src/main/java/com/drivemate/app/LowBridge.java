package com.drivemate.app;

import java.util.Locale;

/** Comparison item 3.4: warns when a mapped height limit is lower than the driver's vehicle. Only what is tagged is reported. */
final class LowBridge {
    private LowBridge() {}

    /** Vehicle height in metres; 0 means off. */
    static volatile double vehicleHeightM = 0;

    /** Parses an OSM maxheight value in metres ("3.5", "3.5 m") or feet and inches (11'6"); NaN if unreadable. */
    static double parseMetres(String v) {
        if (v == null) return Double.NaN;
        String s = v.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.equals("default") || s.equals("none") || s.equals("below_default")) return Double.NaN;
        try {
            int q = s.indexOf('\'');
            if (q > 0) {
                double ft = Double.parseDouble(s.substring(0, q).trim());
                String rest = s.substring(q + 1).replace("\"", "").trim();
                double in = rest.isEmpty() ? 0 : Double.parseDouble(rest);
                return (ft * 12 + in) * 0.0254;
            }
            return Double.parseDouble(s.replace("m", "").trim());
        } catch (NumberFormatException e) { return Double.NaN; }
    }

    /** Warning text, or empty when the vehicle fits, is not set, or nothing readable is tagged. */
    static String label(String maxheight) {
        double limit = parseMetres(maxheight);
        if (vehicleHeightM <= 0 || Double.isNaN(limit) || limit <= 0 || limit >= vehicleHeightM + 0.1) return "";
        return String.format(Locale.ROOT, "Low bridge %.1f m (your vehicle %.1f m)", limit, vehicleHeightM);
    }
}
