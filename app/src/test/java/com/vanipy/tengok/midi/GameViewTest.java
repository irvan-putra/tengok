package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.MotionEvent;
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
}
