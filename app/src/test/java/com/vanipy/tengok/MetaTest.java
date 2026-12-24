package com.vanipy.tengok;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MetaTest {

    @Test
    public void sha256BufferedMatchesKnownDigest() throws Exception {
        // sha256("hello") - pinning the digest catches digest wiring mistakes
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                Meta.sha256("hello".getBytes("UTF-8")));
    }

    @Test
    public void sha256BufferedMatchesStreamed() throws Exception {
        byte[] data = new byte[100000];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 31 + 7);
        Source s = new Source.BytesSource("fixture.bin", data);
        assertEquals(Meta.sha256(s), Meta.sha256(data));
    }

    @Test
    public void anAlgorithmThePlatformDoesNotHaveSaysUnavailable() throws Exception {
        assertEquals("unavailable", Meta.sha256(
                new java.io.ByteArrayInputStream(new byte[] {1, 2, 3}), new byte[8],
                "NOT-A-DIGEST"));
    }

    @Test
    public void humanSize_coversEveryUnitAndItsBoundary() {
        assertEquals("unknown size", Meta.humanSize(-1));
        assertEquals("0 B", Meta.humanSize(0));
        assertEquals("1023 B", Meta.humanSize(1023));
        assertEquals("1.0 KB", Meta.humanSize(1024));
        assertEquals("1024.0 KB", Meta.humanSize(1024L * 1024 - 1));
        assertEquals("1.0 MB", Meta.humanSize(1024L * 1024));
        assertEquals("1024.0 MB", Meta.humanSize(1024L * 1024 * 1024 - 1));
        assertEquals("1.00 GB", Meta.humanSize(1024L * 1024 * 1024));
        assertEquals("2.50 GB", Meta.humanSize((long) (2.5 * 1024 * 1024 * 1024)));
    }
}
