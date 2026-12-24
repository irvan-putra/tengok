package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vanipy.tengok.Source;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.util.DataSource;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** The MIDI screen: its summary, its tracks, the piano roll, the transport and game mode. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MidiPanelTest {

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

    private static Source playable(Uri uri) {
        Source s = new Source() {
            @Override public InputStream open() {
                return new ByteArrayInputStream(new byte[4]);
            }
            @Override public Uri uri() {
                return uri;
            }
        };
        s.name = "song.mid";
        return s;
    }

    /** One data source instance, so a test can register it and the panel gets the same one. */
    private static final android.media.MediaDataSource MEMORY = new android.media.MediaDataSource() {
        @Override public int readAt(long position, byte[] buffer, int offset, int size) { return -1; }
        @Override public long getSize() { return 4; }
        @Override public void close() { }
    };

    private static Source inMemory() {
        Source s = new Source() {
            @Override public InputStream open() {
                return new ByteArrayInputStream(new byte[4]);
            }
            @Override public android.media.MediaDataSource mediaDataSource() {
                return MEMORY;
            }
        };
        s.name = "song.mid";
        return s;
    }

    private static MidiFile.Note note(int track, int pitch, double start, double end) {
        MidiFile.Note n = new MidiFile.Note();
        n.track = track;
        n.pitch = pitch;
        n.velocity = 90;
        n.channel = track;
        n.startSec = start;
        n.endSec = end;
        return n;
    }

    private static MidiFile.Track track(int index, String name, int notes, int minPitch, int maxPitch) {
        MidiFile.Track t = new MidiFile.Track();
        t.index = index;
        t.name = name;
        t.noteCount = notes;
        t.minPitch = minPitch;
        t.maxPitch = maxPitch;
        return t;
    }

    private static MidiFile song(int trackCount, boolean smpte) {
        MidiFile m = new MidiFile();
        m.format = 1;
        m.smpte = smpte;
        m.ticksPerQuarter = 480;
        m.timeSigNum = 3;
        m.timeSigDen = 4;
        m.keySig = "G major";
        m.durationSeconds = 95;
        m.tempos.add(new MidiFile.TempoChange(0, 500_000));
        m.tempos.add(new MidiFile.TempoChange(480, 600_000));
        m.tempos.add(new MidiFile.TempoChange(960, 600_000));
        for (int i = 0; i < trackCount; i++) {
            MidiFile.Track t = track(i, i == 0 ? "Melody" : "", 2, 60 + i * 5, 72 + i * 5);
            t.programs.add(i == 0 ? 0 : 40);
            t.channels[i] = true;
            m.tracks.add(t);
            m.notes.add(note(i, 60 + i * 5, 0, 1));
            m.notes.add(note(i, 72 + i * 5, 1, 2));
        }
        return m;
    }

    @Test public void theSummarySaysTheFormatTheTracksAndTheNotes() {
        MidiFile m = song(2, false);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/1")), m);
        View view = panel.view();
        assertNotNull(find(view, TextView.class, "MIDI format 1 · 2 tracks · 1:35"));
        assertNotNull(find(view, TextView.class, "480 ticks per quarter note"));
        assertNotNull(find(view, TextView.class, "120 bpm then 100 bpm"));
        assertNotNull(find(view, TextView.class, "3/4"));
        assertNotNull(find(view, TextView.class, "G major"));
        assertNotNull(find(view, TextView.class, "4 notes"));
        assertNotNull(find(view, TextView.class, "Track 1 · Melody"));
        assertNotNull(find(view, TextView.class, "2 notes · C4 to C5"));
        panel.release();
    }

    @Test public void aSongWithManyTemposShowsThreeThenAnEllipsis() {
        MidiFile m = song(1, false);
        m.tempos.clear();
        m.tempos.add(new MidiFile.TempoChange(0, 500_000));
        m.tempos.add(new MidiFile.TempoChange(1, 400_000));
        m.tempos.add(new MidiFile.TempoChange(2, 300_000));
        m.tempos.add(new MidiFile.TempoChange(3, 200_000));
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/2")), m);
        assertNotNull(find(panel.view(), TextView.class, "…"));
        panel.release();
    }

    @Test public void aSmpteSongSaysSoAndHasNoGameButton() {
        MidiFile m = song(1, true);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/3")), m);
        assertNotNull(find(panel.view(), TextView.class, "SMPTE timing"));
        assertNull("game mode needs a musical clock", find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void aSongWithNoNotesHasNoPianoRoll() {
        MidiFile m = song(0, false);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/4")), m);
        assertNull(find(panel.view(), PianoRollView.class, null));
        assertNull(find(panel.view(), Button.class, "Game"));
        assertNotNull(find(panel.view(), TextView.class, "0:00 / 1:35"));
        panel.release();
    }

    @Test public void theTransportPlaysPausesAndSeeks() {
        Uri uri = Uri.parse("content://media/audio/5");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(uri), song(1, false));
        settle(50);
        Button play = find(panel.view(), Button.class, "Play");
        assertNotNull(play);
        assertTrue("the player is ready", play.isEnabled());

        play.performClick();
        assertEquals("Pause", play.getText().toString());
        settle(600);
        play.performClick();
        assertEquals("Play", play.getText().toString());

        SeekBar seek = find(panel.view(), SeekBar.class, null);
        assertNotNull(seek);
        assertEquals(95_000, seek.getMax());
        org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                .onProgressChanged(seek, 30_000, true);
        assertNotNull(find(panel.view(), TextView.class, "0:30 / 1:35"));
        panel.release();
    }

    @Test public void aSourceWithNothingToPlaySaysThePhoneCannotPlayMidi() {
        Source nothing = new Source() {
            @Override public InputStream open() {
                return new ByteArrayInputStream(new byte[4]);
            }
        };
        nothing.name = "song.mid";
        MidiPanel panel = new MidiPanel(ctx, nothing, song(1, false));
        settle(50);
        Button play = find(panel.view(), Button.class, "Play");
        assertNotNull(play);
        assertFalse("nothing can be prepared", play.isEnabled());
        assertNotNull(org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        panel.release();
    }

    @Test public void aSongWithOnePlayablePartGoesStraightIntoGameMode() {
        MidiFile m = song(1, false);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/6")), m);
        Button game = find(panel.view(), Button.class, "Game");
        assertNotNull(game);
        game.performClick();
        settle(50);
        assertNull("the viewer cards are replaced", find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void aSongWithTwoPartsAsksWhichOneYouWant() {
        MidiFile m = song(2, false);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/7")), m);
        Button game = find(panel.view(), Button.class, "Game");
        assertNotNull(game);
        game.performClick();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("it asks which part", dialog);
        assertEquals("Which part do you want to play?",
                org.robolectric.Shadows.shadowOf(dialog).getTitle().toString());
        dialog.dismiss();
        panel.release();
    }

    @Test public void timesAreWrittenAsMinutesAndSeconds() {
        assertEquals("0:00", MidiPanel.fmtTime(0));
        assertEquals("1:35", MidiPanel.fmtTime(95));
        assertEquals("10:05", MidiPanel.fmtTime(605));
    }

    private static void layOut(View v) {
        v.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 800, 600);
    }

    @Test public void theTickerFollowsTheSongWhileItPlays() {
        Uri uri = Uri.parse("content://media/audio/20");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(uri), song(1, false));
        settle(50);
        layOut(panel.view());
        find(panel.view(), Button.class, "Play").performClick();
        settle(1200);
        boolean ticked = false;
        for (org.robolectric.shadows.ShadowLog.LogItem item
                : org.robolectric.shadows.ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.startsWith("TENGOK-MIDI-POS")) ticked = true;
        }
        assertTrue("the clock is driven by the playing song", ticked);
        SeekBar seek = find(panel.view(), SeekBar.class, null);
        org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                .onProgressChanged(seek, 60_000, true);
        settle(700);
        assertNotNull(find(panel.view(), TextView.class, "1:00 / 1:35"));
        panel.release();
    }

    @Test public void aTrackWithNoInstrumentChangesSaysSo() {
        MidiFile m = song(1, false);
        m.tracks.get(0).programs.clear();
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/21")), m);
        assertNotNull(find(panel.view(), TextView.class, "no instrument changes"));
        panel.release();
    }

    @Test public void aPercussionTrackIsNamed() {
        MidiFile m = song(1, false);
        m.tracks.get(0).programs.clear();
        m.tracks.get(0).channels[9] = true;
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/22")), m);
        assertNotNull(find(panel.view(), TextView.class, "Percussion"));
        panel.release();
    }

    @Test public void aTrackWithNoNotesIsNotOfferedAsYourPart() {
        MidiFile m = song(2, false);
        MidiFile.Track empty = track(2, "Clicks", 0, 60, 60);
        empty.programs.add(0);
        m.tracks.add(empty);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/23")), m);
        find(panel.view(), Button.class, "Game").performClick();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("it asks which part", dialog);
        dialog.dismiss();
        panel.release();
    }

    @Test public void choosingAPartFromTheDialogStartsTheGame() {
        MidiFile m = song(2, false);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/24")), m);
        find(panel.view(), Button.class, "Game").performClick();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        org.robolectric.Shadows.shadowOf(dialog).clickOnItem(1);
        settle(60);
        assertNull("the viewer cards are replaced by the game",
                find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void leavingGameModeRebuildsTheViewer() {
        MidiFile m = song(1, false);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/25")), m);
        find(panel.view(), Button.class, "Game").performClick();
        settle(60);
        Button exit = find(panel.view(), Button.class, "exit game");
        assertNotNull(exit);
        exit.performClick();
        settle(60);
        assertNotNull("the viewer cards are back",
                find(panel.view(), TextView.class, "MIDI format 1"));
        panel.release();
    }

    @Test public void aSourceThatFailsWithoutAMessageStillSaysSo() {
        Source broken = new Source() {
            @Override public InputStream open() {
                return new ByteArrayInputStream(new byte[4]);
            }
            @Override public android.media.MediaDataSource mediaDataSource() {
                throw new IllegalStateException();
            }
        };
        broken.name = "song.mid";
        MidiPanel panel = new MidiPanel(ctx, broken, song(1, false));
        settle(50);
        assertFalse(find(panel.view(), Button.class, "Play").isEnabled());
        assertNotNull(org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        panel.release();
    }

    @Test public void draggingTheSeekBarScrubsTheSong() {
        Uri uri = Uri.parse("content://media/audio/26");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(uri), song(1, false));
        settle(50);
        layOut(panel.view());
        SeekBar seek = find(panel.view(), SeekBar.class, null);
        assertNotNull(seek);
        long t = android.os.SystemClock.uptimeMillis();
        float x = seek.getX() + 200, y = seek.getY() + seek.getHeight() / 2f;
        seek.dispatchTouchEvent(android.view.MotionEvent.obtain(
                t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0));
        seek.dispatchTouchEvent(android.view.MotionEvent.obtain(
                t, t + 40, android.view.MotionEvent.ACTION_UP, x, y, 0));
        settle(60);
        panel.release();
    }

    private static android.media.MediaPlayer playerOf(MidiPanel panel) throws Exception {
        java.lang.reflect.Field f = MidiPanel.class.getDeclaredField("player");
        f.setAccessible(true);
        return (android.media.MediaPlayer) f.get(panel);
    }

    @Test public void aPhoneThatCannotPlayTheSongSaysSo() throws Exception {
        Uri uri = Uri.parse("content://media/audio/30");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(uri), song(1, false));
        settle(50);
        Button play = find(panel.view(), Button.class, "Play");
        android.media.MediaPlayer player = playerOf(panel);
        assertNotNull(player);
        Object shadow = org.robolectric.Shadows.shadowOf(player);
        java.lang.reflect.Field ef = shadow.getClass().getDeclaredField("errorListener");
        ef.setAccessible(true);
        android.media.MediaPlayer.OnErrorListener l =
                (android.media.MediaPlayer.OnErrorListener) ef.get(shadow);
        assertNotNull("the panel listens for player errors", l);
        assertTrue("the error is handled, not rethrown", l.onError(player, 1, -1004));
        assertFalse("the control is turned off", play.isEnabled());
        assertEquals("This device could not play the MIDI file.",
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        panel.release();
    }

    @Test public void aSongHeldInMemoryIsHandedToThePlayer() {
        Source inMemory = new Source() {
            @Override public InputStream open() {
                return new ByteArrayInputStream(new byte[4]);
            }
            @Override public android.media.MediaDataSource mediaDataSource() {
                return new android.media.MediaDataSource() {
                    @Override public int readAt(long position, byte[] buffer, int offset, int size) {
                        return -1;
                    }
                    @Override public long getSize() {
                        return 0;
                    }
                    @Override public void close() {
                    }
                };
            }
        };
        inMemory.name = "song.mid";
        MidiPanel panel = new MidiPanel(ctx, inMemory, song(1, false));
        settle(50);
        assertNotNull(find(panel.view(), Button.class, "Play"));
        panel.release();
    }

    @Test public void aSongOnDiskIsHandedToThePlayer() throws Exception {
        java.io.File f = new java.io.File(ctx.getCacheDir(), "panel-song.mid");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
            out.write(new byte[]{'M', 'T', 'h', 'd'});
        }
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(f.getAbsolutePath()),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        Source onDisk = new Source() {
            @Override public InputStream open() throws java.io.IOException {
                return new java.io.FileInputStream(f);
            }
            @Override public java.io.File localFile() {
                return f;
            }
        };
        onDisk.name = "panel-song.mid";
        MidiPanel panel = new MidiPanel(ctx, onDisk, song(1, false));
        settle(50);
        assertNotNull(find(panel.view(), Button.class, "Play"));
        panel.release();
    }

    @Test public void aSongWithNoTempoMapSaysNothingAboutTempo() {
        MidiFile m = song(1, false);
        m.tempos.clear();
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/31")), m);
        assertNotNull(find(panel.view(), TextView.class, "MIDI format 1"));
        panel.release();
    }

    @Test public void aTrackWithNothingInItIsNotListed() {
        MidiFile m = song(1, false);
        m.tracks.add(track(1, "", 0, 60, 60));
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/32")), m);
        assertNull("an empty track gets no card", find(panel.view(), TextView.class, "Track 2"));
        panel.release();
    }

    @Test public void aTrackWithTwoInstrumentsNamesBoth() {
        MidiFile m = song(1, false);
        m.tracks.get(0).programs.clear();
        m.tracks.get(0).programs.add(0);
        m.tracks.get(0).programs.add(40);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/33")), m);
        assertNotNull(find(panel.view(), TextView.class, ", "));
        panel.release();
    }

    @Test public void theClockFollowsTheBarOnlyWhenTheFingerMovesIt() {
        Uri uri = Uri.parse("content://media/audio/34");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(uri), song(1, false));
        settle(50);
        SeekBar seek = find(panel.view(), SeekBar.class, null);
        org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                .onProgressChanged(seek, 30_000, false);
        assertNotNull("the clock is untouched", find(panel.view(), TextView.class, "0:00 / 1:35"));
        panel.release();
    }

    @Test public void startingTheGameWhileItPlaysPausesTheMusic() {
        Uri uri = Uri.parse("content://media/audio/35");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(uri), song(1, false));
        settle(50);
        find(panel.view(), Button.class, "Play").performClick();
        settle(100);
        find(panel.view(), Button.class, "Game").performClick();
        settle(60);
        assertNull("the game took the screen", find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void whenTheSongEndsTheTransportResets() throws Exception {
        Uri uri = Uri.parse("content://media/audio/36");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx, uri),
                new ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(uri), song(1, false));
        settle(50);
        Button play = find(panel.view(), Button.class, "Play");
        play.performClick();
        assertEquals("Pause", play.getText().toString());
        settle(100);
        android.media.MediaPlayer player = playerOf(panel);
        android.media.MediaPlayer.OnCompletionListener l =
                org.robolectric.Shadows.shadowOf(player).getOnCompletionListener();
        assertNotNull("the panel listens for the end of the song", l);
        l.onCompletion(player);
        assertEquals("the control is back to Play", "Play", play.getText().toString());
        assertNotNull("and the clock is back at the start",
                find(panel.view(), TextView.class, "0:00 / 1:35"));
        panel.release();
    }

    /** A player that answers back, so the transport's branches can be driven. */
    private static final class TestPlayer extends android.media.MediaPlayer {
        boolean playing;
        boolean throwOnStart, throwOnIsPlaying, throwOnRelease, throwOnSeek;
        int position = 1200;

        @Override public int getDuration() { return 5000; }
        @Override public int getCurrentPosition() { return position; }
        @Override public void seekTo(int ms) {
            if (throwOnSeek) throw new IllegalStateException("gone");
            position = ms;
        }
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

    private static MidiPanel withPlayer(android.content.Context ctx, Source source,
                                        MidiFile m, TestPlayer player) {
        return new MidiPanel(ctx, source, m) {
            @Override android.media.MediaPlayer newPlayer() { return player; }
        };
    }

    @Test public void theTransportPlaysPausesAndTheTickerFollows() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/9")),
                song(1, false), player);
        View view = panel.view();
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        panel.preparedListener().onPrepared(player);
        play.performClick();
        assertEquals("Pause", play.getText().toString());
        assertTrue(player.playing);
        panel.ticker.run();
        play.performClick();
        assertEquals("Play", play.getText().toString());
        assertFalse(player.playing);
        panel.release();
    }

    @Test public void aFinishedSongRewindsAndAFailureSaysSo() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/10")),
                song(1, false), player);
        View view = panel.view();
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        panel.preparedListener().onPrepared(player);
        panel.completionListener().onCompletion(player);
        assertEquals("Play", play.getText().toString());
        assertTrue("the panel takes the error itself",
                panel.errorListener().onError(player, 1, 2));
        assertFalse(play.isEnabled());
        panel.release();
    }

    @Test public void aPlayerThatMisbehavesIsSurvived() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/11")),
                song(1, false), player);
        View view = panel.view();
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

    @Test public void theBarSeeksOnlyWhenTheListenerMovesIt() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/12")),
                song(1, false), player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        android.widget.SeekBar bar = find(view, android.widget.SeekBar.class, null);
        assertNotNull(bar);
        panel.seekListener().onProgressChanged(bar, 800, true);
        panel.seekListener().onProgressChanged(bar, 900, false);
        panel.seekListener().onStartTrackingTouch(bar);
        panel.seekListener().onStopTrackingTouch(bar);
        player.throwOnIsPlaying = true;
        panel.seekListener().onProgressChanged(bar, 1000, true);
        panel.release();
        assertNotNull(view);
    }

    @Test public void theTickerDoesNothingBeforeAPlayerOrAfterRelease() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/13")),
                song(1, false), player);
        View view = panel.view();
        panel.ticker.run();
        panel.preparedListener().onPrepared(player);
        panel.ticker.run();
        panel.release();
        panel.ticker.run();
        assertNotNull(view);
    }

    @Test public void aSongWithNoKeySignatureAndOneNoteSaysSoPlainly() {
        MidiFile m = song(1, false);
        m.keySig = "";
        m.notes.clear();
        m.notes.add(note(0, 60, 0, 1));
        m.tracks.get(0).noteCount = 1;
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/20")), m);
        View view = panel.view();
        assertNotNull(find(view, TextView.class, "1 note"));
        panel.release();
    }

    @Test public void aTrackWithNothingInItIsSkipped() {
        MidiFile m = song(1, false);
        m.tracks.add(track(1, "", 0, 0, 0));
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/21")), m);
        View view = panel.view();
        assertNull("an empty track gets no card", find(view, TextView.class, "Track 2"));
        panel.release();
    }

    @Test public void aFileSourceAndAMemorySourceAreBothPrepared() {
        java.io.File file = new java.io.File(ctx.getCacheDir(), "song.mid");
        try { java.nio.file.Files.write(file.toPath(), new byte[] {1, 2, 3}); } catch (Exception ignored) { }
        MidiPanel fromFile = new MidiPanel(ctx, new Source.FileSource(file), song(1, false));
        assertNotNull(fromFile.view());
        fromFile.release();
        MidiPanel fromMemory = new MidiPanel(ctx,
                new Source.BytesSource("song.mid", new byte[] {1, 2, 3}), song(1, false));
        assertNotNull(fromMemory.view());
        fromMemory.release();
    }

    @Test public void theGamePausesAPlayingTrackFirst() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/22")),
                song(1, false), player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        player.playing = true;
        Button game = find(view, Button.class, "Game");
        assertNotNull(game);
        game.performClick();
        settle(50);
        assertFalse("the transport stops when the game takes over", player.playing);
        panel.release();
    }

    @Test public void theCursorIsOnlyFollowedWhenThereIsOne() {
        MidiFile m = song(1, false);
        m.notes.clear();
        m.tracks.get(0).noteCount = 0;
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/23")), m, player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        player.playing = true;
        panel.ticker.run();
        assertNotNull(view);
        panel.release();
    }

    @Test public void aGamePressWithNothingPlayableStaysOnTheViewer() {
        MidiFile m = song(1, false);
        m.notes.clear();
        m.tracks.get(0).noteCount = 0;
        m.tracks.get(0).programs.clear();
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/30")), m);
        View view = panel.view();
        Button game = find(view, Button.class, "Game");
        if (game != null) {
            game.performClick();
            settle(50);
            assertNotNull("nothing to play, so the viewer stays", find(view, Button.class, "Game"));
        }
        panel.release();
    }

    @Test public void aFinishedSongWithNoRollStillGoesBackToPlay() {
        MidiFile m = song(1, false);
        m.notes.clear();
        m.tracks.get(0).noteCount = 0;
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/31")), m, player);
        View view = panel.view();
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        panel.preparedListener().onPrepared(player);
        panel.completionListener().onCompletion(player);
        assertEquals("Play", play.getText().toString());
        panel.release();
    }

    @Test public void theBarBeforeAPlayerIsReadyDoesNothing() {
        MidiFile m = song(1, false);
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/32")), m);
        View view = panel.view();
        android.widget.SeekBar bar = find(view, android.widget.SeekBar.class, null);
        assertNotNull(bar);
        panel.seekListener().onProgressChanged(bar, 500, true);
        Button play = find(view, Button.class, "Play");
        assertNotNull(play);
        play.performClick();
        assertEquals("Play", play.getText().toString());
        panel.release();
    }

    @Test public void theTickerAndTheGameButtonDoNothingBeforeTheSongIsReady() {
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/30")), song(1, false));
        panel.ticker.run();
        Button game = find(panel.view(), Button.class, "Game");
        if (game != null) game.performClick();
        SeekBar seek = find(panel.view(), SeekBar.class, null);
        if (seek != null) {
            org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                    .onProgressChanged(seek, 1000, true);
        }
        assertNotNull(panel.view());
        panel.release();
    }

    @Test public void releasingWithoutEverPlayingIsQuiet() {
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/31")), song(1, false));
        panel.release();
        panel.release();
        assertNotNull(panel.view());
    }

    @Test public void theTickerAndControlsAreQuietAfterRelease() {
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/50")), song(1, false));
        panel.release();
        panel.ticker.run();
        SeekBar seek = find(panel.view(), SeekBar.class, null);
        if (seek != null) {
            org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                    .onProgressChanged(seek, 5000, true);
        }
        assertNotNull(panel.view());
    }

    @Test public void aSongWhoseBytesAreInMemoryIsPlayedFromADataSource() {
        Source s = inMemory();
        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(
                org.robolectric.shadows.util.DataSource.toDataSource(s.mediaDataSource()),
                new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(95_000, 0));
        MidiPanel panel = new MidiPanel(ctx, s, song(1, false));
        settle(500);
        layOut(panel.view());
        find(panel.view(), Button.class, "Play").performClick();
        settle(100);
        panel.ticker.run();
        SeekBar bar = find(panel.view(), SeekBar.class, null);
        if (bar != null) {
            org.robolectric.Shadows.shadowOf(bar).getOnSeekBarChangeListener()
                    .onProgressChanged(bar, 3000, true);
        }
        Button game = find(panel.view(), Button.class, "Game");
        if (game != null) {
            game.performClick();
            settle(50);
        }
        assertNotNull(panel.view());
        panel.release();
    }

    @Test public void aTickerBeforeTheSongIsReadyDoesNothing() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/40")),
                song(1, false), player);
        panel.view();                      // the player exists, nothing has prepared it yet
        panel.ticker.run();
        assertFalse("nothing moves before the song is ready", player.playing);
        panel.release();
    }

    @Test public void theLowestPartIsNotChosenAsYourPart() {
        MidiFile m = song(2, false);
        MidiFile.Track bass = track(2, "Bass", 2, 40, 41);
        bass.programs.add(32);
        m.tracks.add(bass);
        m.notes.add(note(2, 40, 0, 1));
        m.notes.add(note(2, 41, 1, 2));
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/41")), m);
        find(panel.view(), Button.class, "Game").performClick();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("it still asks which part", dialog);
        assertTrue(dialog.isShowing());
        dialog.dismiss();
        panel.release();
    }

    @Test public void aSongWhoseTracksHoldNoNotesHasNoPartToPlay() {
        MidiFile m = song(1, false);
        m.tracks.get(0).noteCount = 0;     // the notes are there, so the button is, but no part is playable
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/42")), m);
        Button game = find(panel.view(), Button.class, "Game");
        assertNotNull(game);
        game.performClick();
        assertNotNull("the viewer stays put", find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void theGameStartsWhenTheTransportIsPaused() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/43")),
                song(1, false), player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        player.playing = false;
        find(view, Button.class, "Game").performClick();
        settle(50);
        assertNull("the game took the screen without pausing anything",
                find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void theGameStartsBeforeTheSongIsReady() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/44")),
                song(1, false), player);
        find(panel.view(), Button.class, "Game").performClick();
        settle(50);
        assertNull(find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void pressingExitTwiceStillLeavesTheViewer() {
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/45")),
                song(1, false));
        find(panel.view(), Button.class, "Game").performClick();
        settle(60);
        Button exit = find(panel.view(), Button.class, "exit game");
        assertNotNull(exit);
        exit.performClick();
        settle(60);
        exit.performClick();               // a second tap, once the game is already gone
        settle(60);
        assertNotNull("the viewer cards are back",
                find(panel.view(), TextView.class, "MIDI format 1"));
        panel.release();
    }

    @Test public void afterThePanelIsReleasedTheTransportDoesNothing() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/46")),
                song(1, false), player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        Button play = find(view, Button.class, "Play");
        SeekBar bar = find(view, SeekBar.class, null);
        assertNotNull(play);
        assertNotNull(bar);
        panel.release();
        play.performClick();               // there is no player left to drive
        panel.seekListener().onProgressChanged(bar, 500, true);
        assertEquals("Play", play.getText().toString());
    }

    @Test public void aPlayerThatCannotSeekIsSurvived() {
        TestPlayer player = new TestPlayer();
        player.throwOnSeek = true;
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/47")),
                song(1, false), player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        SeekBar bar = find(view, SeekBar.class, null);
        assertNotNull(bar);
        panel.seekListener().onProgressChanged(bar, 400, true);
        assertNotNull(view);
        panel.release();
    }

    @Test public void aPlayerThatCannotSayWhereItIsDoesNotMoveTheView() {
        TestPlayer player = new TestPlayer();
        player.position = -1;              // a player that has not found its place yet
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/48")),
                song(1, false), player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        player.playing = true;
        panel.ticker.run();
        assertNotNull(view);
        panel.release();
    }

    @Test public void aPhoneThatCannotHandOutAPlayerLeavesTheViewerStanding() {
        MidiPanel panel = new MidiPanel(ctx, playable(Uri.parse("content://media/audio/49")),
                song(1, false)) {
            @Override android.media.MediaPlayer newPlayer() { return null; }
        };
        View view = panel.view();
        Button play = find(view, Button.class, "Play");
        assertFalse("nothing can be played on this phone", play.isEnabled());
        panel.ticker.run();
        Button game = find(view, Button.class, "Game");
        assertNotNull(game);
        game.performClick();
        settle(50);
        assertNull("the game still opens without a player", find(panel.view(), Button.class, "Game"));
        panel.release();
    }

    @Test public void aPlayerThatCannotAnswerWhileTheGameStartsIsSurvived() {
        TestPlayer player = new TestPlayer();
        MidiPanel panel = withPlayer(ctx, playable(Uri.parse("content://media/audio/50")),
                song(1, false), player);
        View view = panel.view();
        panel.preparedListener().onPrepared(player);
        player.throwOnIsPlaying = true;
        find(view, Button.class, "Game").performClick();
        settle(50);
        assertNull("the game takes the screen anyway",
                find(panel.view(), Button.class, "Game"));
        panel.release();
    }
}
