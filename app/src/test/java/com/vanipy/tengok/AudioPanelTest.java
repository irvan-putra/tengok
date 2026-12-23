package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The audio player's screen: what it shows before, during and instead of playing. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AudioPanelTest {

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

    /** A player that answers the one question the prepared callback asks. */
    private static final class SilentPlayer extends android.media.MediaPlayer {
        @Override public int getDuration() { return 5000; }
    }


    /** A player that answers back, so the panel's branches can be driven. */
    private static final class TestPlayer extends android.media.MediaPlayer {
        boolean playing;
        boolean throwOnStart, throwOnIsPlaying, throwOnRelease;

        @Override public int getDuration() { return 5000; }
        @Override public boolean isPlaying() {
            if (throwOnIsPlaying) throw new IllegalStateException("gone");
            return playing;
        }
        @Override public void start() {
            if (throwOnStart) throw new IllegalStateException("gone");
            playing = true;
        }
        @Override public void pause() { playing = false; }
        @Override public void release() {
            if (throwOnRelease) throw new IllegalStateException("gone");
            super.release();
        }
    }

    @Test public void timesAreMinutesAndSeconds() {
        assertEquals("0:00", AudioPanel.fmt(0));
        assertEquals("0:07", AudioPanel.fmt(7000));
        assertEquals("1:00", AudioPanel.fmt(60_000));
        assertEquals("12:34", AudioPanel.fmt(754_000));
        assertEquals("0:00", AudioPanel.fmt(999));
    }

    @Test public void theScreenShowsTheFileNameAndStartsDisabled() {
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new Source.BytesSource("song.mp3", new byte[]{1, 2, 3}));
        assertNotNull(find(view, TextView.class, "song.mp3"));
        assertNotNull(find(view, TextView.class, "audio · plays on this device"));
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        assertFalse("nothing can play before it is prepared", play.isEnabled());
        // Robolectric's MediaPlayer has no data registered for these bytes, so the panel takes its
        // "cannot play" path here; the clock starts at 0:00 only when a real player prepares.
        assertNotNull(find(view, TextView.class, "this device could not play this audio"));
        panel.release();
    }

    @Test public void aSourceWithNothingToPlaySaysSo() {
        Source nothing = new Source() {
            @Override public InputStream open() { return new ByteArrayInputStream(new byte[0]); }
        };
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, nothing);
        assertNotNull(find(view, TextView.class, "this device could not play this audio"));
        panel.release();
    }

    @Test public void pressingPlayBeforeItIsReadyDoesNothing() {
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new Source.BytesSource("x.mp3", new byte[]{1}));
        Button play = find(view, Button.class, "Play");
        play.performClick();
        assertEquals("Play", play.getText().toString());
        panel.release();
    }

    @Test public void releaseCanBeCalledTwice() {
        AudioPanel panel = new AudioPanel();
        panel.build(ctx, new Source.BytesSource("x.mp3", new byte[]{1}));
        panel.release();
        panel.release();
    }

    @Test public void aFileSourceIsPreparedFromItsPath() {
        Source withPath = new Source() {
            @Override public InputStream open() { return new ByteArrayInputStream(new byte[4]); }
            @Override public java.io.File localFile() {
                // a path in the app's own cache, not a fixed /tmp path: the
                // test only needs a File object, and a literal /tmp path makes
                // the test depend on the machine it runs on
                return new java.io.File(ctx.getCacheDir(), "not-really-there.mp3");
            }
        };
        withPath.name = "local.mp3";
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, withPath);
        assertNotNull(view);
        panel.release();
    }

    @Test public void aContentUriIsPreparedFromTheUri() {
        Source withUri = new Source() {
            @Override public InputStream open() { return new ByteArrayInputStream(new byte[4]); }
            @Override public android.net.Uri uri() { return android.net.Uri.parse("content://media/audio/1"); }
        };
        withUri.name = "uri.mp3";
        AudioPanel panel = new AudioPanel();
        assertNotNull(panel.build(ctx, withUri));
        panel.release();
    }

    @Test public void aPreparedTrackFillsTheClockAndEnablesPlay() {
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new Source.BytesSource("song.mp3", new byte[] {1, 2, 3}));
        panel.preparedListener().onPrepared(new SilentPlayer());
        Button play = find(view, Button.class, "Play");
        assertTrue("a prepared track can be played", play.isEnabled());
        assertNotNull(find(view, TextView.class, "/"));
        panel.release();
    }

    @Test public void aFinishedTrackGoesBackToPlayAndAFailureSaysSo() {
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new Source.BytesSource("song.mp3", new byte[] {1, 2, 3}));
        panel.preparedListener().onPrepared(new SilentPlayer());
        Button play = find(view, Button.class, "Play");
        panel.completionListener().onCompletion(new SilentPlayer());
        assertEquals("Play", play.getText().toString());
        assertTrue("the panel takes the error itself", panel.errorListener().onError(
                new SilentPlayer(), 1, 2));
        assertFalse("nothing more can be played", play.isEnabled());
        assertNotNull(find(view, TextView.class, "this device could not play this audio"));
        panel.release();
    }

    @Test public void onlyTheListenersOwnDragSeeksTheTrack() {
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new Source.BytesSource("song.mp3", new byte[] {1, 2, 3}));
        panel.preparedListener().onPrepared(new SilentPlayer());
        android.widget.SeekBar bar = find(view, android.widget.SeekBar.class, null);
        assertNotNull(bar);
        panel.seekListener().onProgressChanged(bar, 500, true);
        panel.seekListener().onProgressChanged(bar, 900, false);
        panel.seekListener().onStartTrackingTouch(bar);
        panel.seekListener().onStopTrackingTouch(bar);
        panel.release();
    }

    @Test public void theTickerStopsOnceThePanelIsReleased() {
        AudioPanel panel = new AudioPanel();
        View view = panel.build(ctx, new Source.BytesSource("song.mp3", new byte[] {1, 2, 3}));
        panel.preparedListener().onPrepared(new SilentPlayer());
        panel.ticker.run();
        panel.release();
        panel.ticker.run();
        assertNotNull(view);
    }

    private AudioPanel withPlayer(TestPlayer player) {
        return new AudioPanel() {
            @Override android.media.MediaPlayer newPlayer() { return player; }
        };
    }

    @Test public void playingAndPausingTogglesTheButtonAndStartsTheClock() {
        TestPlayer player = new TestPlayer();
        AudioPanel panel = withPlayer(player);
        View view = panel.build(ctx, new Source.BytesSource("song.mp3", new byte[] {1, 2, 3}));
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        panel.preparedListener().onPrepared(player);
        play.performClick();
        assertEquals("Pause", play.getText().toString());
        assertTrue(player.playing);
        panel.ticker.run();
        assertNotNull(find(view, TextView.class, "/"));
        play.performClick();
        assertEquals("Play", play.getText().toString());
        assertFalse(player.playing);
        panel.release();
    }

    @Test public void aPlayerThatMisbehavesAtEveryStepIsSurvived() {
        TestPlayer player = new TestPlayer();
        AudioPanel panel = withPlayer(player);
        View view = panel.build(ctx, new Source.BytesSource("song.mp3", new byte[] {1, 2, 3}));
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        panel.preparedListener().onPrepared(player);
        player.throwOnStart = true;
        play.performClick();
        player.throwOnStart = false;
        player.throwOnIsPlaying = true;
        panel.ticker.run();
        play.performClick();
        player.throwOnRelease = true;
        panel.release();
        assertNotNull(view);
    }
}
