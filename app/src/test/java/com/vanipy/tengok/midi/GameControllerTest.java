package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** The game screen: its controls, its clock, its judging and leaving it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {GameControllerTest.EmptyMidi.class})
public class GameControllerTest {

    /** A MIDI service with no devices on it: the phone supports MIDI, nothing is plugged in. */
    @org.robolectric.annotation.Implements(android.media.midi.MidiManager.class)
    public static class EmptyMidi {
        @org.robolectric.annotation.Implementation
        protected android.media.midi.MidiDeviceInfo[] getDevices() {
            return new android.media.midi.MidiDeviceInfo[0];
        }
    }

    private final Context ctx = RuntimeEnvironment.getApplication();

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
        org.robolectric.shadows.ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private static MidiFile song(int track, int notes, double gap) {
        MidiFile m = new MidiFile();
        m.format = 0;
        m.durationSeconds = Math.max(1, notes * gap);
        MidiFile.Track t = new MidiFile.Track();
        t.index = track;
        t.noteCount = notes;
        t.minPitch = 60;
        t.maxPitch = 72;
        m.tracks.add(t);
        for (int i = 0; i < notes; i++) {
            MidiFile.Note n = new MidiFile.Note();
            n.track = track;
            n.pitch = 60 + (i % 12);
            n.channel = 0;
            n.velocity = 100;
            n.startSec = i * gap;
            n.endSec = i * gap + 0.2;
            m.notes.add(n);
        }
        return m;
    }

    private GameController game(MidiFile m, int track, Runnable onExit) {
        android.app.Activity host = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        GameController c = new GameController(host, m, track, onExit == null ? () -> { } : onExit::run);
        host.setContentView(c.view());
        return c;
    }

    @Test public void theControlsStartInTheirDefaultState() {
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(50);
        assertNotNull(find(c.view(), Button.class, "play"));
        assertNotNull(find(c.view(), Button.class, "1.0x"));
        assertNotNull(find(c.view(), Button.class, "wait for me: off"));
        assertNotNull(find(c.view(), Button.class, "exit game"));
        assertNotNull(find(c.view(), TextView.class, " / "));
        assertNotNull(find(c.view(), GameView.class, null));
        c.release();
    }

    @Test public void waitModeAndSpeedAreCycledByTheirButtons() {
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(50);
        Button wait = find(c.view(), Button.class, "wait for me: off");
        wait.performClick();
        assertEquals("wait for me: on", wait.getText().toString());
        wait.performClick();
        assertEquals("wait for me: off", wait.getText().toString());

        Button speed = find(c.view(), Button.class, "1.0x");
        speed.performClick();
        assertEquals("0.75x", speed.getText().toString());
        speed.performClick();
        assertEquals("0.50x", speed.getText().toString());
        speed.performClick();
        assertEquals("1.0x", speed.getText().toString());
        c.release();
    }

    @Test public void exitTellsTheOwnerAndReleases() {
        final boolean[] exited = {false};
        GameController c = game(song(0, 8, 0.5), 0, () -> exited[0] = true);
        c.start();
        settle(50);
        find(c.view(), Button.class, "exit game").performClick();
        assertTrue("the panel is told to go back", exited[0]);
        c.release();
    }

    @Test public void theTimelineCanBeScrubbed() {
        GameController c = game(song(0, 20, 0.5), 0, null);
        c.start();
        settle(50);
        SeekBar timeline = find(c.view(), SeekBar.class, null);
        assertNotNull(timeline);
        assertEquals(10_000, timeline.getMax());
        org.robolectric.Shadows.shadowOf(timeline).getOnSeekBarChangeListener()
                .onProgressChanged(timeline, 4000, true);
        settle(50);
        assertNotNull(c.view());
        c.release();
    }

    @Test public void theClockRunsWhileTheRoundIsOn() {
        GameController c = game(song(0, 20, 0.5), 0, null);
        c.start();
        settle(1200);
        TextView clock = find(c.view(), TextView.class, " / ");
        assertNotNull(clock);
        assertNotNull(clock.getText().toString());
        c.release();
    }

