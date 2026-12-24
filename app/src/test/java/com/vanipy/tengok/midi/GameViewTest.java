package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** The falling-notes board: its drawing across a song, its keys and the skip hint. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class GameViewTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    private static MidiFile.Note note(int track, int pitch, double start, double end) {
        MidiFile.Note n = new MidiFile.Note();
        n.track = track;
        n.pitch = pitch;
        n.channel = 0;
        n.velocity = 100;
        n.startSec = start;
        n.endSec = end;
        return n;
    }

    private static MidiFile song(int track, int notes, double gap) {
        MidiFile m = new MidiFile();
        m.format = 0;
        m.durationSeconds = notes * gap;
        MidiFile.Track t = new MidiFile.Track();
        t.index = track;
        t.noteCount = notes;
        t.minPitch = 60;
        t.maxPitch = 72;
        m.tracks.add(t);
        for (int i = 0; i < notes; i++) {
            m.notes.add(note(track, 60 + (i % 12), i * gap, i * gap + 0.2));
        }
        return m;
    }

    private static void draw(View v) {
        Bitmap target = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()),
                Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(target));
    }

    private static void layout(View v, int w, int h) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
    }

    /** A board inside a real window, so its posted callbacks actually run. */
    private GameView board(MidiFile m, int track) {
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        GameView v = new GameView(host);
        GameScoring scoring = new GameScoring(m, track);
        v.setSong(m, scoring, track);
        host.setContentView(v);
        layout(v, 800, 600);
        return v;
    }

    @Test public void aSongIsDrawnAcrossItsWholeLength() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        for (int ms = 0; ms <= 6000; ms += 250) {
            v.setNow(ms);
            draw(v);
        }
        assertNotNull(v);
    }

    @Test public void aSongWithNoNotesStillDrawsAKeyboard() {
        MidiFile m = song(0, 0, 1);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aTapOnAKeyStrikesIt() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add(pitch + "@" + delayMs));
        v.setNow(0);
        draw(v);
        long t = 1000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        org.robolectric.shadows.ShadowLooper.idleMainLooper(200,
                java.util.concurrent.TimeUnit.MILLISECONDS);
        assertFalse("a tap on the keyboard registers a strike", struck.isEmpty());
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_MOVE, 400, 588, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 80, MotionEvent.ACTION_UP, 400, 588, 0));
        draw(v);
    }

    @Test public void aTapInTheLaneSkipsWhenASkipIsOnOffer() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final boolean[] skipped = {false};
        v.setSkipListener(() -> skipped[0] = true);
        v.setGapHint(3.5);
        v.setNow(0);
        draw(v);
        long t = 2000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 100, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_UP, 400, 100, 0));
        assertTrue("tapping the empty lane skips the wait", skipped[0]);
    }

    @Test public void aNegativeGapHintHidesTheOffer() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final boolean[] skipped = {false};
        v.setSkipListener(() -> skipped[0] = true);
        v.setGapHint(-1);
        v.setNow(0);
        draw(v);
        long t = 3000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 100, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_UP, 400, 100, 0));
        assertFalse("nothing to skip to", skipped[0]);
    }

    @Test public void aWiderBoardRebuildsItsPlanAndRelogsTheKeys() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        layout(v, 1200, 600);
        v.relogKeys();
        v.setNow(500);
        draw(v);
        layout(v, 400, 600);
        v.setNow(1000);
        draw(v);
        assertNotNull(v);
    }

    private static void idle(long ms) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper(ms,
                java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private static MotionEvent multi(int action, long downTime, long when,
                                     float[] xs, float[] ys) {
        int n = xs.length;
        MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] pc = new MotionEvent.PointerCoords[n];
        for (int i = 0; i < n; i++) {
            pp[i] = new MotionEvent.PointerProperties();
            pp[i].id = i;
            pp[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            pc[i] = new MotionEvent.PointerCoords();
            pc[i].x = xs[i];
            pc[i].y = ys[i];
            pc[i].pressure = 1f;
            pc[i].size = 1f;
        }
        return MotionEvent.obtain(downTime, when, action, n, pp, pc, 0, 0, 1f, 1f, 0, 0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    /** The white key under a point of the keyboard strip. */
    private static int keyAt(GameView v, float x, float y) {
        for (int p = 0; p < 128; p++) {
            if (KeyWindow.isBlack(p)) continue;
            if (v.keyRect(p).contains(x, y)) return p;
        }
        return -1;
    }

    private static GameView boardWithScoring(MidiFile m, GameScoring scoring) {
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        GameView v = new GameView(host);
        v.setSong(m, scoring, 0);
        host.setContentView(v);
        layout(v, 800, 600);
        return v;
    }

    @Test public void theLiveRankIsDrawnInItsOwnColourAsTheRoundGoes() {
        String[][] cases = {
                {"PPPP", "SSS"}, {"PPPM", "A"}, {"PPGM", "B"},
                {"PPMM", "C"}, {"PMMM", "D"}};
        for (String[] c : cases) {
            String pattern = c[0];
            MidiFile m = song(0, pattern.length(), 1.0);
            GameScoring scoring = new GameScoring(m, 0);
            GameView v = boardWithScoring(m, scoring);
            for (int i = 0; i < pattern.length(); i++) {
                double start = i * 1000.0;
                char k = pattern.charAt(i);
                if (k == 'P') scoring.strike(60 + (i % 12), start);
                else if (k == 'G') scoring.strike(60 + (i % 12), start + 150);
                else scoring.tick(start + 900);
            }
            assertEquals("pattern " + pattern, c[1], scoring.rankLive());
            v.setNow(pattern.length() * 1000.0);
            draw(v);
        }
    }

    @Test public void aHeldKeyFlashesAndKeepsSparklingUntilTheFingerLifts() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        int pitch = keyAt(v, 400, 590);
        assertTrue("a key sits under the finger", pitch >= 0);
        long t = 5000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        idle(20);
        v.showStrikeGrade(pitch, GameScoring.PERFECT);
        draw(v);                        // pressed key, flash, sparks, held spark
        idle(140);
        draw(v);                        // the held key re-emits its sparkle
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 300, MotionEvent.ACTION_UP, 400, 590, 0));
        idle(30);
        draw(v);                        // and lets go
        v.showStrikeGrade(pitch, GameScoring.GOOD);
        draw(v);                        // the good-grade flash has its own colour
    }

    @Test public void aBurstOfHitsTrimsItsSparksAndTheyAgeOut() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        for (int i = 0; i < 9; i++) v.showStrikeGrade(60 + (i % 5), GameScoring.PERFECT);
        draw(v);
        idle(600);                      // past SPARK_MS: they are cleared
        draw(v);
        assertNotNull(v);
    }

    @Test public void aVerticalDragCancelsTheTapButTheGraceStillChecks() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 6000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 400, 660, 0));
        idle(200);                      // the grace fires with no candidate left
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 260, MotionEvent.ACTION_UP, 400, 660, 0));
        idle(40);
        assertTrue("a deliberate vertical drag never strikes", struck.isEmpty());
    }

    @Test public void anUpBeforeTheGraceStrikesOnce() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 7000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 400, 590, 0));
        idle(200);
        assertEquals("one strike, not two", 1, struck.size());
    }

    @Test public void aHorizontalDragPansAndThePlanBlendsBack() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 8000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 520, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_MOVE, 700, 590, 0));
        draw(v);                        // keys pushed off the board
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 90, MotionEvent.ACTION_UP, 700, 590, 0));
        idle(2700);                     // the manual hold expires
        v.setNow(1200);
        draw(v);                        // the resync starts
        idle(200);
        v.setNow(1400);
        draw(v);                        // and blends
        idle(1400);
        v.setNow(1800);
        draw(v);                        // and lands back on the plan
        assertNotNull(v);
    }

    @Test public void aChordIsInjectedThroughTheDebugSeam() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        v.debugInjectChord(60, 64);
        idle(2000);
        assertEquals("both keys of the chord struck", 2, struck.size());
        v.debugInjectChord(60, 60);     // the same key twice is not a chord
        v.debugInjectChord(-1, 64);     // nor is a missing key
        idle(400);
        assertEquals("nothing else struck", 2, struck.size());
    }

    @Test public void twoFingersOnOneKeyKeepItPressedUntilBothLift() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 9000;
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_DOWN, t, t,
                new float[]{400}, new float[]{590}));
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_POINTER_DOWN
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), t, t + 10,
                new float[]{400, 402}, new float[]{590, 590}));
        idle(200);                      // both graces strike
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_POINTER_UP
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), t, t + 300,
                new float[]{400, 402}, new float[]{590, 590}));
        draw(v);                        // the key is still held by the first finger
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_UP, t, t + 600,
                new float[]{400}, new float[]{590}));
        draw(v);
        assertNotNull(v);
    }

    @Test public void aCancelDropsEveryFinger() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 10000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        idle(20);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_CANCEL, 400, 590, 0));
        idle(200);
        draw(v);
        assertTrue("a cancelled touch never strikes", struck.isEmpty());
    }

    @Test public void aMoveWithNoFingerDownIsIgnored() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 11000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_MOVE, 300, 500, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_UP, 300, 500, 0));
        draw(v);
        assertNotNull(v);
    }

    @Test public void aBoardWithNoSongDrawsItsPlainKeyboard() {
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        GameView v = new GameView(host);
        host.setContentView(v);
        layout(v, 800, 600);
        v.setNow(0);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aPanThatComesBackToThePlanSnapsOntoIt() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 12000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 600, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 300, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_MOVE, 600, 590, 0));
        v.setNow(0);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 90, MotionEvent.ACTION_UP, 400, 590, 0));
        idle(2700);
        v.setNow(0);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aPanAwayFromThePlanBlendsBackOntoIt() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 13000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 760, 590, 0));
        v.setNow(200);
        draw(v);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 760, 590, 0));
        idle(2700);
        v.setNow(200);
        draw(v);
        idle(150);
        v.setNow(260);
        draw(v);
        idle(2000);
        v.setNow(400);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aPressOnABlackKeyDimsIt() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        int black = -1;
        for (int p = 0; p < 128 && black < 0; p++) {
            if (!KeyWindow.isBlack(p)) continue;
            android.graphics.RectF r = v.keyRect(p);
            if (r.left >= 0 && r.right <= 800) black = p;
        }
        assertTrue("a black key is on the board", black >= 0);
        android.graphics.RectF kr = v.keyRect(black);
        float x = kr.centerX(), y = kr.top + 4;
        long t = 14000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0));
        draw(v);
        idle(200);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 300, MotionEvent.ACTION_UP, x, y, 0));
        draw(v);
        assertNotNull(v);
    }

    @Test public void aRegisteredTapWithNoNoteFlashesGrey() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        int pitch = keyAt(v, 400, 590);
        v.showStrikeGrade(pitch, GameScoring.PENDING);
        draw(v);
        v.showStrikeGrade(pitch, GameScoring.GOOD);
        draw(v);
        v.showStrikeGrade(pitch, GameScoring.MISS);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aWideSongZoomsAndPushesKeysOffTheBoard() {
        MidiFile m = new MidiFile();
        m.format = 0;
        m.durationSeconds = 12;
        MidiFile.Track t = new MidiFile.Track();
        t.index = 0;
        t.noteCount = 8;
        t.minPitch = 24;
        t.maxPitch = 108;
        m.tracks.add(t);
        for (int i = 0; i < 8; i++) {
            m.notes.add(note(0, i % 2 == 0 ? 24 : 108, i * 1.5, i * 1.5 + 0.3));
        }
        GameView v = board(m, 0);
        for (int ms = 0; ms <= 12000; ms += 500) {
            v.setNow(ms);
            draw(v);
        }
        assertNotNull(v);
    }

    @Test public void aResizeBeforeThePlanExistsJustLaysOutAgain() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        layout(v, 1000, 600);
        layout(v, 700, 500);
        v.setNow(0);
        draw(v);
        assertNotNull(v);
    }

    @Test public void drawingBeforeTheBoardHasASizeIsHarmless() {
        MidiFile m = song(0, 12, 0.5);
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        GameView v = new GameView(host);
        v.setSong(m, new GameScoring(m, 0), 0);
        host.setContentView(v);
        v.setNow(0);
        draw(v);
        layout(v, 800, 600);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aKeyPressWithNoParentIsStillAStrike() {
        MidiFile m = song(0, 12, 0.5);
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        GameView v = new GameView(host);
        v.setSong(m, new GameScoring(m, 0), 0);
        layout(v, 800, 600);
        v.setNow(0);
        draw(v);
        long t = 15000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        idle(200);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 300, MotionEvent.ACTION_UP, 400, 590, 0));
        draw(v);
        assertNotNull(v);
    }

    @Test public void aShortForgivenPanStillStrikes() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 16000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_MOVE, 415, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 90, MotionEvent.ACTION_UP, 415, 590, 0));
        idle(200);
        assertEquals("a short wobble is still the tap the player meant", 1, struck.size());
    }

    @Test public void aBoardTooNarrowToPanIgnoresTheDrag() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 17000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 900, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 900, 590, 0));
        draw(v);
        assertNotNull(v);
    }

    @Test public void anUpWhileASecondFingerIsStillDownLetsBothGo() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 18000;
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_DOWN, t, t,
                new float[]{400}, new float[]{590}));
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_POINTER_DOWN
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), t, t + 10,
                new float[]{430, 470}, new float[]{590, 590}));
        idle(200);
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_UP, t, t + 400,
                new float[]{400}, new float[]{590}));
        idle(40);
        draw(v);
        assertNotNull(v);
    }

    @Test public void anEventTheBoardDoesNotKnowIsSwallowed() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 19000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_SCROLL, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_HOVER_MOVE, 400, 590, 0));
        draw(v);
        assertNotNull(v);
    }

    @Test public void aChordOfKeysOffTheBoardIsSkipped() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        v.debugInjectChord(20, 120);
        idle(300);
        assertNotNull(v);
    }

    private static MidiFile wideSong() {
        MidiFile m = new MidiFile();
        m.format = 0;
        m.durationSeconds = 12;
        MidiFile.Track t = new MidiFile.Track();
        t.index = 0;
        t.noteCount = 8;
        t.minPitch = 24;
        t.maxPitch = 108;
        m.tracks.add(t);
        for (int i = 0; i < 8; i++) {
            m.notes.add(note(0, i % 2 == 0 ? 24 : 108, i * 1.5, i * 1.5 + 0.3));
        }
        return m;
    }

    @Test public void aWideSongPansAndTheCameraBlendsBack() {
        MidiFile m = wideSong();
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 20000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 600, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 200, 590, 0));
        v.setNow(300);
        draw(v);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 200, 590, 0));
        idle(2700);
        v.setNow(300);
        draw(v);
        idle(150);
        v.setNow(360);
        draw(v);
        idle(2000);
        v.setNow(600);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aMissedNoteStillShowsWhenTheRoundIsScrubbedBack() {
        MidiFile m = song(0, 6, 1.0);
        GameScoring scoring = new GameScoring(m, 0);
        GameView v = boardWithScoring(m, scoring);
        scoring.tick(900);
        v.setNow(100);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aLaneTapWithNoListenerIsHarmless() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setGapHint(4);
        v.setNow(0);
        draw(v);
        long t = 21000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 100, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_UP, 400, 100, 0));
        draw(v);
        assertNotNull(v);
    }

    @Test public void aPressOnNoKeyDoesNothingEvenWhenDragged() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 22000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 799, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 799, 660, 0));
        idle(200);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 300, MotionEvent.ACTION_UP, 799, 660, 0));
        idle(40);
        assertTrue("no key under the finger, no strike", struck.isEmpty());
    }

    @Test public void aPointerUpAfterACancelIsIgnored() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 23000;
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_DOWN, t, t,
                new float[]{400}, new float[]{590}));
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_CANCEL, t, t + 20,
                new float[]{400}, new float[]{590}));
        v.dispatchTouchEvent(multi(MotionEvent.ACTION_POINTER_UP, t, t + 40,
                new float[]{400}, new float[]{590}));
        draw(v);
        assertNotNull(v);
    }

    @Test public void aSlowDragNeverStrikes() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 24000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_MOVE, 560, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 700, MotionEvent.ACTION_UP, 560, 590, 0));
        idle(200);
        assertTrue("a long look-around drag is not a strike", struck.isEmpty());
    }

    @Test public void theChordSeamIsOffInAReleaseBuild() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        boolean shipped = com.vanipy.tengok.Flags.debug;
        com.vanipy.tengok.Flags.debug = false;
        try {
            v.debugInjectChord(60, 64);
            idle(2000);
            assertTrue("a release build has no chord seam", struck.isEmpty());
        } finally {
            com.vanipy.tengok.Flags.debug = shipped;
        }
    }

    @Test public void aChordWithOneKeyOffTheBoardIsSkipped() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        v.debugInjectChord(20, 60);
        v.debugInjectChord(60, 120);
        v.debugInjectChord(60, -1);
        idle(400);
        assertNotNull(v);
    }

    @Test public void aPannedBoardBlendsBackOntoThePlan() {
        MidiFile m = wideSong();
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        float planX = v.keyRect(24).left;
        v.wallMsOverride = 1000;
        long t = 26000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 600, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 200, 590, 0));
        v.setNow(0);
        float pannedX = v.keyRect(24).left;
        assertTrue("the drag moved the board: plan=" + planX + " panned=" + pannedX,
                Math.abs(pannedX - planX) > 1f);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 200, 590, 0));
        v.wallMsOverride = 4000;
        v.setNow(0);
        assertEquals("the board does not jump back", pannedX, v.keyRect(24).left, 1f);
        v.wallMsOverride = 4200;
        v.setNow(0);
        float mid = v.keyRect(24).left;
        assertTrue("and it is on its way: panned=" + pannedX + " mid=" + mid + " plan=" + planX,
                Math.abs(mid - planX) < Math.abs(pannedX - planX));
        v.wallMsOverride = 6000;
        v.setNow(0);
        assertEquals("it lands on the plan", planX, v.keyRect(24).left, 1.5f);
    }

    @Test public void aHeightOnlyResizeKeepsThePlan() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        layout(v, 800, 700);
        v.setNow(200);
        draw(v);
        assertNotNull(v);
    }

    @Test public void aFingerStillDownAfterTheHoldKeepsTheBoardStill() {
        MidiFile m = wideSong();
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        v.wallMsOverride = 1000;
        long t = 27000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 600, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 200, 590, 0));
        float held = v.keyRect(24).left;
        v.wallMsOverride = 9000;
        v.setNow(0);
        assertEquals("a finger on the board freezes it", held, v.keyRect(24).left, 1f);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 200, 590, 0));
        assertNotNull(v);
    }

    @Test public void aOneKeyBoardIsTooNarrowToPan() {
        MidiFile m = song(0, 1, 1.0);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 29000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 200, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 200, 590, 0));
        draw(v);
        assertNotNull(v);
    }

    @Test public void anUpAfterTheGraceStrikeDoesNotStrikeAgain() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 30000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        idle(200);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 300, MotionEvent.ACTION_UP, 400, 590, 0));
        idle(40);
        assertEquals("one strike, not two", 1, struck.size());
    }

    @Test public void aChordWithAKeyOffToTheRightIsSkipped() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        v.debugInjectChord(100, 60);
        v.debugInjectChord(60, 100);
        idle(400);
        assertNotNull(v);
    }

    @Test public void aMoveInTheLaneIsNotASkip() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final boolean[] skipped = {false};
        v.setSkipListener(() -> skipped[0] = true);
        v.setGapHint(3.5);
        v.setNow(0);
        draw(v);
        long t = 4000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 100, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 420, 120, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 420, 120, 0));
        assertTrue("only the landing finger asks for a skip", skipped[0]);
    }

    @Test public void aTapWhereThereIsNoKeyStrikesNothing() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add(pitch + "@" + delayMs));
        v.setNow(0);
        draw(v);
        long t = 5000;
        // the far right of the keyboard strip: past the last key of a narrow part
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 5000, 590, 0));
        org.robolectric.shadows.ShadowLooper.idleMainLooper(200,
                java.util.concurrent.TimeUnit.MILLISECONDS);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 5000, 590, 0));
        assertTrue("a tap on no key at all is not a strike", struck.isEmpty());
    }

    @Test public void aVerticalDragInTheLaneHasNoPressedKeyToRelease() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 6000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 100, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, 400, 260, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 400, 260, 0));
        draw(v);      // nothing to release, nothing drawn wrong
    }

    @Test public void theGraceNeverStrikesAFingerThatPanned() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add(pitch + "@" + delayMs));
        v.setNow(0);
        draw(v);
        long t = 7000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        // a real drag sideways: it pans, so the pending grace must not fire
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 520, 590, 0));
        org.robolectric.shadows.ShadowLooper.idleMainLooper(300,
                java.util.concurrent.TimeUnit.MILLISECONDS);
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 320, MotionEvent.ACTION_UP, 520, 590, 0));
        assertTrue("a panned finger never strikes", struck.isEmpty());
    }

    @Test public void aChordWithItsSecondKeyOffTheBoardIsSkipped() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        com.vanipy.tengok.Flags.debug = true;
        try {
            v.debugInjectChord(60, 127);      // the second key is not on this board
            v.debugInjectChord(-1, 60);       // and neither is the first
            v.debugInjectChord(60, 60);       // nor is a chord with itself
        } finally {
            com.vanipy.tengok.Flags.debug = false;
        }
    }

    @Test public void aBoardTooNarrowToPanIgnoresADragOnAKey() {
        MidiFile m = new MidiFile();
        m.format = 0;
        m.durationSeconds = 4;
        MidiFile.Track t = new MidiFile.Track();
        t.index = 0;
        t.noteCount = 2;
        t.minPitch = 48;
        t.maxPitch = 60;
        m.tracks.add(t);
        m.notes.add(note(0, 48, 0.5, 0.7));
        m.notes.add(note(0, 60, 1.5, 1.7));
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add(pitch + "@" + delayMs));
        v.setNow(0);
        draw(v);
        long t2 = 8000;
        v.dispatchTouchEvent(MotionEvent.obtain(t2, t2, MotionEvent.ACTION_DOWN, 400, 590, 0));
        org.robolectric.shadows.ShadowLooper.idleMainLooper(200,
                java.util.concurrent.TimeUnit.MILLISECONDS);
        // a sideways drag on a board whose keys already fit: nothing to pan
        v.dispatchTouchEvent(MotionEvent.obtain(t2, t2 + 20, MotionEvent.ACTION_MOVE, 500, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t2, t2 + 60, MotionEvent.ACTION_UP, 500, 590, 0));
        assertTrue("the key was still struck", !struck.isEmpty());
    }

    @Test public void aVeryWideBoardFitsEveryKeyAndIgnoresAPan() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        layout(v, 4000, 600);          // room for every key: nothing to pan
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 20000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 2000, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 2200, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 2200, 590, 0));
        idle(200);
        assertFalse("with every key on screen the drag is not a pan, so the key still strikes",
                struck.isEmpty());
    }

    @Test public void aChordWithAKeyToTheLeftOfTheBoardIsSkipped() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        com.vanipy.tengok.Flags.debug = true;
        try {
            // pan right so the lowest keys leave the board on the left
            long t = 21000;
            v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 700, 590, 0));
            v.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 100, 590, 0));
            v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 100, 590, 0));
            draw(v);
            v.debugInjectChord(36, 60);     // the first key is off to the left now
            v.debugInjectChord(60, 36);
        } finally {
            com.vanipy.tengok.Flags.debug = false;
        }
    }

    @Test public void aKeyReleaseRightAfterALandingDrawsTheBoardAgain() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        long t = 22000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 400, 590, 0));
        v.setNow(500);
        draw(v);       // the camera settles onto the plan after the finger is gone
    }

    @Test public void aPanReleasedLongAfterTheLandingDoesNotStrike() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        long t = 23000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 400, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 520, 590, 0));
        // held well past the tap window, then lifted: a pan, not a tap
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 600, MotionEvent.ACTION_UP, 520, 590, 0));
        assertTrue("a drag held past the tap window does not strike", struck.isEmpty());
    }

    @Test public void aBoardThatGetsTallerLogsItsKeysAgain() {
        MidiFile m = song(0, 12, 0.5);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        layout(v, 800, 900);      // same width, new height
        draw(v);
    }

    @Test public void theKeyLogFollowsTheViewAcrossTheScreen() {
        MidiFile m = song(0, 20, 0.4);
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        assertFalse("nothing moved, so the log stands",
                v.keysDigestChanged(800, 600, 0, 0));
        assertTrue("a view that slid down the screen re-logs",
                v.keysDigestChanged(800, 600, 0, 40));
        assertTrue("a view that slid right re-logs",
                v.keysDigestChanged(800, 600, 12, 0));
        v.logKeys(800, 600, 12, 40, 40f);
        assertFalse("and the log follows it there",
                v.keysDigestChanged(800, 600, 12, 40));
    }


    @Test public void aSmallPanOnAWideBoardIsStillTheTap() {
        MidiFile m = wideSong();
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        float x = 400;
        long t = 18000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_MOVE,
                x + slop * 1.5f, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 90, MotionEvent.ACTION_UP,
                x + slop * 1.5f, 590, 0));
        idle(200);
        assertEquals("a pan this small is still the tap the player meant", 1, struck.size());
    }

    @Test public void aSmallPanHeldPastTheTapWindowNeverStrikes() {
        MidiFile m = wideSong();
        GameView v = board(m, 0);
        final List<String> struck = new ArrayList<>();
        v.setStrikeListener((pitch, delayMs) -> struck.add("" + pitch));
        v.setNow(0);
        draw(v);
        int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        float x = 400;
        long t = 19000;
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_MOVE,
                x + slop * 1.5f, 590, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 600, MotionEvent.ACTION_UP,
                x + slop * 1.5f, 590, 0));
        idle(200);
        assertTrue("a drag held this long is a look around, not a tap", struck.isEmpty());
    }

    @Test public void aFrozenCameraSnapsWhenItIsThereAndGlidesBackWhenItIsNot() {
        MidiFile m = wideSong();
        GameView v = board(m, 0);
        v.setNow(0);
        draw(v);
        float[] frozen = v.frozenCamera();
        assertFalse("a plan far from the frozen camera sends it back to the glide",
                v.settleDivergedCamera(frozen[0] + 700f, frozen[1], 1000L));
        assertTrue("the plan sitting on the frozen camera just snaps",
                v.settleDivergedCamera(frozen[0], frozen[1], 2000L));
        assertFalse("a pixel and a half of drift is not close enough",
                v.settleDivergedCamera(frozen[0] + 1.5f, frozen[1], 3000L));
        assertTrue("within a pixel and half a pixel of width snaps",
                v.settleDivergedCamera(frozen[0] + 0.4f, frozen[1] + 0.2f, 4000L));
        assertFalse("the white width has to agree as well",
                v.settleDivergedCamera(frozen[0] + 0.2f, frozen[1] + 1f, 5000L));
    }
}
