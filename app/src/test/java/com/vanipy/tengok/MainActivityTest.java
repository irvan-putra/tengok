package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The home screen: what it offers, where each button goes, recents, and the crash card. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    @Before public void clean() {
        CrashLog.clear(ctx);
        for (Recents.Entry e : Recents.list(ctx)) Recents.remove(ctx, e.uri);
        ctx.getSharedPreferences("tengok", Context.MODE_PRIVATE).edit().clear().commit();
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

    private static boolean click(View root, String text) {
        View v = find(root, TextView.class, text);
        while (v != null) {
            if (v.isClickable()) {
                v.performClick();
                return true;
            }
            v = (v.getParent() instanceof View) ? (View) v.getParent() : null;
        }
        return false;
    }

    private View screen(Activity a) {
        return a.getWindow().getDecorView();
    }

    private ActivityController<MainActivity> home() {
        return Robolectric.buildActivity(MainActivity.class).setup();
    }

    @Test public void theHomeScreenOffersItsThreeWaysIn() {
        ActivityController<MainActivity> c = home();
        assertNotNull(find(screen(c.get()), TextView.class, "peek into any file"));
        assertNotNull(find(screen(c.get()), TextView.class, "Open a file"));
        assertNotNull(find(screen(c.get()), TextView.class, "Browse a folder"));
        assertNotNull(find(screen(c.get()), TextView.class,
                "Offline. No accounts. No permissions."));
    }

    @Test public void openAFileAsksTheSystemPicker() {
        ActivityController<MainActivity> c = home();
        assertTrue(click(screen(c.get()), "Open a file"));
        Intent pick = Shadows.shadowOf(c.get()).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, pick.getAction());
        assertEquals("*/*", pick.getType());
    }

    @Test public void browseAsksForAFolderWhenNoneIsRemembered() {
        ActivityController<MainActivity> c = home();
        assertTrue(click(screen(c.get()), "Browse a folder"));
        Intent pick = Shadows.shadowOf(c.get()).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, pick.getAction());
    }

    @Test public void browseGoesStraightToTheFolderWhenOneIsRemembered() {
        ctx.getSharedPreferences("tengok", Context.MODE_PRIVATE).edit()
                .putString("explorer_tree", "content://test.docs/tree/primary%3ADownload").commit();
        ActivityController<MainActivity> c = home();
        assertTrue(click(screen(c.get()), "Browse a folder"));
        Intent started = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertEquals(ExplorerActivity.class.getName(), started.getComponent().getClassName());
    }

    @Test public void aPickedFileOpensInTheViewer() {
        ActivityController<MainActivity> c = home();
        Intent data = new Intent();
        data.setDataAndType(Uri.parse("content://test.docs/document/a"), "text/plain");
        c.get().onActivityResult(41, Activity.RESULT_OK, data);
        assertFalse("the home screen stays", c.get().isFinishing());
    }

    @Test public void aPickerThatComesBackEmptySaysSo() {
        ActivityController<MainActivity> c = home();
        c.get().onActivityResult(41, Activity.RESULT_CANCELED, null);
        assertEquals("No file chosen", ShadowToast.getTextOfLatestToast());
    }

    @Test public void aPickedFolderIsRememberedAndOpened() {
        ActivityController<MainActivity> c = home();
        Uri tree = Uri.parse("content://test.docs/tree/primary%3APictures");
        Intent data = new Intent();
        data.setData(tree);
        c.get().onActivityResult(42, Activity.RESULT_OK, data);
        assertEquals(tree.toString(), ctx.getSharedPreferences("tengok", Context.MODE_PRIVATE)
                .getString("explorer_tree", null));
        Intent started = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertEquals(ExplorerActivity.class.getName(), started.getComponent().getClassName());
    }

    @Test public void aResultForSomethingElseDoesNothing() {
        ActivityController<MainActivity> c = home();
        c.get().onActivityResult(999, Activity.RESULT_OK, new Intent());
        c.get().onActivityResult(42, Activity.RESULT_CANCELED, null);
        assertNull(Shadows.shadowOf(c.get()).getNextStartedActivity());
    }

    @Test public void theAboutScreenListsWhatOpensAndGoesBack() {
        ActivityController<MainActivity> c = home();
        assertTrue(click(screen(c.get()), "What tengok can open"));
        assertNotNull(find(screen(c.get()), TextView.class, "MIDI music"));
        assertNotNull(find(screen(c.get()), TextView.class, "Share diagnostics"));
        assertTrue(click(screen(c.get()), "Back"));
        assertNotNull(find(screen(c.get()), TextView.class, "Open a file"));
    }

    @Test public void backFromAboutReturnsHomeRatherThanLeaving() {
        ActivityController<MainActivity> c = home();
        assertTrue(click(screen(c.get()), "What tengok can open"));
        c.get().onBackPressed();
        assertNotNull(find(screen(c.get()), TextView.class, "Open a file"));
        assertFalse(c.get().isFinishing());
    }

    @Test public void sharingDiagnosticsOpensTheChooser() {
        ActivityController<MainActivity> c = home();
        assertTrue(click(screen(c.get()), "What tengok can open"));
        assertTrue(click(screen(c.get()), "Share diagnostics"));
        Intent chooser = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
    }

    @Test public void aRecentFileIsListedOpenedAndRemovable() {
        Recents.record(ctx, Uri.parse("content://test.docs/document/a"), "a.txt");
        ActivityController<MainActivity> c = home();
        assertNotNull(find(screen(c.get()), TextView.class, "Recent files"));
        assertNotNull(find(screen(c.get()), TextView.class, "a.txt"));
        assertTrue(click(screen(c.get()), "a.txt"));
        Intent started = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertEquals(ViewerActivity.class.getName(), started.getComponent().getClassName());

        ActivityController<MainActivity> c2 = home();
        assertTrue(click(screen(c2.get()), "Remove"));
        android.app.AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("removing asks first", dialog);
        ShadowAlertDialog shown = Shadows.shadowOf(dialog);
        assertEquals("Remove from recent files?", shown.getTitle().toString());
        assertTrue(shown.getMessage().toString().contains("tengok never deletes files"));
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue("the entry is gone", Recents.list(ctx).isEmpty());
        assertNotNull("home is shown again", find(screen(c2.get()), TextView.class, "Open a file"));
    }

    @Test public void aCrashLineThatSaysErrorIsShownToo() throws Exception {
        try (FileOutputStream out = new FileOutputStream(CrashLog.file(ctx))) {
            out.write(("something\njava.lang.OutOfMemoryError: no room\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        ActivityController<MainActivity> c = home();
        assertNotNull("the Error line is the one shown",
                find(screen(c.get()), TextView.class, "OutOfMemoryError"));
    }

    @Test public void aCrashWithNoExceptionLineStillGetsACard() throws Exception {
        try (FileOutputStream out = new FileOutputStream(CrashLog.file(ctx))) {
            out.write("something went wrong\n\tat tengok.Main\n".getBytes(StandardCharsets.UTF_8));
        }
        ActivityController<MainActivity> c = home();
        assertNotNull(find(screen(c.get()), TextView.class, "tengok crashed last time"));
        assertTrue("the card can still be dismissed",
                click(screen(c.get()), "Dismiss"));
    }

    @Test public void sharingAnEmptyDiagnosticsLogSaysSo() throws Exception {
        ActivityController<MainActivity> c = home();
        // nothing has been logged yet: no file at all
        java.io.File log = new java.io.File(ctx.getFilesDir(), "diag.log");
        java.nio.file.Files.deleteIfExists(log.toPath());
        assertTrue(click(screen(c.get()), "What tengok can open"));
        assertTrue(click(screen(c.get()), "Share diagnostics"));
        Intent chooser = Shadows.shadowOf(c.get()).getNextStartedActivity();
        Intent send = (Intent) chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertNotNull(send);
        assertTrue("an empty log says so instead of sending nothing: "
                        + send.getStringExtra(Intent.EXTRA_TEXT),
                send.getStringExtra(Intent.EXTRA_TEXT).contains("(no diagnostics yet)"));
    }

    @Test public void aResultWithNoFileIsHandledOnBothPaths() {
        ActivityController<MainActivity> c = home();
        // the real request codes, with a result that carries no file
        c.get().onActivityResult(41, android.app.Activity.RESULT_OK, new Intent());
        c.get().onActivityResult(42, android.app.Activity.RESULT_OK, new Intent());
        c.get().onActivityResult(41, android.app.Activity.RESULT_CANCELED, null);
        c.get().onActivityResult(42, android.app.Activity.RESULT_CANCELED, null);
        // OK with no data at all, on both request codes
        c.get().onActivityResult(41, android.app.Activity.RESULT_OK, null);
        c.get().onActivityResult(42, android.app.Activity.RESULT_OK, null);
        assertNotNull("the home screen is still there",
                find(screen(c.get()), TextView.class, "Open a file"));
    }

    @Test public void comingBackFromAboutLeavesItOpen() {
        ActivityController<MainActivity> c = home();
        assertTrue(click(screen(c.get()), "What tengok can open"));
        assertNotNull(find(screen(c.get()), TextView.class, "Something wrong?"));
        c.pause().resume();
        assertNotNull("about is still what is shown",
                find(screen(c.get()), TextView.class, "Something wrong?"));
    }

    @Test public void theCrashCardCanShareOrBeDismissed() throws Exception {
        try (FileOutputStream out = new FileOutputStream(CrashLog.file(ctx))) {
            out.write(("java.lang.IllegalStateException: boom\n\tat tengok.Main\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        ActivityController<MainActivity> c = home();
        assertNotNull(find(screen(c.get()), TextView.class, "tengok crashed last time"));
        assertNotNull(find(screen(c.get()), TextView.class, "IllegalStateException"));
        assertTrue(click(screen(c.get()), "Share crash details"));
        Intent chooser = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());

        ActivityController<MainActivity> c2 = home();
        assertTrue(click(screen(c2.get()), "Dismiss"));
        assertNull("the card is gone", CrashLog.read(ctx));
    }

    @Test public void aFileSentFromAnotherAppOpensStraightAway() {
        Intent view = new Intent(ctx, MainActivity.class);
        view.setAction(Intent.ACTION_VIEW);
        view.setDataAndType(Uri.parse("content://test.docs/document/a"), "text/plain");
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class, view).setup();
        assertNull("the home screen is not shown", find(screen(c.get()), TextView.class, "Open a file"));
    }

    @Test public void aSharedFileOpensStraightAway() {
        Intent send = new Intent(ctx, MainActivity.class);
        send.setAction(Intent.ACTION_SEND);
        send.putExtra(Intent.EXTRA_STREAM, Uri.parse("content://test.docs/document/b"));
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class, send).setup();
        assertNull("the home screen is not shown", find(screen(c.get()), TextView.class, "Open a file"));
    }

    @Test public void theDebugCrashSwitchDoesNothingInAReleaseBuild() {
        boolean shipped = Flags.debug;
        Flags.debug = false;
        try {
            Intent i = new Intent(ctx, MainActivity.class);
            i.putExtra("debug_crash_test", true);
            ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class, i).setup();
            assertNotNull("a release build ignores the debug switch",
                    find(screen(c.get()), TextView.class, "Open a file"));
        } finally {
            Flags.debug = shipped;
        }
    }

    @Test public void theDebugCrashSwitchCrashesOnPurpose() {
        Intent i = new Intent(ctx, MainActivity.class);
        i.putExtra("debug_crash_test", true);
        try {
            Robolectric.buildActivity(MainActivity.class, i).setup();
            fail("the debug crash switch did nothing");
        } catch (IllegalStateException e) {
            assertEquals("tengok debug crash test", e.getMessage());
        }
    }

    @Test public void backFromTheHomeScreenLeavesTheApp() {
        ActivityController<MainActivity> c = home();
        c.get().onBackPressed();
        assertTrue(c.get().isFinishing());
    }

    @Test public void aPlainLaunchWithNoActionShowsTheHomeScreen() {
        Intent plain = new Intent(ctx, MainActivity.class);
        plain.setAction(Intent.ACTION_MAIN);
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class, plain).setup();
        assertNotNull(find(screen(c.get()), TextView.class, "Open a file"));
        assertNull(Shadows.shadowOf(c.get()).getNextStartedActivity());
    }
}
