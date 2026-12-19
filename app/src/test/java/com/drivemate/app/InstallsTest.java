package com.drivemate.app;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

public class InstallsTest {
    @Test public void secondInstallOfTheSameItemIsRefused() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), finish = new CountDownLatch(1);
        Thread first = new Thread(() -> {
            try { Installs.exclusive("region:test-a", "Area A", () -> { inside.countDown(); finish.await(); }); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        first.start();
        inside.await();
        assertTrue(Installs.busy("region:test-a"));
        AtomicReference<Exception> second = new AtomicReference<>();
        Thread other = new Thread(() -> {
            try { Installs.exclusive("region:test-a", "Area A", () -> fail("must not run")); } catch (Exception e) { second.set(e); }
        });
        other.start(); other.join();
        assertTrue(second.get() instanceof IOException);
        assertEquals("Area A is already downloading", second.get().getMessage());
        // A different item is not held up.
        boolean[] ran = {false};
        Installs.exclusive("region:test-b", "Area B", () -> ran[0] = true);
        assertTrue(ran[0]);
        finish.countDown(); first.join();
        assertFalse(Installs.busy("region:test-a"));
    }

    @Test public void theSameThreadMayComeBackIn() throws Exception {
        boolean[] inner = {false};
        Installs.exclusive("area:test-c", "C", () -> Installs.exclusive("area:test-c", "C", () -> inner[0] = true));
        assertTrue(inner[0]);
    }

    @Test public void aFailedInstallLetsGoOfTheItem() {
        try { Installs.exclusive("routes-test", "Routes", () -> { throw new IOException("network"); }); fail(); }
        catch (IOException expected) { assertEquals("network", expected.getMessage()); }
        assertFalse(Installs.busy("routes-test"));
    }
}
