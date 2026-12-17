package com.drivemate.app;

import java.util.ArrayList;
import java.util.List;

/** Category 4 (Q14): the full list of directions ahead, one row per step, built from the route's instructions. */
final class DirectionSteps {
    private DirectionSteps() {}

    static final class Row {
        final int index;
        final String glyph, text, road, distance;
        final double offsetMetres;
        Row(int index, String glyph, String text, String road, String distance, double offsetMetres) {
            this.index = index; this.glyph = glyph; this.text = text; this.road = road; this.distance = distance; this.offsetMetres = offsetMetres;
        }
        /** One line for a list: arrow, distance from here, what to do. */
        String line() { return glyph + "  " + distance + "  " + text + (road.isEmpty() ? "" : "  · " + road); }
    }

    /** Steps still ahead of {@code alongMetres}; distance is from the current position. */
    static List<Row> ahead(List<TomTomApi.Instruction> steps, double alongMetres, boolean metric) {
        List<Row> out = new ArrayList<>();
        if (steps == null) return out;
        for (int i = 0; i < steps.size(); i++) {
            TomTomApi.Instruction s = steps.get(i);
            if (s == null || s.routeOffsetMetres < alongMetres - 1) continue;
            String glyph = JunctionIntelligence.glyph(s, JunctionIntelligence.classify(s.maneuver, s.junctionType));
            String text = s.message == null ? "" : s.message.trim();
            String road = s.street == null ? "" : s.street.trim();
            if (s.highwayExit != null && !s.highwayExit.trim().isEmpty()) road = ExitSignText.line(s.highwayExit, s.roadNumbers, s.signpost);
            out.add(new Row(i, glyph, text, road, NavigationUnits.turnDistance(Math.max(0, s.routeOffsetMetres - alongMetres), metric), s.routeOffsetMetres));
        }
        return out;
    }
}
