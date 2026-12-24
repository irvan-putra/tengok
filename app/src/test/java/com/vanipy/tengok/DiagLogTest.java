package com.vanipy.tengok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DiagLogTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void appendAndReadRoundTrips() throws Exception {
        File f = new File(tmp.getRoot(), "diag.log");
        DiagLog.append(f, "11-22 33:44:55.000 VIEW kind=midi");
        DiagLog.append(f, "11-22 33:44:56.000 DETAILS-OK");
        String log = DiagLog.read(f);
        assertTrue(log.contains("VIEW kind=midi"));
        assertTrue(log.contains("DETAILS-OK"));
    }

    @Test
    public void trimKeepsNewestTailOnLineBoundary() throws Exception {
        File f = new File(tmp.getRoot(), "diag.log");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            sb.append("line-").append(i).append(" padding-padding-padding\n");
        }
        java.nio.file.Files.write(f.toPath(), sb.toString().getBytes("UTF-8"));
        DiagLog.trim(f);
        String log = DiagLog.read(f);
        assertTrue(log.length() <= 48 * 1024);
        assertFalse(log.contains("line-0 "));
        assertTrue(log.contains("line-1999"));
        assertTrue(log.startsWith("line-"));  // boundary: no half line
    }

    @Test
    public void trimLeavesSmallFilesUntouched() throws Exception {
        File f = new File(tmp.getRoot(), "diag.log");
        DiagLog.append(f, "one");
        DiagLog.trim(f);
        assertEquals("one\n", DiagLog.read(f));
    }

    @Test
    public void scrubRedactsWatchedDisplayNameKeepsMime() {
        DiagLog.watch("cantina2.mid");
        String out = DiagLog.scrub("java.io.IOException: cantina2.mid: open failed, declared=audio/midi");
        assertFalse(out.contains("cantina2.mid"));
        assertTrue(out.contains("<file>"));
        assertTrue(out.contains("audio/midi"));
        DiagLog.watch(null);
    }

    @Test
    public void scrubWithoutWatchStillSanitizesPaths() {
        DiagLog.watch(null);
        String out = DiagLog.scrub("open failed: /storage/emulated/0/Music/cantina2.mid, audio/midi");
        assertFalse(out.contains("cantina2.mid"));
        assertTrue(out.contains("audio/midi"));
    }

    @Test
    public void mime_normalizesValidAndRejectsFreeText() {
        assertEquals("audio/midi", DiagLog.mime("Audio/MIDI"));
        assertEquals("text/plain", DiagLog.mime("text/plain"));
        assertEquals("none", DiagLog.mime(null));
        assertEquals("<other>", DiagLog.mime("/secret"));
        assertEquals("<other>", DiagLog.mime("cantina2.mid"));
        assertEquals("<other>", DiagLog.mime("text/plain /sdcard/Download/secret.txt"));
    }

    @Test
    public void aLogThatIsADirectoryReadsAsEmptyAndSwallowsItsAppend() throws Exception {
        File f = new File(tmp.getRoot(), "blocked.log");
        assertTrue("a directory sits where the log should be", f.mkdirs());
        assertEquals("", DiagLog.read(f));
        DiagLog.append(f, "11-22 33:44:55.000 VIEW kind=midi");   // must not throw
        DiagLog.trim(f);                                          // nor this
        assertTrue(f.isDirectory());
    }

    @Test
    public void trimLeavesAMissingFileAlone() {
        File f = new File(tmp.getRoot(), "absent.log");
        DiagLog.trim(f);
        assertFalse(f.exists());
    }

    @Test
    public void trimKeepsTheTailEvenWhenItHoldsNoLineBreak() throws Exception {
        File f = new File(tmp.getRoot(), "oneline.log");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 60000; i++) big.append('x');   // one line, no newline at all
        DiagLog.append(f, big.toString());
        assertTrue("the file was trimmed to the cap", f.length() <= 48 * 1024);
        assertTrue("and it kept the end of the line", f.length() > 0);
    }

    @Test
    public void scrubWithoutAWatchedNameStillScrubsPaths() {
        DiagLog.watch(null);
        String out = DiagLog.scrub("open failed: /storage/emulated/0/Music/song.mid");
        assertFalse(out.contains("/storage/emulated"));
    }

    @Test
    public void aShortWatchedNameIsNotScrubbedEverywhere() {
        DiagLog.watch("ab");
        assertTrue(DiagLog.scrub("ab is not a file name here").contains("ab"));
        DiagLog.watch("cantina2.mid");
        assertFalse(DiagLog.scrub("open failed: cantina2.mid").contains("cantina2.mid"));
        DiagLog.watch(null);
    }

    @Test
    public void trimKeepsTheWindowWhenTheLogEndsMidLine() throws Exception {
        // a log copied off the phone or cut short: its last line has no terminator
        File f = new File(tmp.getRoot(), "unterminated.log");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 60000; i++) big.append('y');
        java.nio.file.Files.write(f.toPath(), big.toString().getBytes("UTF-8"));
        assertFalse("the file really has no line break", f.length() == 0);
        DiagLog.trim(f);
        assertTrue("the window survives", f.length() > 0);
        assertTrue("and it is the capped window", f.length() <= 48 * 1024);
    }

    @Test
    public void trimGivesUpQuietlyWhenTheLogCannotBeRead() throws Exception {
        File f = new File(tmp.getRoot(), "unreadable.log");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 60000; i++) big.append("line\n".charAt(i % 5));
        java.nio.file.Files.write(f.toPath(), big.toString().getBytes("UTF-8"));
        assertTrue("the file is over the cap", f.length() > 48 * 1024);
        assertTrue("and the test can take its read permission away", f.setReadable(false));
        try {
            DiagLog.trim(f);            // no throw, no change
            assertTrue(f.length() > 48 * 1024);
        } finally {
            f.setReadable(true);
        }
    }
}
