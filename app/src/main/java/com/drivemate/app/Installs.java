package com.drivemate.app;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The one gate every install of offline data goes through, whoever starts it (a button, the automatic downloads, the
 * routing-area preparation, a background update). One lock per item, held for the whole install on the thread doing
 * it: a second install of the same item stops with "already downloading" instead of writing the same files at once.
 * The lock allows the same thread in again (preparing an area installs it).
 */
final class Installs {
    static final String ROUTES = "routes", FULL_UK_MAP = "full-uk-map";

    private static final Map<String, ReentrantLock> LOCKS = new HashMap<>();

    private Installs() {}

    static String mapArea(String id) { return "area:" + id; }
    static String region(String id) { return "region:" + id; }

    private static synchronized ReentrantLock lock(String key) {
        return LOCKS.computeIfAbsent(key, k -> new ReentrantLock());
    }

    /** True while some install of this item is running. */
    static boolean busy(String key) { return lock(key).isLocked(); }

    interface Body<E extends Exception> { void run() throws E; }

    /** Runs the install holding its item's lock, or throws if another install of the item is running. */
    static <E extends Exception> void exclusive(String key, String name, Body<E> body) throws E, IOException {
        ReentrantLock l = lock(key);
        if (!l.tryLock()) throw new IOException(name + " is already downloading");
        try { body.run(); } finally { l.unlock(); }
    }
}
