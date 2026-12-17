package com.drivemate.app;

import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * Turn bans that run through connecting roads, as whole paths of way ids: [from, via..., to]. A single junction cannot
 * say "only if you came from that road", so the search checks each ban against its own route history. A search state
 * that is part way along a banned path gets its own cost-table key, so a cheaper arrival by that path never hides a
 * dearer arrival that may still turn.
 */
final class ViaRules {
    /** Above every edge id, including ids lifted by {@link DmTileEngine#PART_SHIFT}. */
    private static final int KEY_SHIFT = 48;
    private final Map<Long, List<long[]>> banned = new HashMap<>();   // last via way -> paths
    private final Map<Long, List<Prefix>> partial = new HashMap<>();  // way reached -> part-way paths ending on it

    private static final class Prefix {
        final long[] path; final int last; final long tag;
        Prefix(long[] path, int last, long tag) { this.path = path; this.last = last; this.tag = tag; }
    }

    ViaRules(JSONArray rules) throws JSONException {
        if (rules == null) return;
        Map<String, Long> tags = new HashMap<>();
        for (int i = 0; i < rules.length(); i++) {
            JSONArray row = rules.getJSONArray(i);
            long[] path = new long[row.length()];
            for (int j = 0; j < path.length; j++) path[j] = row.getLong(j);
            if (path.length < 3) throw new JSONException("Turn path needs from, via and to");
            banned.computeIfAbsent(path[path.length - 2], k -> new ArrayList<>()).add(path);
            for (int last = 1; last <= path.length - 2; last++) {
                String same = Arrays.toString(Arrays.copyOf(path, last + 1));
                Long tag = tags.get(same);
                if (tag != null) continue;
                tags.put(same, tag = (long) tags.size() + 1);
                if (tag >= 1L << 15) throw new JSONException("Too many turn paths");
                partial.computeIfAbsent(path[last], k -> new ArrayList<>()).add(new Prefix(path, last, tag));
            }
        }
        // Longest first: the longest match says everything the shorter ones do.
        for (List<Prefix> list : partial.values()) list.sort((a, b) -> b.last - a.last);
    }

    /** True when moving from {@code s} onto {@code way} completes a banned path. */
    boolean forbids(DmTileEngine.State s, long way) {
        List<long[]> paths = banned.get(s.way);
        if (paths == null) return false;
        for (long[] path : paths) {
            if (path[path.length - 1] == way && follows(s, path, path.length - 2)) return true;
        }
        return false;
    }

    /** Cost-table key for arriving on {@code edge} of {@code way} from {@code parent}. */
    long key(long edge, long way, DmTileEngine.State parent) {
        List<Prefix> prefixes = partial.get(way);
        if (prefixes == null) return edge;
        DmTileEngine.State before = parent;
        while (before != null && before.way == way) before = before.parent;
        for (Prefix p : prefixes) {
            if (follows(before, p.path, p.last - 1)) return edge | p.tag << KEY_SHIFT;
        }
        return edge;
    }

    /** True when the roads travelled up to {@code s} end with path[0..last], in order. */
    private static boolean follows(DmTileEngine.State s, long[] path, int last) {
        for (int i = last; i >= 0; i--) {
            if (s == null || s.way != path[i]) return false;
            while (s != null && s.way == path[i]) s = s.parent;
        }
        return true;
    }
}
