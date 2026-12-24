package com.vanipy.tengok;

import static org.junit.Assert.*;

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

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The details dialog when it will not take the hash.
 *
 * The hash is computed on a background thread and handed to the dialog when it
 * arrives; a dialog that has gone away by then throws from setMessage, and the
 * catch there is what keeps that from killing the app. This class is separate
 * because the shadow below drops setMessage entirely, which no other test here
 * could tolerate.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {ViewerDetailsMessageFailureTest.RefusingMessageDialog.class})
public class ViewerDetailsMessageFailureTest {

    @Implements(AlertDialog.class)
    public static class RefusingMessageDialog extends ShadowAlertDialog {
        static boolean refuse;

        @Implementation protected void setMessage(CharSequence message) {
            if (refuse) throw new IllegalStateException("the message view is gone");
            // Otherwise the update is dropped: this class never reads the new text.
        }
    }

    private final Context ctx = RuntimeEnvironment.getApplication();

    @After public void clear() {
        RefusingMessageDialog.refuse = false;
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

    @Test public void aDialogThatWillNotTakeTheHashKeepsWhatItHad() throws Exception {
        File f = new File(ctx.getCacheDir(), "t.txt");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write("hello there".getBytes(StandardCharsets.UTF_8));
        }
        Intent i = new Intent(ctx, ViewerActivity.class);
        i.putExtra("fixture_path", f.getAbsolutePath());
        ActivityController<ViewerActivity> c =
                Robolectric.buildActivity(ViewerActivity.class, i).setup();
        settle();
        RefusingMessageDialog.refuse = true;
        assertTrue("the details button is there",
                click(c.get().getWindow().getDecorView(), "Details"));
        settle();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the dialog is still up", dialog);
        String message = String.valueOf(Shadows.shadowOf(dialog).getMessage());
        assertTrue("it still says the hash is coming: " + message, message.contains("computing"));
        assertFalse("the screen did not go away", c.get().isFinishing());
    }
}
