package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.ArrayList;
import java.util.List;

/**
 * The game when the phone's player refuses a call.
 *
 * MediaPlayer throws IllegalStateException when it is asked to start, seek or
 * report a position from a state it will not play in (a decoder that died, a
 * track another app took). The controller swallows those rather than crashing
 * mid-round. Robolectric's own shadow never throws on an invalid transition, so
 * this class swaps in a shadow that extends it and refuses on demand.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {GameControllerRefusedPlayerTest.RefusingPlayer.class})
public class GameControllerRefusedPlayerTest {

    @Implements(android.media.MediaPlayer.class)
    public static class RefusingPlayer extends org.robolectric.shadows.ShadowMediaPlayer {
        static boolean refuseStart;
        static boolean refuseSeek;
        static boolean refusePosition;
        static boolean refusePause;
        static boolean refuseReset;

        @Implementation @Override protected void start() {
            if (refuseStart) throw new IllegalStateException("the player refused to start");
            super.start();
        }

        @Implementation @Override protected void _pause() {
            if (refusePause) throw new IllegalStateException("the player refused to pause");
            super._pause();
        }

        @Implementation @Override protected void _reset() {
            if (refuseReset) throw new IllegalStateException("the player refused to reset");
            super._reset();
        }

        @Implementation @Override protected void seekTo(int msec) {
            if (refuseSeek) throw new IllegalStateException("the player refused to seek");
            super.seekTo(msec);
        }

        @Implementation @Override protected int getCurrentPosition() {
            if (refusePosition) throw new IllegalStateException("the player refused its position");
            return super.getCurrentPosition();
        }
    }

    private final Context ctx = RuntimeEnvironment.getApplication();

    @After public void clear() {
        RefusingPlayer.refuseStart = false;
        RefusingPlayer.refuseSeek = false;
        RefusingPlayer.refusePosition = false;
        RefusingPlayer.refusePause = false;
        RefusingPlayer.refuseReset = false;
    }

    private void readyTrack(int durationMs) {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(durationMs, 0));
    }

    private static MidiFile song(int notes, double gap) {
        MidiFile m = new MidiFile();
        m.format = 0;
        m.durationSeconds = Math.max(1, notes * gap);
        MidiFile.Track t = new MidiFile.Track();
        t.index = 0;
        t.noteCount = notes;
        t.minPitch = 60;
        t.maxPitch = 72;
        m.tracks.add(t);
        for (int i = 0; i < notes; i++) {
            MidiFile.Note n = new MidiFile.Note();
            n.track = 0;
            n.pitch = 60 + (i % 12);
            n.channel = 0;
            n.velocity = 100;
            n.startSec = i * gap;
            n.endSec = i * gap + 0.2;
            m.notes.add(n);
        }
        return m;
    }

    private GameController game() {
        android.app.Activity host =
                Robolectric.buildActivity(android.app.Activity.class).setup().get();
        GameController c = new GameController(host, song(6, 1.0), 0, () -> { });
        host.setContentView(c.view());
        return c;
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

    private static void settle(long ms) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper(ms,
                java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    @Test public void aPlayThePlayerRefusesLeavesTheRoundAsItWas() {
        readyTrack(30_000);
        GameController c = game();
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        RefusingPlayer.refuseStart = true;
        play.performClick();
        settle(60);
        assertEquals("the button still offers play", "play", play.getText().toString());
        assertNotNull("the round is still up", find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void leavingWaitModeWhenThePlayerRefusesLeavesTheRoundFrozen() {
        readyTrack(30_000);
        GameController c = game();
        c.start();
        settle(60);
        Button wait = find(c.view(), Button.class, "wait for me: off");
        wait.performClick();
        find(c.view(), Button.class, "play").performClick();
        settle(400);                                  // frozen on the first note
        RefusingPlayer.refuseStart = true;
        wait.performClick();                          // wait mode off, resume refused
        settle(80);
        assertEquals("wait for me: off", wait.getText().toString());
        assertNotNull("the round did not crash", find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void aScrubThePlayerRefusesDoesNotCrash() {
        readyTrack(30_000);
        GameController c = game();
        c.start();
        settle(60);
        SeekBar timeline = find(c.view(), SeekBar.class, null);
        assertNotNull("the timeline is there", timeline);
        RefusingPlayer.refuseSeek = true;
        Shadows.shadowOf(timeline).getOnSeekBarChangeListener()
                .onStopTrackingTouch(timeline);
        settle(80);
        assertNotNull("the round is still up", find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void aFreezeThePlayerRefusesStillStopsTheRound() {
        readyTrack(30_000);
        GameController c = game();
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        find(c.view(), Button.class, "play").performClick();
        RefusingPlayer.refusePause = true;
        settle(400);                     // the clock reaches the first note and freezes
        assertNotNull("the round froze at the note instead of crashing",
                find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void aRoundThatEndsWhileThePlayerRefusesToPauseStillEnds() throws Exception {
        readyTrack(400);
        GameController c = game();
        c.start();
        settle(60);
        find(c.view(), Button.class, "play").performClick();
        settle(120);                     // the round is under way
        RefusingPlayer.refusePause = true;
        java.lang.reflect.Method done;
        try {
            done = GameController.class.getDeclaredMethod("finishRound");
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
        done.setAccessible(true);
        done.invoke(c);                  // the round ends while the track will not pause
        settle(40);
        assertNotNull("the round still ended", find(c.view(), TextView.class, "done!"));
        c.release();
    }

    @Test public void aReleaseThePlayerRefusesStillClosesTheRound() {
        readyTrack(30_000);
        GameController c = game();
        c.start();
        settle(60);
        RefusingPlayer.refuseReset = true;
        c.release();                     // the player will not give the track back
    }

    @Test public void aReceiverThatCannotBeUnregisteredDoesNotStopTheClose() {
        readyTrack(30_000);
        GameController c = game();
        c.start();
        settle(60);
        org.robolectric.Shadows.shadowOf((android.app.Application) ctx)
                .clearRegisteredReceivers();   // the chord receiver is already gone
        c.release();
    }

    @Test public void aClockThatCannotReadThePositionStaysAtZero() {
        readyTrack(30_000);
        GameController c = game();
        c.start();
        settle(60);
        RefusingPlayer.refusePosition = true;
        settle(120);                                  // the ticker asks for the position
        assertNotNull("the round is still up", find(c.view(), TextView.class, " / "));
        c.release();
    }
}
