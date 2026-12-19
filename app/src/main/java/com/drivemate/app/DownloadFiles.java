package com.drivemate.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * File steps shared by every download (routing core, regional routing packs, the full-UK visual map): SHA-256 checks,
 * writing a small file so a crash never leaves half of it, and removing a staged folder. One copy here instead of one
 * per downloader, so a fix to how files are checked or saved applies to all of them.
 */
final class DownloadFiles {
    private DownloadFiles() {}

    static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    /** Lower-case hex, two digits per byte. */
    static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) s.append(String.format(Locale.ROOT, "%02x", b & 255));
        return s.toString();
    }

    static String sha256(byte[] data) { return hex(sha256().digest(data)); }

    /** SHA-256 of a whole file, read in 1 MB blocks. */
    static String sha256(File file) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = new FileInputStream(file)) {
            byte[] block = new byte[1 << 20];
            for (int n; (n = in.read(block)) > 0; ) digest.update(block, 0, n);
        }
        return hex(digest.digest());
    }

    /** True when the file's SHA-256 is {@code expected} (lower-case hex). */
    static boolean matches(File file, String expected) throws IOException { return sha256(file).equals(expected); }

    /** Writes {@code data} to a side file, syncs it to storage, then renames it over {@code file}. */
    static void writeDurably(File file, byte[] data, String failure) throws IOException {
        File next = new File(file.getPath() + ".new");
        try (FileOutputStream out = new FileOutputStream(next)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!next.renameTo(file)) throw new IOException(failure);
    }

    /** Deletes a file or a folder and everything in it; best effort. */
    static void removeTree(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File child : children) removeTree(child);
        f.delete();
    }
}
