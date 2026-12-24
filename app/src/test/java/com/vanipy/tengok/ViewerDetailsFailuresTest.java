package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowTextView;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The file-details dialog when the phone refuses to draw it.
 *
 * The dialog and the background hash both run far from the file parser, so a
 * failure there has to degrade to a readable note rather than a crash. Each of
 * these makes one piece of the window machinery refuse.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {ViewerDetailsFailuresTest.RefusingDialog.class,
        ViewerDetailsFailuresTest.RefusingText.class})
public class ViewerDetailsFailuresTest {

    @Implements(AlertDialog.class)
    public static class RefusingDialog extends ShadowAlertDialog {
        static boolean refuseShow;

        @Implementation public void show() {
            if (refuseShow) throw new IllegalStateException("the window manager said no");
            super.show();
        }

    }

    @Implements(TextView.class)
    public static class RefusingText extends ShadowTextView {
        static boolean refuseSelectable;

        @Implementation protected void setTextIsSelectable(boolean selectable) {
            if (refuseSelectable) throw new IllegalStateException("this text cannot be selected");
        }
    }

    private final Context ctx = RuntimeEnvironment.getApplication();

    @After public void clear() {
        RefusingDialog.refuseShow = false;
        RefusingText.refuseSelectable = false;
    }

    private File file(String name, String body) throws Exception {
        File f = new File(ctx.getCacheDir(), name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        return f;
    }

    private ActivityController<ViewerActivity> open(File f) {
        Intent i = new Intent(ctx, ViewerActivity.class);
        i.putExtra("fixture_path", f.getAbsolutePath());
        return Robolectric.buildActivity(ViewerActivity.class, i).setup();
    }

    private static void settle() {
        for (int i = 0; i < 120; i++) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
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

    private static boolean click(View root, String text) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        for (View v : all) {
            if (!(v instanceof TextView)) continue;
            CharSequence t = ((TextView) v).getText();
            if (t == null || !t.toString().contains(text)) continue;
            View target = v;
            while (target != null) {
                if (target.isClickable()) {
                    target.performClick();
                    return true;
                }
                target = (target.getParent() instanceof View) ? (View) target.getParent() : null;
            }
        }
        return false;
    }

    @Test public void aDialogThatCannotBeShownFallsBackToAToast() throws Exception {
        ActivityController<ViewerActivity> c = open(file("t.txt", "hello there"));
        settle();
        RefusingDialog.refuseShow = true;
        assertTrue("the details button is there", click(c.get().getWindow().getDecorView(), "Details"));
        settle();
        assertNull("no dialog was built", ShadowAlertDialog.getLatestAlertDialog());
        String toast = ShadowToast.getTextOfLatestToast();
        assertNotNull("the details were still shown, as a toast", toast);
        assertTrue("the toast carries the file's name: " + toast, toast.contains("t.txt"));
    }

    @Test public void aTextThatCannotBeMadeSelectableDoesNotStopTheDialog() throws Exception {
        ActivityController<ViewerActivity> c = open(file("t.txt", "hello there"));
        settle();
        RefusingText.refuseSelectable = true;
        assertTrue("the details button is there", click(c.get().getWindow().getDecorView(), "Details"));
        settle();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the dialog is still up", dialog);
        String message = String.valueOf(Shadows.shadowOf(dialog).getMessage());
        assertTrue("the hash still landed: " + message, message.contains("SHA-256"));
    }

}
