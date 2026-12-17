package com.drivemate.app;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the long-distance core's route file leaves out and spoken guidance needs: road names, numbers, lanes and limits
 * per way, and the signals and crossings used for arrival time. Written by lab/core/export.py beside the core.
 *
 * File (little endian): "DMWAYS01", 64 hex characters of the source map's SHA-256, counts (ways, nodes, tag sets), way
 * ids in order, each way's tag set, node ids in order, each node's tag set, where each tag set starts, then the tag
 * sets as JSON. Memory mapped, like the core.
 */
final class CoreWays {
    private final ByteBuffer file;
    private final int wayCount, nodeCount, setCount, wayIds, waySets, nodeIds, nodeSets, setStarts, blob;
    final String sourceSha;
    private final Map<Integer, JSONObject> parsed = new java.util.concurrent.ConcurrentHashMap<>();

    CoreWays(String path) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(path, "r"); FileChannel channel = f.getChannel()) {
            if (channel.size() < 84 || channel.size() > Integer.MAX_VALUE) throw new IOException("Road facts are incomplete");
            file = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()).order(ByteOrder.LITTLE_ENDIAN);
        }
        byte[] head = new byte[72];
        file.duplicate().get(head);
        if (!"DMWAYS01".equals(new String(head, 0, 8, StandardCharsets.US_ASCII))) throw new IOException("Unsupported road facts");
        sourceSha = new String(head, 8, 64, StandardCharsets.US_ASCII);
        wayCount = file.getInt(72);
        nodeCount = file.getInt(76);
        setCount = file.getInt(80);
        long at = 84;
        wayIds = (int) at; at += wayCount * 8L;
        waySets = (int) at; at += wayCount * 4L;
        nodeIds = (int) at; at += nodeCount * 8L;
        nodeSets = (int) at; at += nodeCount * 4L;
        setStarts = (int) at; at += (setCount + 1L) * 4;
        if (wayCount < 0 || nodeCount < 0 || setCount < 0 || at > file.capacity()) throw new IOException("Road facts are incomplete");
        blob = (int) at;
        if (blob + (long) file.getInt(setStarts + setCount * 4) != file.capacity()) throw new IOException("Road facts are incomplete");
    }

    private JSONObject find(long id, int ids, int sets, int count) throws IOException {
        int lo = 0, hi = count - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long k = file.getLong(ids + mid * 8);
            if (k < id) lo = mid + 1;
            else if (k > id) hi = mid - 1;
            else return set(file.getInt(sets + mid * 4));
        }
        return null;
    }

    private JSONObject set(int n) throws IOException {
        JSONObject known = parsed.get(n);
        if (known != null) return known;
        int from = file.getInt(setStarts + n * 4), to = file.getInt(setStarts + n * 4 + 4);
        byte[] text = new byte[to - from];
        ByteBuffer b = file.duplicate();
        b.position(blob + from);
        b.get(text);
        try {
            JSONObject tags = new JSONObject(new String(text, StandardCharsets.UTF_8));
            parsed.put(n, tags);
            return tags;
        } catch (JSONException bad) {
            throw new IOException("Road facts are damaged", bad);
        }
    }

    /** The way's tags; a way the file does not know is an error, never a road with no name. */
    JSONObject way(long id) throws IOException {
        JSONObject tags = find(id, wayIds, waySets, wayCount);
        if (tags == null) throw new IOException("Road facts do not match the routing core");
        return tags;
    }

    /** Tags of a signal or crossing node, or null. */
    JSONObject node(long id) throws IOException { return find(id, nodeIds, nodeSets, nodeCount); }
}
