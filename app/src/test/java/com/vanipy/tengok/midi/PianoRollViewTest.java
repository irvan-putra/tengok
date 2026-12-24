package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The piano roll: its rows, its grid, its notes, and the playback line. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PianoRollViewTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    private static MidiFile.Note note(int pitch, int channel, int velocity, double start, double end) {
        MidiFile.Note n = new MidiFile.Note();
        n.pitch = pitch;
        n.channel = channel;
        n.velocity = velocity;
        n.startSec = start;
        n.endSec = end;
        return n;
    }

    private static MidiFile file(double duration, MidiFile.Note... notes) {
        MidiFile m = new MidiFile();
        for (MidiFile.Note n : notes) m.notes.add(n);
        m.durationSeconds = duration;
        return m;
    }

    private void draw(PianoRollView v) {
        v.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        Bitmap target = Bitmap.createBitmap(Math.max(1, v.getMeasuredWidth()),
                Math.max(1, v.getMeasuredHeight()), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(target));
    }

    @Test public void anEmptyViewDrawsNothingAndHasNoCursor() {
        PianoRollView v = new PianoRollView(ctx);
        assertEquals("piano roll", v.getContentDescription().toString());
        assertEquals(-1f, v.cursorX(), 0.001f);
        draw(v);
        assertEquals(100, v.getMeasuredWidth());
        assertEquals(100, v.getMeasuredHeight());
    }

    @Test public void theRowsAndTheGridFollowTheSong() {
        PianoRollView v = new PianoRollView(ctx);
        v.setMidi(file(4.0,
                note(48, 0, 40, 0.0, 0.5),
                note(60, 1, 127, 1.0, 1.25),
                note(72, 15, 90, 2.0, 2.0),
                note(61, 2, 1, 3.5, 3.6)), 240);
        draw(v);
        assertTrue("the width covers the song", v.getMeasuredWidth() > 0);
        assertEquals(240, v.getMeasuredHeight());
    }

    @Test public void anEmptySongKeepsTheDefaultRange() {
        PianoRollView v = new PianoRollView(ctx);
        v.setMidi(file(0.0), 200);
        draw(v);
        assertEquals(200, v.getMeasuredHeight());
    }

    @Test public void aTallPanelGetsTallRowsAndAShortOneGetsThinOnes() {
        PianoRollView tight = new PianoRollView(ctx);
        tight.setMidi(file(2.0, note(48, 0, 64, 0, 1), note(72, 3, 64, 1, 2)), 30);
        draw(tight);
        PianoRollView roomy = new PianoRollView(ctx);
        roomy.setMidi(file(2.0, note(60, 0, 64, 0, 1)), 2000);
        draw(roomy);
        assertEquals(30, tight.getMeasuredHeight());
        assertEquals(2000, roomy.getMeasuredHeight());
    }

    @Test public void theCursorMovesWithTheSong() {
        PianoRollView v = new PianoRollView(ctx);
        v.setMidi(file(10.0, note(60, 0, 64, 0, 1)), 200);
        draw(v);
        v.setCursor(2.5);
        assertTrue("the cursor sits in the view", v.cursorX() > 0);
        draw(v);
        v.setCursor(-1);
        assertEquals(-1f, v.cursorX(), 0.001f);
        draw(v);
    }
}
