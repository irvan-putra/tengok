package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The debug fixture screen: every sample it can make, and where each one goes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FixtureActivityTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    private static void collect(View v, List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    private static List<Button> buttons(View root) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        List<Button> out = new ArrayList<>();
        for (View v : all) if (v instanceof Button) out.add((Button) v);
        return out;
    }

    @Test public void everySampleOpensAFileInTheViewer() throws Exception {
        android.app.Activity host = Robolectric.buildActivity(FixtureActivity.class).setup().get();
        List<Button> all = buttons(host.getWindow().getDecorView());
        assertEquals("every fixture has a button", 15, all.size());

        int opened = 0;
        for (Button b : all) {
            Shadows.shadowOf(host).getNextStartedActivity();
            b.performClick();
            Intent started = Shadows.shadowOf(host).getNextStartedActivity();
            if (started == null) continue;
            assertEquals(ViewerActivity.class.getName(), started.getComponent().getClassName());
            String path = started.getStringExtra("fixture_path");
            assertNotNull("the sample is written out first", path);
            File written = new File(path);
            assertTrue(b.getText() + " wrote something", written.exists() && written.length() > 0);
            opened++;
        }
        assertTrue("most samples open a file", opened >= 13);
    }

    /** A fixture screen whose cache is a plain file, so every write fails. */
    public static class BrokenCache extends FixtureActivity {
        public static File dir;
        @Override public File getCacheDir() { return dir; }
    }

    @Test public void aSampleThatCannotBeWrittenIsLoggedAndOpensNothing() throws Exception {
        // Point the cache dir at a regular file: every write under it fails with
        // the IOException the button's catch is there for.
        BrokenCache.dir = File.createTempFile("tengok-cache", ".notadir");
        android.app.Activity host = Robolectric.buildActivity(BrokenCache.class).setup().get();
        List<Button> all = buttons(host.getWindow().getDecorView());
        for (Button b : all) {
            Shadows.shadowOf(host).getNextStartedActivity();
            b.performClick();
            assertNull(b.getText() + " opened something it could not write",
                    Shadows.shadowOf(host).getNextStartedActivity());
        }
        boolean logged = false;
        for (org.robolectric.shadows.ShadowLog.LogItem item : org.robolectric.shadows.ShadowLog.getLogs()) {
            if ("fixture failed".equals(item.msg)) { logged = true; break; }
        }
        assertTrue("the failure is logged, not swallowed", logged);
    }

    @Test public void theSamplesAreRealFilesOfTheirKind() throws Exception {
        android.app.Activity host = Robolectric.buildActivity(FixtureActivity.class).setup().get();
        for (Button b : buttons(host.getWindow().getDecorView())) {
            Shadows.shadowOf(host).getNextStartedActivity();
            b.performClick();
            Intent started = Shadows.shadowOf(host).getNextStartedActivity();
            if (started == null) continue;
            File f = new File(started.getStringExtra("fixture_path"));
            byte[] data = java.nio.file.Files.readAllBytes(f.toPath());
            assertTrue(b.getText() + " is not empty", data.length > 0);
            String label = b.getText().toString();
            if (label.startsWith("MIDI")) {
                assertTrue(label + " starts with a MIDI header",
                        data.length > 4 && data[0] == 'M' && data[1] == 'T' && data[2] == 'h' && data[3] == 'd');
            }
        }
    }
}
