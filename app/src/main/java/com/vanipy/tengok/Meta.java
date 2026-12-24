package com.vanipy.tengok;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** File facts for the details sheet. Hash streams the file once, in chunks. */
public final class Meta {
    private Meta() {
    }

    public static String sha256(Source source) throws IOException {
        byte[] buf = new byte[8192];
        try (InputStream in = source.open()) {
            return sha256(in, buf);
        }
    }

    /** Hash bytes already in memory - no second provider read needed. */
    public static String sha256(byte[] data) throws IOException {
        return sha256(new java.io.ByteArrayInputStream(data), new byte[8192]);
    }

    private static String sha256(InputStream in, byte[] buf) throws IOException {
        return sha256(in, buf, "SHA-256");
    }

    /**
     * The digest algorithm is a parameter so the "no such algorithm" answer is
     * a path a test can drive. Production always asks for SHA-256, which every
     * JVM has; the fallback used to be a catch no test could ever reach.
     */
    static String sha256(InputStream in, byte[] buf, String algorithm) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            return "unavailable";
        }
        int r;
        while ((r = in.read(buf)) >= 0) md.update(buf, 0, r);
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        return sb.toString();
    }

    public static String humanSize(long size) {
        if (size < 0) return "unknown size";
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", size / 1024.0);
        if (size < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", size / 1048576.0);
        return String.format(Locale.ROOT, "%.2f GB", size / 1073741824.0);
    }
}
