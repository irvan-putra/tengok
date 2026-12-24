package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

/** The crash handler itself: what it writes, what it shares, and what it keeps back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CrashLogInstallTest {

    private final Context ctx = RuntimeEnvironment.getApplication();
    private Thread.UncaughtExceptionHandler before;

    @After public void restore() {
        Thread.setDefaultUncaughtExceptionHandler(before);
        CrashLog.clear(ctx);
    }

    private String crashFile() throws Exception {
        File f = CrashLog.file(ctx);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    private String diag() throws Exception {
        File f = new File(ctx.getFilesDir(), "diag.log");
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    @Test public void anUncaughtCrashIsWrittenDownAndPassedOn() throws Exception {
        final AtomicInteger passedOn = new AtomicInteger();
        before = (t, e) -> passedOn.incrementAndGet();
        Thread.setDefaultUncaughtExceptionHandler(before);
        CrashLog.install(ctx);

        Thread thread = new Thread("worker-1");
        IllegalStateException boom = new IllegalStateException("boom");
        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(thread, boom);

        String written = crashFile();
        assertTrue("the report says what it is: " + written, written.startsWith("tengok crash report"));
        assertTrue("the thread is named", written.contains("thread worker-1"));
        assertTrue("the class is there", written.contains("IllegalStateException"));
        assertTrue("the failure is on the diagnostics log: " + diag(),
                diag().contains("CRASH java.lang.IllegalStateException op=uncaught"));
        assertEquals("the previous handler still runs", 1, passedOn.get());
    }

    @Test public void aCrashWithNoHandlerBeforeItStillRecords() throws Exception {
        Thread.setDefaultUncaughtExceptionHandler(null);
        CrashLog.install(ctx);
        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(
                new Thread("worker-2"), new RuntimeException("no one else is listening"));
        assertTrue(crashFile().contains("RuntimeException"));
    }

    @Test public void nothingToShareIsAnEmptyReport() {
        assertEquals("", CrashLog.shareableReport(ctx));
    }

    @Test public void sharingKeepsClassesAndOwnFramesAndDropsTheRest() {
        StringBuilder crash = new StringBuilder("tengok crash report\n");
        crash.append("java.lang.IllegalStateException: secret message\n");
        for (int i = 0; i < 20; i++) {
            crash.append("\tat com.vanipy.tengok.Main.a(Main.java:").append(i).append(")\n");
        }
        crash.append("\tat com.android.internal.Policy.zzz(Policy.java:1)\n");
        crash.append("\t... 12 more\n");
        crash.append("Suppressed: java.io.IOException: also secret\n");
        crash.append("\tat com.other.Thing.b(Thing.java:2)\n");
        crash.append("Caused by: java.lang.Error: root secret\n");
        crash.append("weird class name: cannot be read\n");
        String out = CrashLog.shareable(crash.toString());
        assertFalse("the message is not shared", out.contains("secret message"));
        assertFalse("other apps' frames are not shared", out.contains("com.android.internal"));
        assertTrue("the exception class is shared", out.contains("IllegalStateException"));
        assertTrue("suppressed classes are shared", out.contains("Suppressed: java.io.IOException"));
        assertTrue("the cause class is shared", out.contains("Caused by: java.lang.Error"));
        assertTrue("an unreadable headline is named as such",
                out.contains("(exception class unreadable)"));
        int frames = out.split("at com\\.vanipy\\.tengok\\.").length - 1;
        assertEquals("at most twelve of our own frames", 12, frames);
        assertTrue("the tail says the rest stays on the phone",
                out.endsWith("(full trace stays on this phone)"));
    }

    @Test public void anEmptyCrashFileReadsAsNothing() throws Exception {
        File f = CrashLog.file(ctx);
        Files.write(f.toPath(), new byte[0]);
        assertNull("an empty file is not a report", CrashLog.read(ctx));
    }

    @Test
    public void aCrashFileThatCannotBeReadReadsAsNull() {
        File f = new File(ctx.getFilesDir(), "last-crash.txt");
        f.delete();
        assertTrue("a directory sits where the crash file should be", f.mkdirs());
        try {
            assertNull(CrashLog.read(ctx));
            assertEquals("", CrashLog.shareableReport(ctx));
        } finally {
            f.delete();
        }
    }

    @Test public void aCrashThatCannotBeWrittenDownIsStillPassedOn() throws Exception {
        final AtomicInteger passedOn = new AtomicInteger();
        before = (t, e) -> passedOn.incrementAndGet();
        Thread.setDefaultUncaughtExceptionHandler(before);
        CrashLog.install(ctx);
        File f = CrashLog.file(ctx);
        f.delete();
        assertTrue("a directory sits where the crash file should be", f.mkdirs());
        try {
            Thread.getDefaultUncaughtExceptionHandler().uncaughtException(
                    new Thread("worker-3"), new IllegalStateException("boom"));
        } finally {
            f.delete();
        }
        assertEquals("the previous handler still runs when the write fails", 1, passedOn.get());
    }
}
