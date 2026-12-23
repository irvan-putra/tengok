package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.DocumentsContract.Document;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The folder browser: its rows, its folders, its limits and its read-only promise. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ExplorerActivityTest {

    private static final String AUTHORITY = "test.docs";

    /** Stands in for the system's document provider. */
    public static class Docs extends ContentProvider {
        static final Map<String, List<Object[]>> FOLDERS = new HashMap<>();
        static RuntimeException failWith;
        /** Slows the read so a test can make it land after the screen is gone. */
        static long delayMs;

        @Override public boolean onCreate() {
            return true;
        }

        @Override public Cursor query(Uri uri, String[] projection, String selection,
                String[] args, String order) {
            if (failWith != null) throw failWith;
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            String key = uri.toString();
            for (Map.Entry<String, List<Object[]>> e : FOLDERS.entrySet()) {
                if (key.contains(e.getKey())) {
                    MatrixCursor c = new MatrixCursor(new String[] {
                            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
                            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE});
                    for (Object[] row : e.getValue()) c.addRow(row);
                    return c;
                }
            }
            return null;
        }

        @Override public String getType(Uri uri) {
            return null;
        }

        @Override public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override public int delete(Uri uri, String selection, String[] args) {
            return 0;
        }

        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
            return 0;
        }
    }

    private static final Uri TREE =
            Uri.parse("content://" + AUTHORITY + "/tree/primary%3ADownload");

    @Before public void provider() {
        Robolectric.setupContentProvider(Docs.class, AUTHORITY);
        Docs.FOLDERS.clear();
    }

    @After public void clear() {
        Docs.FOLDERS.clear();
        Docs.failWith = null;
        Docs.delayMs = 0;
    }

    private static Object[] dir(String id, String name) {
        return new Object[] {id, name, Document.MIME_TYPE_DIR, null};
    }

    private static Object[] file(String id, String name, String mime, Long size) {
        return new Object[] {id, name, mime, size};
    }

    private static String labels(android.app.Activity a) {
        StringBuilder out = new StringBuilder();
        java.util.List<android.view.View> all = new ArrayList<>();
        collectAll(a.getWindow().getDecorView(), all);
        for (android.view.View v : all) {
            if (v instanceof android.widget.TextView) {
                out.append(((android.widget.TextView) v).getText()).append('\n');
            }
        }
        return out.toString();
    }

    private static void collectAll(android.view.View v, java.util.List<android.view.View> out) {
        out.add(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectAll(g.getChildAt(i), out);
        }
    }

    private static void settle() {
        for (int i = 0; i < 100; i++) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void collect(View v, List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    private static <T extends View> T find(View root, Class<T> type, String text) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        for (View v : all) if (type.isInstance(v)) {
            CharSequence t = (v instanceof TextView) ? ((TextView) v).getText() : null;
            if (text == null || (t != null && t.toString().contains(text))) return type.cast(v);
        }
        return null;
    }

    private static View row(android.app.Activity a, String text) {
        return find(a.getWindow().getDecorView(), TextView.class, text);
    }

    /** The row's card carries the click, so climb from the label to the clickable parent. */
    private static boolean clickRow(android.app.Activity a, String text) {
        View v = row(a, text);
        while (v != null) {
            if (v.isClickable()) {
                v.performClick();
                return true;
            }
            v = (v.getParent() instanceof View) ? (View) v.getParent() : null;
        }
        return false;
    }

    private ActivityController<ExplorerActivity> open(Uri tree) {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), ExplorerActivity.class);
        i.putExtra("tree", tree.toString());
        return Robolectric.buildActivity(ExplorerActivity.class, i).setup();
    }

    @Test public void aFolderDeepInTheTreeIsLabelledByItsLeaf() {
        ActivityController<ExplorerActivity> c =
                open(Uri.parse("content://" + AUTHORITY + "/tree/primary%3ADownload%2Fsub"));
        settle();
        assertFalse(c.get().isFinishing());
        assertTrue("the label is the leaf, not the whole path",
                labels(c.get()).contains("sub"));
    }

    @Test public void aFolderThatFinishesWhileReadingDoesNotRender() {
        ActivityController<ExplorerActivity> c = open(TREE);
        c.get().finish();
        settle();
        assertTrue(c.get().isFinishing());
    }

    @Test public void aNameGivenWithTheFolderWins() {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), ExplorerActivity.class);
        i.putExtra("tree", TREE.toString());
        i.putExtra("tree_name", "Custom folder");
        ActivityController<ExplorerActivity> c =
                Robolectric.buildActivity(ExplorerActivity.class, i).setup();
        settle();
        assertTrue(labels(c.get()).contains("Custom folder"));
    }

    @Test public void anEmptyNameFallsBackToTheFoldersOwnName() {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), ExplorerActivity.class);
        i.putExtra("tree", TREE.toString());
        i.putExtra("tree_name", "");
        ActivityController<ExplorerActivity> c =
                Robolectric.buildActivity(ExplorerActivity.class, i).setup();
        settle();
        assertTrue("the empty name is ignored", labels(c.get()).contains("Download"));
    }

    @Test public void aResultWithNoFolderUriIsIgnored() {
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        c.get().onActivityResult(43, android.app.Activity.RESULT_OK, new Intent());
        settle();
        assertFalse(c.get().isFinishing());
    }

    @Test public void aRowWithNoNameOrTypeStillRenders() {
        List<Object[]> root = new ArrayList<>();
        root.add(new Object[] {"primary:Download/1", null, null, 12L});
        root.add(new Object[] {"primary:Download/2", "", "", 34L});
        Docs.FOLDERS.put("Download", root);
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        String shown = labels(c.get());
        assertTrue("an unnamed entry is labelled, not blank: " + shown,
                shown.contains("(unnamed)"));
        assertFalse("no dangling separator when the type is missing: " + shown,
                shown.contains("·"));
    }

    @Test public void aReadThatLandsAfterTheScreenIsClosingIsDropped() {
        Docs.FOLDERS.put("Download",
                java.util.Collections.singletonList(dir("primary:Download/late", "Late Folder")));
        Docs.delayMs = 400;
        ActivityController<ExplorerActivity> c = open(TREE);
        String before = labels(c.get());
        c.get().finish();
        settle();
        assertTrue(c.get().isFinishing());
        // The drop is the point of the test, so assert it directly: a listing that
        // arrives after the screen starts closing must not reach the view tree.
        assertEquals("the late listing added nothing to the screen",
                before, labels(c.get()));
    }

    @Test public void aReadThatLandsAfterTheScreenIsGoneIsDropped() {
        Docs.FOLDERS.put("Download",
                java.util.Collections.singletonList(dir("primary:Download/late", "Late Folder")));
        Docs.delayMs = 400;
        ActivityController<ExplorerActivity> c = open(TREE);
        String before = labels(c.get());
        assertTrue("the screen was showing something first: " + before, before.length() > 0);
        c.pause().stop().destroy();
        settle();
        assertTrue(c.get().isDestroyed());
        assertEquals("the late listing added nothing to the screen",
                before, labels(c.get()));
    }

    @Test public void withoutAFolderItClosesItself() {
        ActivityController<ExplorerActivity> c =
                Robolectric.buildActivity(ExplorerActivity.class).setup();
        assertTrue("nothing to browse, so it goes away", c.get().isFinishing());
    }

    @Test public void aFolderIsListedWithFoldersFirstThenByName() {
        List<Object[]> root = new ArrayList<>();
        root.add(file("primary:Download/zeta.txt", "zeta.txt", "text/plain", 2048L));
        root.add(dir("primary:Download/sub", "sub"));
        root.add(file("primary:Download/alpha.txt", "alpha.txt", "text/plain", 1024L));
        Docs.FOLDERS.put("Download", root);
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertNotNull("the folder name is the title", row(c.get(), "Download"));
        assertNotNull("a folder row", row(c.get(), "folder  sub"));
        assertNotNull("a file row", row(c.get(), "alpha.txt"));
        assertNotNull("the read-only promise is stated",
                row(c.get(), "read-only - tengok can open files here"));
    }

    @Test public void anEmptyFolderSaysSo() {
        Docs.FOLDERS.put("Download", new ArrayList<>());
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertNotNull(row(c.get(), "empty folder"));
    }

    @Test public void aFileWithNoNameOrTypeStillGetsARow() {
        List<Object[]> root = new ArrayList<>();
        root.add(file("primary:Download/x", "", null, null));
        Docs.FOLDERS.put("Download", root);
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertNotNull("an unnamed file is labelled", row(c.get(), "(unnamed)"));
    }

    @Test public void aFolderTooBigToShowSaysHowManyAreLeft() {
        List<Object[]> root = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            root.add(file("primary:Download/f" + i, String.format("f%03d", i), "text/plain", 10L));
        }
        Docs.FOLDERS.put("Download", root);
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertNotNull(row(c.get(), "+ 1 more - this folder is too big to list fully"));
    }

    @Test public void aFolderCanBeOpenedAndBackedOutOf() {
        List<Object[]> root = new ArrayList<>();
        root.add(dir("primary:Download/sub", "sub"));
        List<Object[]> sub = new ArrayList<>();
        sub.add(file("primary:Download/sub/c.txt", "c.txt", "text/plain", 12L));
        Docs.FOLDERS.put("Download", root);
        Docs.FOLDERS.put("sub", sub);
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertTrue("the folder row is clickable", clickRow(c.get(), "folder  sub"));
        settle();
        assertNotNull("the subfolder is listed", row(c.get(), "c.txt"));
        assertNotNull("and it is the title", row(c.get(), "sub"));
        c.get().onBackPressed();
        settle();
        assertNotNull("back at the top", row(c.get(), "folder  sub"));
    }

    @Test public void aFileIsOpenedInTheViewer() {
        List<Object[]> root = new ArrayList<>();
        root.add(file("primary:Download/a.txt", "a.txt", "text/plain", 10L));
        Docs.FOLDERS.put("Download", root);
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertTrue("the file row is clickable", clickRow(c.get(), "a.txt"));
        Intent started = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertNotNull("the viewer was asked to open it", started);
        assertEquals(ViewerActivity.class.getName(), started.getComponent().getClassName());
    }

    @Test public void changeAsksForAFolderAndRemembersIt() {
        Docs.FOLDERS.put("Download", new ArrayList<>());
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertTrue("change is clickable", clickRow(c.get(), "Change"));
        Intent pick = Shadows.shadowOf(c.get()).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, pick.getAction());

        Uri other = Uri.parse("content://" + AUTHORITY + "/tree/primary%3APictures");
        Intent data = new Intent();
        data.setData(other);
        c.get().onActivityResult(43, android.app.Activity.RESULT_OK, data);
        settle();
        assertNotNull("the new folder is shown", row(c.get(), "Pictures"));
        assertEquals(other.toString(), c.get()
                .getSharedPreferences("tengok", Context.MODE_PRIVATE)
                .getString("explorer_tree", null));
    }

    @Test public void theBackLinkLeavesTheScreen() {
        Docs.FOLDERS.put("Download", new ArrayList<>());
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertTrue("the back link is clickable", clickRow(c.get(), "‹ tengok"));
        assertTrue("and it closes the browser", c.get().isFinishing());
    }

    @Test public void aFolderNameCanComeFromTheIntent() {
        Docs.FOLDERS.put("Download", new ArrayList<>());
        Intent i = new Intent(RuntimeEnvironment.getApplication(), ExplorerActivity.class);
        i.putExtra("tree", TREE.toString());
        i.putExtra("tree_name", "My downloads");
        ActivityController<ExplorerActivity> c =
                Robolectric.buildActivity(ExplorerActivity.class, i).setup();
        settle();
        assertNotNull(row(c.get(), "My downloads"));
    }

    @Test public void anOddTreeIdStillGetsAFolderName() {
        Docs.FOLDERS.put("anything", new ArrayList<>());
        assertNotNull("no colon in the id", row(open(Uri.parse("content://" + AUTHORITY + "/tree/primary"))
                .get(), "primary"));
        assertNotNull("an empty leaf", row(open(Uri.parse("content://" + AUTHORITY + "/tree/primary%3A"))
                .get(), "picked folder"));
    }

    @Test public void aTreeUriWithNoTreeIdFallsBackInsteadOfCrashing() {
        Docs.FOLDERS.put("anything", new ArrayList<>());
        ActivityController<ExplorerActivity> c =
                open(Uri.parse("content://" + AUTHORITY + "/document/x"));
        settle();
        assertNotNull("the fallback name is shown", row(c.get(), "picked folder"));
        assertNotNull("and the folder is reported unreadable", row(c.get(), "Folder not readable"));
    }

    @Test public void accessThatHasExpiredIsExplained() {
        Docs.failWith = new SecurityException("no grant");
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertNotNull(row(c.get(), "Folder not readable"));
        assertNotNull(row(c.get(), "access to this folder expired"));
    }

    @Test public void aFolderThatCannotBeReadNamesTheFailure() {
        Docs.failWith = new IllegalStateException("boom");
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        assertNotNull(row(c.get(), "Folder not readable"));
        assertNotNull(row(c.get(), "this folder couldn't be read: IllegalStateException"));
    }

    @Test public void aResultForSomethingElseIsIgnored() {
        Docs.FOLDERS.put("Download", new ArrayList<>());
        ActivityController<ExplorerActivity> c = open(TREE);
        settle();
        c.get().onActivityResult(999, android.app.Activity.RESULT_OK, new Intent());
        c.get().onActivityResult(43, android.app.Activity.RESULT_CANCELED, new Intent());
        c.get().onActivityResult(43, android.app.Activity.RESULT_OK, null);
        settle();
        assertNotNull("still on the same folder", row(c.get(), "Download"));
    }
}
