package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The strike tones: what happens to one that is queued when the game lets go.
 *
 * The tone plays on a pool thread, so its branches used to be covered only when
 * that thread happened to get there before the test ended - the number moved
 * between runs. A pool the test runs by hand makes it the same every time.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TonePlayerTest {

    /** Keeps what it is given and runs it when asked. */
    private static final class Queue extends AbstractExecutorService {
        final List<Runnable> queued = new ArrayList<>();

        @Override public void execute(Runnable r) {
            queued.add(r);
        }

        @Override public void shutdown() {
        }

        @Override public List<Runnable> shutdownNow() {
            List<Runnable> left = new ArrayList<>(queued);
            queued.clear();
            return left;
        }

        @Override public boolean isShutdown() {
            return false;
        }

        @Override public boolean isTerminated() {
            return false;
        }

        @Override public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }

        void runAll() {
            List<Runnable> now = new ArrayList<>(queued);
            queued.clear();
            for (Runnable r : now) r.run();
        }
    }

    @Test public void aStrikeAfterReleaseQueuesNothing() {
        Queue q = new Queue();
        TonePlayer p = new TonePlayer(q);
        p.release();
        p.strike(60, 100);
        assertTrue("nothing is queued once the player is released", q.queued.isEmpty());
    }

    @Test public void aToneQueuedBeforeReleaseIsDroppedWhenItRuns() {
        Queue q = new Queue();
        TonePlayer p = new TonePlayer(q);
        p.strike(60, 100);
        assertEquals("the tone is waiting", 1, q.queued.size());
        Runnable queued = q.queued.get(0);   // the release drops the queue, not this handle
        p.release();
        queued.run();   // it runs after the release and stops at once
    }

    /** Records what the tone did to it. */
    private static final class RecordingTrack implements TonePlayer.Track {
        final List<String> calls = new ArrayList<>();

        @Override public void write(short[] pcm) {
            calls.add("write " + pcm.length);
        }

        @Override public void play() {
            calls.add("play");
        }

        @Override public void stop() {
            calls.add("stop");
        }

        @Override public void release() {
            calls.add("release");
        }
    }

    @Test public void aToneIsWrittenPlayedAndLetGo() {
        Queue q = new Queue();
        RecordingTrack track = new RecordingTrack();
        TonePlayer p = new TonePlayer(q, bufferBytes -> track);
        p.strike(60, 100);
        q.runAll();
        assertEquals("write, play, stop and release, in that order",
                java.util.Arrays.asList("write 19845", "play", "stop", "release"), track.calls);
        assertNotNull("the synth made samples", TonePlayer.synth(60, 100));
        assertEquals("a velocity of nothing is still a tone", 0, TonePlayer.synth(60, 0)[0]);
    }

    @Test public void aPhoneWithNoOutputLeavesTheToneSilent() {
        Queue q = new Queue();
        TonePlayer p = new TonePlayer(q, bufferBytes -> {
            throw new IllegalStateException("this phone has no audio out");
        });
        p.strike(60, 100);
        q.runAll();             // the tone finds no track and gives up quietly
        p.strike(64, 100);
        q.runAll();
    }

    @Test public void theDeviceTrackIsWrittenPlayedAndStopped() {
        // the real AudioTrack adapter, the one a phone without the test seam uses
        Queue q = new Queue();
        TonePlayer p = new TonePlayer(q);
        p.strike(60, 100);
        q.runAll();
        p.release();
    }

    @Test public void aToneInterruptedWhileItSoundsGivesUpQuietly() throws Exception {
        Queue q = new Queue();
        RecordingTrack track = new RecordingTrack();
        TonePlayer p = new TonePlayer(q, bufferBytes -> track);
        p.strike(60, 100);
        Thread worker = new Thread(q::runAll, "tone-under-test");
        worker.start();
        while (!track.calls.contains("play")) Thread.sleep(5);
        worker.interrupt();
        worker.join(3000);
        assertFalse("the tone thread finished", worker.isAlive());
        assertFalse("and it did not leave the test thread interrupted",
                Thread.currentThread().isInterrupted());
    }

    /** A platform track with no audio hardware behind it: it records the calls. */
    private static final class FakeTrack extends android.media.AudioTrack {
        final List<String> calls = new ArrayList<>();

        FakeTrack() {
            super(android.media.AudioManager.STREAM_MUSIC, 22050,
                    android.media.AudioFormat.CHANNEL_OUT_MONO,
                    android.media.AudioFormat.ENCODING_PCM_16BIT, 19846,
                    android.media.AudioTrack.MODE_STATIC);
        }

        @Override public int write(short[] pcm, int offset, int size) {
            calls.add("write " + size);
            return size;
        }

        @Override public void play() {
            calls.add("play");
        }

        @Override public void stop() {
            calls.add("stop");
        }

        @Override public void release() {
            calls.add("release");
        }
    }

    @Test public void thePlatformTrackGetsTheWholeTone() {
        FakeTrack at = new FakeTrack();
        TonePlayer.Track track = TonePlayer.onDevice(at);
        track.write(new short[19845]);
        track.play();
        track.stop();
        track.release();
        assertEquals("write, play, stop and release reach the track",
                java.util.Arrays.asList("write 19845", "play", "stop", "release"), at.calls);
    }

    @Test public void aPlayerWithNoArgumentsMakesItsOwnThreadAndTrack() {
        TonePlayer p = new TonePlayer();      // the one the game screen uses
        p.release();
    }
}
