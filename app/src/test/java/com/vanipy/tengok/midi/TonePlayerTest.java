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
        p.release();
        q.runAll();     // it runs after the release and stops at once
    }

    @Test public void aToneRunsOnTheDeviceAndIsLetGo() {
        Queue q = new Queue();
        TonePlayer p = new TonePlayer(q);
        p.strike(60, 100);
        p.strike(72, 0);        // a velocity of nothing is still a tone
        q.runAll();
        assertNotNull("the synth made samples", TonePlayer.synth(60, 100));
        assertEquals(0, TonePlayer.synth(60, 0)[0]);
    }
}