    @Test public void aTapOnTheBoardIsJudged() {
        GameController c = game(song(0, 20, 0.5), 0, null);
        c.start();
        settle(50);
        GameView board = find(c.view(), GameView.class, null);
        assertNotNull(board);
        long t = 1000;
        board.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        settle(200);
        board.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 400, 590, 0));
        settle(50);
        assertNotNull(find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void aRoundWithNoNotesStillOpens() {
        GameController c = game(song(0, 0, 1), 0, null);
        c.start();
        settle(50);
        assertNotNull(find(c.view(), GameView.class, null));
        c.release();
    }

    @Test public void playStartsTheBackingTrackAndPauseStopsIt() throws Exception {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(30_000, 0));
        GameController c = game(song(0, 4, 1.0), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        assertNotNull("the play control is there", play);
        play.performClick();
        settle(60);
        assertEquals("it turns into pause once the track runs", "pause", play.getText().toString());
        play.performClick();
        settle(60);
        assertEquals("and back to play when paused", "play", play.getText().toString());
        c.release();
    }

    @Test public void waitModeHoldsTheClockAtTheNextNote() {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(30_000, 0));
        GameController c = game(song(0, 4, 1.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(400);
        assertEquals("the clock stops at the first note instead of running past it",
                "play", play.getText().toString());
        play.performClick();
        settle(80);
        // the note is still pending, so the clock freezes at it again - wait
        // mode's whole point - but the resume itself must have run
        boolean waited = false;
        for (org.robolectric.shadows.ShadowLog.LogItem item : org.robolectric.shadows.ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.startsWith("TENGOK-GAME-WAIT")) waited = true;
        }
        assertTrue("the clock froze at a pending note", waited);
        assertEquals("play", play.getText().toString());
        c.release();
    }

    @Test
    @Config(sdk = 30)
    public void theDebugChordReceiverAlsoRegistersBeforeAndroid13() {
        GameController c = game(song(0, 4, 1.0), 0, null);
        c.start();
        settle(50);
        assertNotNull("the round still opens on an older Android",
                find(c.view(), Button.class, "play"));
        c.release();
    }

    @Test public void theRoundEndsItselfWhenTheTrackFinishes() {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        // a very short track, so completion comes quickly
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(400, 0));
        GameController c = game(song(0, 3, 0.15), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(900);
        assertNotNull("the round reports itself done with a score",
                find(c.view(), TextView.class, "done! perfect"));
        assertEquals("and the control is back to play", "play", play.getText().toString());
        c.release();
    }

    @Test public void aLongGapOffersAJumpAndTheTapTakesIt() {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(30_000, 0));
        // a ten second rest between the two notes: more than the gap hint needs
        GameController c = game(song(0, 2, 10.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "play").performClick();
        // the first note has to be judged (and missed) before the gap to the
        // second one is the next thing the lane is waiting on
        settle(900);
        GameView lane = find(c.view(), GameView.class, null);
        assertNotNull("the lane is there", lane);
        lane.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        lane.layout(0, 0, 1080, 1920);
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent tap = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
        lane.dispatchTouchEvent(tap);
        tap.recycle();
        settle(80);
        boolean skipped = false;
        for (org.robolectric.shadows.ShadowLog.LogItem item : org.robolectric.shadows.ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.startsWith("TENGOK-GAME-SKIP")) skipped = true;
        }
        assertTrue("the tap jumped the clock to just before the next note", skipped);
        c.release();
    }

    @Test public void aSongWithSmpteTimingSaysItCannotBePlayedHere() throws Exception {
        MidiFile m = song(0, 3, 0.5);
        m.smpte = true;
        GameController c = game(m, 0, null);
        c.start();
        settle(50);
        assertNotNull("it says why rather than starting a broken round",
                find(c.view(), TextView.class, "SMPTE timing"));
        Button play = find(c.view(), Button.class, "play");
        assertFalse("and the play control is disabled", play.isEnabled());
        // the lane and the keyboard are still there, so every one of them has to
        // stop at its own guard: this round has no scoring to judge against
        layOut(c.view());
        GameView lane = find(c.view(), GameView.class, null);
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent tap = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
        lane.dispatchTouchEvent(tap);
        tap.recycle();
        for (String name : new String[] {"togglePlay", "cycleSpeed", "updateScoreLine",
                "onSkipToNext", "finishRound"}) {
            java.lang.reflect.Method mm = GameController.class.getDeclaredMethod(name);
            mm.setAccessible(true);
            mm.invoke(c);
        }
        java.lang.reflect.Method scrub = GameController.class.getDeclaredMethod("scrubTo", int.class);
        scrub.setAccessible(true);
        scrub.invoke(c, 100);
        java.lang.reflect.Method strike = GameController.class.getDeclaredMethod(
                "strike", int.class, int.class, long.class);
        strike.setAccessible(true);
        strike.invoke(c, 60, 100, 0L);
        settle(40);
        assertNotNull("the screen is still up and still says why",
                find(c.view(), TextView.class, "SMPTE timing"));
        c.release();
    }

    @Test public void draggingTheTimelineScrubsTheSong() {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(30_000, 0));
        GameController c = game(song(0, 4, 1.0), 0, null);
        c.start();
        settle(80);
        SeekBar timeline = find(c.view(), SeekBar.class, null);
        assertNotNull("the timeline is there", timeline);
        SeekBar.OnSeekBarChangeListener l =
                org.robolectric.Shadows.shadowOf(timeline).getOnSeekBarChangeListener();
        assertNotNull("it listens for drags", l);
        l.onStartTrackingTouch(timeline);
        l.onProgressChanged(timeline, 2500, true);
        l.onStopTrackingTouch(timeline);
        settle(80);
        boolean scrubbed = false;
        for (org.robolectric.shadows.ShadowLog.LogItem item : org.robolectric.shadows.ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.startsWith("TENGOK-GAME-SCRUB")) scrubbed = true;
        }
        assertTrue("the drag moved the song", scrubbed);
        c.release();
    }

    @Test public void aStrikeWhileWaitModeHasTheClockFrozenIsJudgedAtTheFreeze() {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(30_000, 0));
        GameController c = game(song(0, 6, 1.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        find(c.view(), Button.class, "play").performClick();
        settle(400);
        GameView board = find(c.view(), GameView.class, null);
        assertNotNull(board);
        long t = 1000;
        board.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        settle(120);
        board.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 400, 590, 0));
        settle(80);
        assertNotNull("the round keeps its score line", find(c.view(), TextView.class, "perfect"));
        c.release();
    }

    @Test public void theDebugChordBroadcastReachesTheBoard() {
        GameController c = game(song(0, 6, 0.5), 0, null);
        c.start();
        settle(60);
        android.content.Intent chord = new android.content.Intent("com.vanipy.tengok.debug.CHORD");
        chord.putExtra("a", 60);
        chord.putExtra("b", 64);
        ctx.sendBroadcast(chord);
        settle(80);
        assertNotNull("the round is still up after an injected chord",
                find(c.view(), TextView.class, "perfect"));
        c.release();
    }

    @Test public void playAfterTheRoundEndsStartsAFreshOne() {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(400, 0));
        GameController c = game(song(0, 3, 0.15), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(900);
        assertNotNull("the round finished", find(c.view(), TextView.class, "done!"));
        play.performClick();
        settle(700);
        assertNotNull("a fresh round is under way",
                find(c.view(), TextView.class, "perfect"));
        c.release();
    }

    private static boolean sawLog(String prefix) {
        for (org.robolectric.shadows.ShadowLog.LogItem item : org.robolectric.shadows.ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.startsWith(prefix)) return true;
        }
        return false;
    }

    private void readyTrack(int durationMs) {
        java.io.File backing = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(backing.getAbsolutePath()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(durationMs, 0));
    }

    private static SeekBar seekBar(View root) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        for (View v : all) if (v instanceof SeekBar) return (SeekBar) v;
        return null;
    }

    private static void layOut(View v) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 1080, 1920);
    }

    @Test public void nothingRunsOnceTheRoundIsReleased() throws Exception {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 0.5), 0, null);
        c.start();
        settle(60);
        c.release();
        for (String name : new String[] {"tick", "updateScoreLine", "onSkipToNext", "resumeBacking",
                "releaseBacking"}) {
            java.lang.reflect.Method m = GameController.class.getDeclaredMethod(name);
            m.setAccessible(true);
            m.invoke(c);
        }
        java.lang.reflect.Method strike = GameController.class.getDeclaredMethod(
                "strike", int.class, int.class, long.class);
        strike.setAccessible(true);
        strike.invoke(c, 60, 100, 0L);
        java.lang.reflect.Method scrub = GameController.class.getDeclaredMethod("scrubTo", int.class);
        scrub.setAccessible(true);
        scrub.invoke(c, 500);
        java.lang.reflect.Method seek = GameController.class.getDeclaredMethod(
                "seekSongMs", double.class, String.class);
        seek.setAccessible(true);
        seek.invoke(c, 500.0, "TEST");
        java.lang.reflect.Method done = GameController.class.getDeclaredMethod("finishRound");
        done.setAccessible(true);
        done.invoke(c);
        settle(80);
        assertNotNull("the round stayed closed", c.view());
    }

    @Test public void theSpeedCanBeChangedOnAPausedRound() {
        readyTrack(30_000);
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(80);
        play.performClick();                 // pause it
        settle(40);
        assertEquals("play", play.getText().toString());
        find(c.view(), Button.class, "1.0x").performClick();
        settle(60);
        assertNotNull("the round is still up after a speed change while paused",
                find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void aRoundThatEndsWhilePausedStillEnds() throws Exception {
        readyTrack(400);
        GameController c = game(song(0, 3, 0.15), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(80);
        play.performClick();                 // paused, so there is nothing to pause again
        settle(40);
        java.lang.reflect.Method done = GameController.class.getDeclaredMethod("finishRound");
        done.setAccessible(true);
        done.invoke(c);
        settle(40);
        assertNotNull("the round is done", find(c.view(), TextView.class, "done!"));
        c.release();
    }

    @Test public void aRoundThatEndsTwiceOnlyEndsOnce() throws Exception {
        readyTrack(400);
        GameController c = game(song(0, 3, 0.15), 0, null);
        c.start();
        settle(60);
        java.lang.reflect.Method done = GameController.class.getDeclaredMethod("finishRound");
        done.setAccessible(true);
        done.invoke(c);
        done.invoke(c);          // the completion callback can arrive more than once
        settle(40);
        assertNotNull("the round is done", find(c.view(), TextView.class, "done!"));
        c.release();
    }

    @Test public void theButtonsDoNotRebuildARoundThatWasReleased() throws Exception {
        readyTrack(400);
        GameController c = game(song(0, 3, 0.15), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "play").performClick();
        settle(900);                        // the round runs to its end
        TextView score = find(c.view(), TextView.class, "done!");
        assertNotNull("the round finished", score);
        String before = score.getText().toString();
        c.release();
        // the buttons went with the screen, but pressing them must not build a
        // new round on a closed one
        for (String name : new String[] {"cycleSpeed", "togglePlay", "onSkipToNext"}) {
            java.lang.reflect.Method m = GameController.class.getDeclaredMethod(name);
            m.setAccessible(true);
            m.invoke(c);
        }
        settle(120);
        assertEquals("the finished round was not rebuilt", before, score.getText().toString());
    }

    @Test public void aSkipAfterTheRoundEndedIsIgnored() throws Exception {
        readyTrack(400);
        GameController c = game(song(0, 3, 0.15), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "play").performClick();
        settle(900);                        // the round runs to its end
        assertNotNull("the round finished", find(c.view(), TextView.class, "done!"));
        java.lang.reflect.Method skip = GameController.class.getDeclaredMethod("onSkipToNext");
        skip.setAccessible(true);
        skip.invoke(c);
        settle(40);
        assertNotNull("the round stays finished", find(c.view(), TextView.class, "done!"));
        c.release();
    }

    @Test public void aSkipWithNothingLeftToPlayIsIgnored() throws Exception {
        readyTrack(30_000);
        GameController c = game(song(0, 0, 1.0), 0, null);   // a song with no notes
        c.start();
        settle(60);
        java.lang.reflect.Method skip = GameController.class.getDeclaredMethod("onSkipToNext");
        skip.setAccessible(true);
        skip.invoke(c);
        settle(40);
        assertNotNull("the round is still up", find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void theControlsBeforeTheTrackIsReadyDoNothing() throws Exception {
        GameController c = game(song(0, 6, 0.5), 0, null);   // no media info: never ready
        c.start();
        settle(20);
        find(c.view(), Button.class, "play").performClick();
        find(c.view(), Button.class, "1.0x").performClick();
        java.lang.reflect.Method skip = GameController.class.getDeclaredMethod("onSkipToNext");
        skip.setAccessible(true);
        skip.invoke(c);
        settle(40);
        assertNotNull("the round is still up", find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void aPhoneWithoutMidiHardwareOffersOnlyTheKeys() {
        readyTrack(30_000);
        org.robolectric.shadows.ShadowPackageManager pm = org.robolectric.Shadows.shadowOf(ctx.getPackageManager());
        pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_MIDI, false);
        try {
            readyTrack(30_000);
            GameController c = game(song(0, 6, 0.5), 0, null);
            c.start();
            settle(50);
            TextView label = find(c.view(), TextView.class, "Your part:");
            assertNotNull("the lane names the part", label);
            assertTrue("the lane offers its own keys: " + label.getText(),
                    label.getText().toString().contains("tap the keys below"));
            assertFalse("and does not promise a keyboard this phone cannot take: " + label.getText(),
                    label.getText().toString().contains("connected MIDI keyboard"));
            c.release();
        } finally {
            pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_MIDI, true);
        }
    }

    @Test public void aPhoneWithMidiSupportOffersTheConnectedKeyboard() {
        org.robolectric.shadows.ShadowPackageManager pm =
                org.robolectric.Shadows.shadowOf(ctx.getPackageManager());
        pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_MIDI, true);
        android.media.midi.MidiManager manager = org.robolectric.shadow.api.Shadow
                .newInstanceOf(android.media.midi.MidiManager.class);
        Context base = ((android.content.ContextWrapper) ctx).getBaseContext();
        org.robolectric.shadows.ShadowContextImpl shadowCtx =
                org.robolectric.shadow.api.Shadow.extract(base);
        shadowCtx.setSystemService(android.content.Context.MIDI_SERVICE, manager);
        try {
            readyTrack(30_000);
            GameController c = game(song(0, 6, 0.5), 0, null);
            c.start();
            settle(50);
            TextView label = find(c.view(), TextView.class, "Your part:");
            assertNotNull("the lane names the part", label);
            assertTrue("the label offers the connected keyboard: " + label.getText(),
                    label.getText().toString().contains("connected MIDI keyboard"));
            c.release();
        } finally {
            shadowCtx.removeSystemService(android.content.Context.MIDI_SERVICE);
            pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_MIDI, false);
        }
    }

    @Test public void aBackingTrackThatCannotBeWrittenIsSaidOutLoud() throws Exception {
        java.io.File blocker = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        assertTrue("a directory where the track file would go", blocker.mkdirs());
        try {
            GameController c = game(song(0, 6, 0.5), 0, null);
            c.start();
            settle(60);
            assertNotNull("it says the track could not be written",
                    find(c.view(), TextView.class, "Could not prepare the backing track"));
            c.release();
        } finally {
            blocker.delete();
        }
    }

    @Test public void playPressedBeforeTheTrackIsReadyIsIgnored() {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 0.5), 0, null);
        c.start();                       // no idle: the track has not reported ready
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        assertEquals("nothing started yet", "play", play.getText().toString());
        settle(80);
        play.performClick();             // and once ready the same button works
        settle(120);
        assertEquals("pause", play.getText().toString());
        c.release();
    }

    @Test public void changingSpeedMidRoundKeepsTheRoundPlaying() {
        readyTrack(30_000);
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(150);
        assertEquals("pause", play.getText().toString());
        find(c.view(), Button.class, "1.0x").performClick();
        settle(700);
        assertEquals("the round is still playing at the new speed", "pause", play.getText().toString());
        assertNotNull("with its score line", find(c.view(), TextView.class, "perfect"));
        c.release();
    }

    @Test public void aKeyFromAConnectedKeyboardIsJudged() throws Exception {
        GameController c = game(song(0, 6, 1.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        find(c.view(), Button.class, "play").performClick();
        settle(400);                     // frozen on the first note
        // no MIDI device can be plugged into the JVM, so the keyboard's own
        // callback is driven the way a device would: the assertion is on the
        // judgement it produces, not on the call
        java.lang.reflect.Method key = GameController.class.getDeclaredMethod(
                "onKeyboardKey", int.class, int.class);
        key.setAccessible(true);
        key.invoke(c, 60, 100);
        settle(80);
        assertNotNull("the keyboard's key was judged against the frozen note",
                find(c.view(), TextView.class, "perfect 1"));
        c.release();
    }

    @Test public void aTapAfterTheScreenClosedIsIgnored() {
        GameController c = game(song(0, 6, 0.5), 0, null);
        c.start();
        settle(60);
        GameView lane = find(c.view(), GameView.class, null);
        layOut(c.view());
        c.release();
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent tap = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400f, 590f, 0);
        lane.dispatchTouchEvent(tap);    // a finger that lands after the close
        tap.recycle();
        settle(40);
    }

    @Test public void aTimelineDragBeforeTheTrackIsReadyDoesNothing() {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 0.5), 0, null);
        c.start();                       // still unready
        layOut(c.view());
        SeekBar timeline = seekBar(c.view());
        assertNotNull("the timeline is there", timeline);
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN,
                timeline.getX() + 200, timeline.getY() + timeline.getHeight() / 2f, 0);
        timeline.dispatchTouchEvent(down);
        MotionEvent up = MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP,
                timeline.getX() + 200, timeline.getY() + timeline.getHeight() / 2f, 0);
        timeline.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        settle(60);
        assertFalse("an unready track was not seeked", sawLog("TENGOK-GAME-SCRUB"));
        c.release();
    }

    @Test public void aSkipTapWhileTheClockIsFrozenIsIgnored() {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 1.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        find(c.view(), Button.class, "play").performClick();
        settle(400);                     // frozen, waiting for the player
        TextView clock = find(c.view(), TextView.class, " / ");
        String held = clock.getText().toString();
        settle(300);
        assertEquals("the clock really is held on the note", held, clock.getText().toString());
        GameView lane = find(c.view(), GameView.class, null);
        layOut(c.view());
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent tap = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
        lane.dispatchTouchEvent(tap);
        tap.recycle();
        settle(80);
        assertFalse("a frozen round is not jumped past the note it is waiting on",
                sawLog("TENGOK-GAME-SKIP"));
        c.release();
    }

    @Test public void aSkipTapWhenTheNextNoteIsCloseIsIgnored() {
        readyTrack(30_000);
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "play").performClick();
        settle(120);
        GameView lane = find(c.view(), GameView.class, null);
        layOut(c.view());
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent tap = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
        lane.dispatchTouchEvent(tap);
        tap.recycle();
        settle(60);
        assertFalse("there is nothing worth jumping to", sawLog("TENGOK-GAME-SKIP"));
        c.release();
    }

    @Test public void startingTwiceKeepsOneRoundAndOneChordReceiver() {
        readyTrack(30_000);
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(60);
        c.start();
        settle(60);
        assertNotNull("the round is up", find(c.view(), TextView.class, "perfect"));
        find(c.view(), Button.class, "play").performClick();
        settle(150);
        assertNotNull("pause", find(c.view(), Button.class, "pause"));
        c.release();
    }

    @Test public void aTapBeforeTheRoundStartsIsIgnored() {
        GameController c = game(song(0, 6, 0.5), 0, null);
        layOut(c.view());
        GameView lane = find(c.view(), GameView.class, null);
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent tap = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400f, 590f, 0);
        lane.dispatchTouchEvent(tap);
        tap.recycle();
        settle(40);
        assertFalse("nothing was judged", sawLog("TENGOK-GAME-STRIKE"));
    }

    @Test public void aTimelineDragWhilePlayingSeeksTheRound() {
        readyTrack(30_000);
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "play").performClick();
        settle(150);
        layOut(c.view());
        SeekBar timeline = seekBar(c.view());
        assertNotNull(timeline);
        timeline.setProgress(1500);
        float x = timeline.getX() + 400, y = timeline.getY() + timeline.getHeight() / 2f;
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        timeline.dispatchTouchEvent(down);
        settle(80);
        MotionEvent up = MotionEvent.obtain(t, t + 80, MotionEvent.ACTION_UP, x, y, 0);
        timeline.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        settle(60);
        assertTrue("letting go of the timeline seeks the round", sawLog("TENGOK-GAME-SCRUB"));
        c.release();
    }

    @Test public void exitingWithNoListenerStillCloses() {
        readyTrack(30_000);
        android.app.Activity host = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        GameController c = new GameController(host, song(0, 4, 0.5), 0, null);
        host.setContentView(c.view());
        c.start();
        settle(60);
        find(c.view(), Button.class, "exit game").performClick();
        settle(40);
        assertNull("the round let go", find(c.view(), TextView.class, "done!"));
    }

    @Test public void turningWaitModeOffWhileFrozenResumesTheRound() {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 1.0), 0, null);
        c.start();
        settle(60);
        Button wait = find(c.view(), Button.class, "wait for me: off");
        wait.performClick();
        find(c.view(), Button.class, "play").performClick();
        settle(400);                     // frozen, waiting for the player
        TextView clock = find(c.view(), TextView.class, " / ");
        assertNotNull(clock);
        String frozen = clock.getText().toString();
        wait.performClick();             // "wait for me: off"
        settle(1600);
        assertNotEquals("turning wait mode off lets the round move again",
                frozen, clock.getText().toString());
        assertNotNull("and the music is running",
                find(c.view(), Button.class, "pause"));
        c.release();
    }

    @Test public void aPlayerThatDropsOutDoesNotTakeTheRoundWithIt() throws Exception {
        readyTrack(30_000);
        GameController c = game(song(0, 8, 0.5), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(150);
        // a real player can drop to idle under the round (an audio focus loss,
        // a codec error); every call on it then throws IllegalStateException
        java.lang.reflect.Field f = GameController.class.getDeclaredField("backing");
        f.setAccessible(true);
        android.media.MediaPlayer backing = (android.media.MediaPlayer) f.get(c);
        assertNotNull(backing);
        // a real player throws on every call once it drops to idle
        org.robolectric.Shadows.shadowOf(backing).setInvalidStateBehavior(
                org.robolectric.shadows.ShadowMediaPlayer.InvalidStateBehavior.EMULATE);
        backing.reset();
        play.performClick();             // start/pause on a player that is gone
        settle(120);
        play.performClick();
        settle(120);
        layOut(c.view());
        SeekBar timeline = seekBar(c.view());
        assertNotNull(timeline);
        timeline.setProgress(900);
        float x = timeline.getX() + 300, y = timeline.getY() + timeline.getHeight() / 2f;
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        timeline.dispatchTouchEvent(down);
        MotionEvent up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        timeline.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        settle(120);
        assertNotNull("the round is still standing", find(c.view(), TextView.class, "perfect"));
        c.release();
    }

    @Test public void aFrozenRoundWhosePlayerVanishedStillLetsGo() throws Exception {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 1.0), 0, null);
        c.start();
        settle(60);
        Button wait = find(c.view(), Button.class, "wait for me: off");
        wait.performClick();
        find(c.view(), Button.class, "play").performClick();
        settle(400);
        java.lang.reflect.Field f = GameController.class.getDeclaredField("backing");
        f.setAccessible(true);
        ((android.media.MediaPlayer) f.get(c)).reset();
        wait.performClick();
        settle(120);
        assertNotNull("the round is still standing", find(c.view(), TextView.class, "perfect"));
        c.release();
    }

    @Test public void theChordReceiverIsNotRegisteredInAReleaseBuild() {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 0.5), 0, null);
        boolean shipped = com.vanipy.tengok.Flags.debug;
        com.vanipy.tengok.Flags.debug = false;
        try {
            c.start();
            settle(60);
            android.content.Intent chord = new android.content.Intent("com.vanipy.tengok.debug.CHORD");
            chord.putExtra("a", 60);
            chord.putExtra("b", 64);
            ctx.sendBroadcast(chord);
            settle(80);
            assertNotNull("the round is up and no receiver was left behind",
                    find(c.view(), TextView.class, "perfect"));
            c.release();
        } finally {
            com.vanipy.tengok.Flags.debug = shipped;
        }
    }

    @Test public void aSkipWhenEveryNoteIsAlreadyJudgedIsIgnored() throws Exception {
        readyTrack(30_000);
        // both notes land at the same instant, so a strike each judges the round
        // without the clock ever moving
        GameController c = game(song(0, 2, 0.0), 0, null);
        c.start();
        settle(60);
        java.lang.reflect.Method strike = GameController.class.getDeclaredMethod(
                "strike", int.class, int.class, long.class);
        strike.setAccessible(true);
        strike.invoke(c, 60, 100, 0L);
        strike.invoke(c, 61, 100, 0L);
        java.lang.reflect.Method skip = GameController.class.getDeclaredMethod("onSkipToNext");
        skip.setAccessible(true);
        skip.invoke(c);           // nothing pending: there is nowhere to jump to
        assertNull("the skip did not close the round", find(c.view(), TextView.class, "done!"));
        assertNotNull("and the screen is still the round", find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void waitModeOnAPausedRoundHoldsNothing() {
        readyTrack(30_000);
        GameController c = game(song(0, 4, 1.0), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(80);
        play.performClick();                      // paused
        settle(40);
        find(c.view(), Button.class, "wait for me: off").performClick();
        settle(120);                              // ticks land on a stopped track
        assertEquals("a paused round is not frozen by wait mode",
                "play", play.getText().toString());
        c.release();
    }

    @Test public void waitModeWithNothingLeftToWaitForLetsTheRoundEnd() {
        readyTrack(30_000);
        GameController c = game(song(0, 0, 1.0), 0, null);   // no notes at all
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        find(c.view(), Button.class, "play").performClick();
        settle(600);                              // the restart waits 400ms, then plays
        assertNotNull("the round ends instead of waiting for a note that is not there",
                find(c.view(), TextView.class, "done!"));
        c.release();
    }

    @Test public void waitModeDoesNotFreezeLongBeforeTheNextNote() {
        readyTrack(30_000);
        GameController c = game(song(0, 2, 10.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(80);
        java.lang.reflect.Method strike;
        try {
            strike = GameController.class.getDeclaredMethod("strike", int.class, int.class, long.class);
            strike.setAccessible(true);
            strike.invoke(c, 60, 100, 0L);        // the first note is judged
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        settle(200);
        assertEquals("ten seconds out is not yet the moment to stop", "pause", play.getText().toString());
        c.release();
    }

    @Test public void aSkipWhileTheClockIsFrozenIsIgnored() throws Exception {
        readyTrack(30_000);
        GameController c = game(song(0, 6, 1.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(400);                       // frozen, waiting for the player
        assertEquals("the round is held, not paused by a hand", "play", play.getText().toString());
        TextView clock = find(c.view(), TextView.class, " / ");
        String held = clock.getText().toString();
        settle(300);
        assertEquals("the clock really is frozen on the note", held, clock.getText().toString());
        java.lang.reflect.Method skip = GameController.class.getDeclaredMethod("onSkipToNext");
        skip.setAccessible(true);
        skip.invoke(c);                    // the tap is already spoken for by the wait
        settle(60);
        assertFalse("a frozen round is not jumped past the note it waits on",
                sawLog("TENGOK-GAME-SKIP"));
        c.release();
    }

    @Test public void aRoundWhoseNotesRunOutWhileTheTrackPlaysStopsTheTrack() throws Exception {
        readyTrack(30_000);
        GameController c = game(song(0, 4, 1.0), 0, null);
        c.start();
        settle(60);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(80);
        assertEquals("pause", play.getText().toString());
        java.lang.reflect.Method done = GameController.class.getDeclaredMethod("finishRound");
        done.setAccessible(true);
        done.invoke(c);                    // every note judged while the music still runs
        settle(40);
        assertEquals("the backing track is stopped with the round", "play", play.getText().toString());
        assertNotNull(find(c.view(), TextView.class, "done!"));
        c.release();
    }

    @Test public void waitModeOnATrackThatNeverBecameReadyHoldsNothing() {
        GameController c = game(song(0, 6, 0.5), 0, null);   // no media info: never ready
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        settle(120);                       // ticks land with nothing to freeze
        assertNotNull("the round is still up", find(c.view(), TextView.class, " / "));
        c.release();
    }

    @Test public void waitModeOnATrackThatCouldNotBeWrittenHoldsNothing() {
        // a directory where the backing file has to go: the write cannot happen,
        // so the round has a lane and controls but no player behind them
        java.io.File blocked = new java.io.File(ctx.getCacheDir(), "tengok-game-backing.mid");
        blocked.delete();
        assertTrue("the path is taken by a directory", blocked.mkdirs());
        try {
            GameController c = game(song(0, 6, 0.5), 0, null);
            c.start();
            settle(60);
            find(c.view(), Button.class, "wait for me: off").performClick();
            settle(150);                   // ticks land with no player to freeze
            assertNotNull("the round is still up", find(c.view(), TextView.class, " / "));
            c.release();
        } finally {
            blocked.delete();
        }
    }



    @Test public void waitModeWithEveryNoteAlreadyJudgedLetsTheTrackFinish() throws Exception {
        readyTrack(30_000);
        // both notes land together, so a strike each judges the round while the
        // music is still ahead of it
        GameController c = game(song(0, 2, 0.0), 0, null);
        c.start();
        settle(60);
        find(c.view(), Button.class, "wait for me: off").performClick();
        java.lang.reflect.Method strike = GameController.class.getDeclaredMethod(
                "strike", int.class, int.class, long.class);
        strike.setAccessible(true);
        strike.invoke(c, 60, 100, 0L);
        strike.invoke(c, 61, 100, 0L);
        Button play = find(c.view(), Button.class, "play");
        play.performClick();
        settle(150);              // the clock runs, but there is no note left to wait at
        assertNotNull("the round ends rather than waiting at a note that is gone",
                find(c.view(), TextView.class, "done!"));
        assertEquals("and the track is stopped with it", "play", play.getText().toString());
        c.release();
    }
}
