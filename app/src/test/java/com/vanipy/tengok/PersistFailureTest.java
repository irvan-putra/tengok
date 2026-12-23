package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Android caps how many persisted tree grants an app may hold. When the budget
 * is full the grant call throws, and the app has to keep browsing on this
 * session's grant instead of crashing - and must not remember a folder whose
 * saved Uri would be dead on the next launch.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PersistFailureTest {

    private static final String TREE =
            "content://com.android.externalstorage.documents/tree/primary%3ADownload";

    /** A resolver whose grant budget is always full. */
    public static class FullBudget extends ContentResolver {
        public FullBudget(Context base) { super(base); }
        @Override public void takePersistableUriPermission(Uri uri, int modeFlags) {
            throw new SecurityException("grant budget full");
        }
    }

    private static Intent picked() {
        Intent data = new Intent();
        data.setData(Uri.parse(TREE));
        return data;
    }

    private static String diag() throws Exception {
        File f = new File(RuntimeEnvironment.getApplication().getFilesDir(), "diag.log");
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    public static class ExplorerWithFullBudget extends ExplorerActivity {
        @Override public ContentResolver getContentResolver() {
            return new FullBudget(this);
        }
    }

    public static class MainWithFullBudget extends MainActivity {
        @Override public ContentResolver getContentResolver() {
            return new FullBudget(this);
        }
    }

    private static String shownText(android.view.View v) {
        StringBuilder out = new StringBuilder();
        if (v instanceof android.widget.TextView) out.append(((android.widget.TextView) v).getText()).append('\n');
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) out.append(shownText(g.getChildAt(i)));
        }
        return out.toString();
    }

    @Test public void theExplorerKeepsBrowsingWithoutRememberingTheFolder() throws Exception {
        Intent launch = new Intent(RuntimeEnvironment.getApplication(), ExplorerActivity.class);
        launch.putExtra("tree", TREE);
        ExplorerActivity a = Robolectric.buildActivity(ExplorerWithFullBudget.class, launch)
                .setup().get();
        Thread.sleep(150);
        a.onActivityResult(43, android.app.Activity.RESULT_OK, picked());
        assertFalse("a folder it cannot remember is not saved",
                a.getSharedPreferences("tengok", Context.MODE_PRIVATE)
                        .contains("explorer_tree"));
        assertTrue("the failure is on the diagnostics log: " + diag(),
                diag().contains("ERR tree op=persist ex=java.lang.SecurityException"));
        assertFalse("the screen stays up instead of crashing out", a.isFinishing());
        assertTrue("the folder it picked is the one on screen",
                shownText(a.getWindow().getDecorView()).contains("Download"));
    }

    @Test public void mainStillOpensTheExplorerWithoutRememberingTheFolder() throws Exception {
        MainActivity a = Robolectric.buildActivity(MainWithFullBudget.class).setup().get();
        Shadows.shadowOf(a).getNextStartedActivity();
        a.onActivityResult(42, android.app.Activity.RESULT_OK, picked());
        Intent next = Shadows.shadowOf(a).getNextStartedActivity();
        assertNotNull("the picked folder still opens", next);
        assertEquals(ExplorerActivity.class.getName(), next.getComponent().getClassName());
        assertFalse(a.getSharedPreferences("tengok", Context.MODE_PRIVATE)
                .contains("explorer_tree"));
        assertTrue(diag().contains("ERR tree op=persist ex=java.lang.SecurityException"));
    }

    @Test public void aRecentThatCannotBeGrantedIsStillListed() {
        Context throwing = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public ContentResolver getContentResolver() {
                return new FullBudget(this);
            }
        };
        Recents.record(throwing, Uri.parse("content://com.android.providers.downloads.documents/document/9"),
                "note.txt");
        boolean listed = false;
        for (Recents.Entry e : Recents.list(throwing)) {
            if ("note.txt".equals(e.name)) listed = true;
        }
        assertTrue("a file whose grant could not be persisted is still in recents", listed);
    }
}
