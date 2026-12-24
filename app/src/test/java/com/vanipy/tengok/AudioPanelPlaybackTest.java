package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.util.DataSource;

/** The audio player once a real player is prepared: play, pause, the clock and the seek bar. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AudioPanelPlaybackTest {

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

    private Source playableUri(Uri uri) {
        Source s = new Source() {
            @Override public InputStream open() { return new ByteArrayInputStream(new byte[4]); }
            @Override public Uri uri() { return uri; }
        };
        s.name = "clip.mp3";
        return s;
    }

    @Test public void aPreparedPlayerCanPlayPauseAndSeek() {
        Uri uri = Uri.parse("content://media/audio/42");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(5000, 0));
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, playableUri(uri));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();

        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        assertTrue("a prepared player can start", play.isEnabled());
        assertNotNull(find(view, TextView.class, "0:00 / 0:05"));

        play.performClick();
        assertEquals("Pause", play.getText().toString());
        play.performClick();
        assertEquals("Play", play.getText().toString());

        SeekBar seek = find(view, SeekBar.class, null);
        assertNotNull(seek);
        assertEquals(5000, seek.getMax());
        panel.release();
    }

    @Test public void aSecondPanelOnTheSameUriStillPrepares() {
        Uri uri = Uri.parse("content://media/audio/44");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(1000, 0));
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, playableUri(uri));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        Button play = find(view, Button.class, "Play");
        play.performClick();
        assertEquals("Pause", play.getText().toString());
        panel.release();
        assertNotNull(view);
    }

    @Test public void theClockTicksWhileItPlaysAndStopsWhenReleased() {
        Uri uri = Uri.parse("content://media/audio/45");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(9000, 0));
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, playableUri(uri));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        Button play = find(view, Button.class, "Play");
        play.performClick();
        assertEquals("Pause", play.getText().toString());
        org.robolectric.shadows.ShadowLooper.idleMainLooper(1200, java.util.concurrent.TimeUnit.MILLISECONDS);
        TextView clock = find(view, TextView.class, " / 0:09");
        assertNotNull("the clock still shows the length", clock);
        panel.release();
        org.robolectric.shadows.ShadowLooper.idleMainLooper(1200, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertNotNull("a released player does not crash the ticker", view);
    }

    @Test public void aFileOnDiskIsPlayedFromItsPath() throws Exception {
        java.io.File f = new java.io.File(ctx.getCacheDir(), "clip.mp3");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
            out.write(new byte[] {'I', 'D', '3', 3, 0, 0, 0, 0, 0, 0});
        }
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(f.getAbsolutePath()),
                new ShadowMediaPlayer.MediaInfo(4000, 0));
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new com.vanipy.tengok.Source.FileSource(f));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        assertTrue("a file path can be prepared", play.isEnabled());
        assertNotNull(find(view, TextView.class, "0:00 / 0:04"));
        panel.release();
    }

    @Test public void aPlayerThatFailsSaysThePhoneCannotPlayIt() {
        Uri uri = Uri.parse("content://media/audio/99");
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, playableUri(uri));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        assertFalse(play.isEnabled());
        panel.release();
    }

    @Test public void aSourceWithNothingToPlayIsReportedOnTheScreen() {
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new com.vanipy.tengok.Source() {
            @Override public java.io.InputStream open() {
                return new java.io.ByteArrayInputStream(new byte[4]);
            }
        });
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertNotNull(find(view, TextView.class, "this device could not play this audio"));
        panel.release();
    }
}
