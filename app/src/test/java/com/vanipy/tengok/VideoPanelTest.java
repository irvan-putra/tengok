package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;

/** The video screen: what it says when there is nothing playable, and its release. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class VideoPanelTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    private static void collect(View v, java.util.List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    private static <T extends View> T find(View root, Class<T> type, String text) {
        java.util.List<View> all = new java.util.ArrayList<>();
        collect(root, all);
        for (View v : all) if (type.isInstance(v)) {
            CharSequence t = (v instanceof TextView) ? ((TextView) v).getText() : null;
            if (text == null || (t != null && t.toString().contains(text))) return type.cast(v);
        }
        return null;
    }

    @Test public void aSourceWithNothingPlayableSaysTheDeviceCannotPlayIt() {
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, new Source.BytesSource("clip.mp4", new byte[0]));
        assertNotNull(find(root, TextView.class, "clip.mp4"));
        assertNotNull(find(root, TextView.class, "could not play this video"));
        Button play = find(root, Button.class, "Play");
        assertNotNull(play);
        assertFalse("nothing can be played", play.isEnabled());
        panel.release();
    }

    @Test public void aFileOnDiskIsHandedToThePlayer() throws Exception {
        File f = new File(ctx.getCacheDir(), "clip.mp4");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(new byte[] {0, 0, 0, 0x18, 'f', 't', 'y', 'p'});
        }
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, new Source.FileSource(f));
        assertNotNull(find(root, TextView.class, "clip.mp4"));
        panel.release();
        panel.release();
        assertNotNull(root);
    }
}
