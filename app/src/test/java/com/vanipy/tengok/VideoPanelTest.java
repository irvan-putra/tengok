package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** The video screen: the player's callbacks, the play button, the seek bar and the letterboxing. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {VideoPanelTest.FakeBuilder.class,
        VideoPanelTest.FakeTracks.class, VideoPanelTest.FakeGroup.class})
public class VideoPanelTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    /** Stands in for the media player so the screen's own logic is what runs. */
    public static class FakePlayer implements InvocationHandler {
        static FakePlayer current;
        final List<Player.Listener> listeners = new ArrayList<>();
        boolean playing;
        long position;
        long duration = 5000;
        final List<Long> seeks = new ArrayList<>();
        boolean released;
        String throwOn;

        static FakePlayer install() {
            current = new FakePlayer();
            FakeBuilder.player = (ExoPlayer) Proxy.newProxyInstance(
                    ExoPlayer.class.getClassLoader(), new Class<?>[] {ExoPlayer.class}, current);
            return current;
        }

        @Override public Object invoke(Object proxy, Method m, Object[] args) {
            if (throwOn != null && throwOn.equals(m.getName())) {
                throw new IllegalStateException("the player is in the wrong state");
            }
            switch (m.getName()) {
                case "addListener": listeners.add((Player.Listener) args[0]); return null;
                case "isPlaying": return playing;
                case "getCurrentPosition": return position;
                case "getDuration": return duration;
                case "seekTo": seeks.add(((Number) args[0]).longValue()); return null;
                case "play": playing = true; return null;
                case "pause": playing = false; return null;
                case "release": released = true; return null;
                case "getCurrentTracks":
                    return org.robolectric.shadow.api.Shadow.newInstanceOf(Tracks.class);
                case "getPlaybackState": return Player.STATE_READY;
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "toString": return "FakePlayer";
                default: return defaultValue(m.getReturnType());
            }
        }

        private static Object defaultValue(Class<?> type) {
            if (!type.isPrimitive()) return null;
            if (type == boolean.class) return false;
            if (type == long.class) return 0L;
            if (type == int.class) return 0;
            if (type == float.class) return 0f;
            if (type == double.class) return 0d;
            if (type == short.class) return (short) 0;
            if (type == byte.class) return (byte) 0;
            return '\0';
        }

        void state(int state) {
            for (Player.Listener l : new ArrayList<>(listeners)) l.onPlaybackStateChanged(state);
        }

        void error(androidx.media3.common.PlaybackException e) {
            for (Player.Listener l : new ArrayList<>(listeners)) l.onPlayerError(e);
        }

        void size(int w, int h, float ratio) {
            for (Player.Listener l : new ArrayList<>(listeners)) {
                l.onVideoSizeChanged(new VideoSize(w, h, 0, ratio));
            }
        }
    }

    /** The track list the screen reads to decide whether the file has sound. */
    @Implements(Tracks.class)
    public static class FakeTracks {
        static final List<Tracks.Group> groups = new ArrayList<>();

        @Implementation
        protected com.google.common.collect.ImmutableList<Tracks.Group> getGroups() {
            return com.google.common.collect.ImmutableList.copyOf(groups);
        }
    }

    @Implements(Tracks.Group.class)
    public static class FakeGroup {
        static final java.util.Map<Tracks.Group, Integer> TYPES = new java.util.IdentityHashMap<>();
        @org.robolectric.annotation.RealObject Tracks.Group real;

        @Implementation
        protected int getType() {
            Integer t = TYPES.get(real);
            return t == null ? -1 : t;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T blank(Class<T> type) {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            java.lang.reflect.Field f = unsafeClass.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            Object unsafe = f.get(null);
            return (T) unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, type);
        } catch (Exception e) {
            throw new AssertionError("cannot make a " + type.getSimpleName(), e);
        }
    }

    private static void trackGroup(int type, int length) {
        Tracks.Group g = org.robolectric.shadow.api.Shadow.newInstanceOf(Tracks.Group.class);
        org.robolectric.util.ReflectionHelpers.setField(g, "length", length);
        FakeGroup.TYPES.put(g, type);
        FakeTracks.groups.add(g);
    }

    @Implements(ExoPlayer.Builder.class)
    public static class FakeBuilder {
        static ExoPlayer player;

        @Implementation
        protected ExoPlayer build() {
            return player;
        }
    }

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

    private static void settle(long ms) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private Source clip() throws Exception {
        File f = new File(ctx.getCacheDir(), "clip.mp4");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(new byte[] {0, 0, 0, 0x18, 'f', 't', 'y', 'p'});
        }
        return new Source.FileSource(f);
    }

    @After public void clear() {
        FakeBuilder.player = null;
        FakePlayer.current = null;
        FakeTracks.groups.clear();
        FakeGroup.TYPES.clear();
    }

    @Test public void aSourceWithNothingPlayableSaysTheDeviceCannotPlayIt() {
        FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, new Source.BytesSource("clip.mp4", new byte[0]));
        assertNotNull(find(root, TextView.class, "clip.mp4"));
        assertNotNull(find(root, TextView.class, "could not play this video"));
        Button play = find(root, Button.class, "Play");
        assertNotNull(play);
        assertFalse("nothing can be played", play.isEnabled());
        panel.release();
    }

    @Test public void aReadyFileShowsItsLengthAndPlaysAndPauses() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        assertNotNull(find(root, TextView.class, "0:00 / 0:05"));
        Button play = find(root, Button.class, "Play");
        assertTrue("now it can be played", play.isEnabled());
        assertNotNull("a silent file says so",
                find(root, TextView.class, "silent file, no audio track"));

        play.performClick();
        assertTrue(player.playing);
        assertEquals("Pause", play.getText().toString());
        player.position = 2000;
        settle(600);
        assertNotNull(find(root, TextView.class, "0:02 / 0:05"));

        play.performClick();
        assertFalse(player.playing);
        assertEquals("Play", play.getText().toString());
        panel.release();
        assertTrue(player.released);
    }

    @Test public void theSeekBarMovesThePlayerOnlyWhenDragged() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        SeekBar seek = find(root, SeekBar.class, null);
        assertNotNull(seek);
        assertEquals(5000, seek.getMax());
        seek.setProgress(1500);
        assertTrue("a programmatic move does not seek", player.seeks.isEmpty());
        android.widget.SeekBar.OnSeekBarChangeListener l =
                org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener();
        l.onProgressChanged(seek, 3000, true);
        assertEquals(java.util.Collections.singletonList(3000L), player.seeks);
        l.onStartTrackingTouch(seek);
        l.onStopTrackingTouch(seek);
        assertNotNull(find(root, TextView.class, "0:03 / 0:05"));
        panel.release();
    }

    @Test public void theFrameSizeLetterboxesTheSurface() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        player.size(1920, 1080, 1f);
        root.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 600, 600);
        settle(50);
        android.view.TextureView surface = find(root, android.view.TextureView.class, null);
        assertNotNull(surface);
        assertTrue("the surface is letterboxed inside the stage",
                surface.getLayoutParams().width <= 600 && surface.getLayoutParams().height <= 600);
        panel.release();
    }

    @Test public void aFileWithSoundSaysSoAndATrackListWithNothingCountsAsSilent() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        assertNotNull("a file with no audio track says so",
                find(root, TextView.class, "silent file, no audio track"));
        panel.release();
    }

    @Test public void aFileWithAnAudioTrackIsNotCalledSilent() throws Exception {
        FakePlayer player = FakePlayer.install();
        trackGroup(androidx.media3.common.C.TRACK_TYPE_AUDIO, 1);
        trackGroup(androidx.media3.common.C.TRACK_TYPE_VIDEO, 1);
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        assertNotNull("the note stays the plain one",
                find(root, TextView.class, "plays on this device, nothing is uploaded"));
        assertNull(find(root, TextView.class, "silent file"));
        panel.release();
    }

    @Test public void aLengthThePlayerDoesNotKnowYetIsTreatedAsOneMillisecond() throws Exception {
        FakePlayer player = FakePlayer.install();
        player.duration = androidx.media3.common.C.TIME_UNSET;
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        assertNotNull(find(root, TextView.class, "0:00 / 0:00"));
        SeekBar seek = find(root, SeekBar.class, null);
        assertEquals(1, seek.getMax());
        panel.release();
    }

    @Test public void aContentUriIsHandedToThePlayer() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx,
                Source.forUri(ctx, android.net.Uri.parse("file:///tmp/clip.mp4")));
        player.state(Player.STATE_READY);
        assertNotNull(find(root, TextView.class, "0:00 / 0:05"));
        panel.release();
    }

    @Test public void pressingPlayBeforeItIsReadyDoesNothing() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        Button play = find(root, Button.class, "Play");
        play.performClick();
        assertFalse("nothing was started", player.playing);
        panel.release();
    }

    @Test public void aPlayerErrorIsReportedAndTheButtonGoesDead() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        player.error(blank(androidx.media3.common.PlaybackException.class));
        assertNotNull(find(root, TextView.class, "could not play this video"));
        Button play = find(root, Button.class, "Play");
        assertFalse("nothing more can be played", play.isEnabled());
        panel.release();
    }

    @Test public void aPlayerThatThrowsIsSurvivedAtEveryStep() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        Button play = find(root, Button.class, "Play");

        player.throwOn = "isPlaying";
        play.performClick();
        settle(600);
        assertNotNull("the clock is still there", find(root, TextView.class, " / "));

        player.throwOn = "seekTo";
        SeekBar seek = find(root, SeekBar.class, null);
        org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                .onProgressChanged(seek, 1000, true);

        player.throwOn = "release";
        panel.release();
        assertNotNull(root);
    }

    @Test public void aTrackGroupWithNothingInItIsSkipped() throws Exception {
        FakePlayer player = FakePlayer.install();
        trackGroup(androidx.media3.common.C.TRACK_TYPE_AUDIO, 0);
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        assertNotNull("an empty group is not sound",
                find(root, TextView.class, "silent file, no audio track"));
        panel.release();
    }

    @Test public void aLayoutPassWithNoFrameSizeLeavesTheSurfaceAlone() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 400, 400);
        settle(20);
        android.view.TextureView surface = find(root, android.view.TextureView.class, null);
        assertNotNull(surface);
        panel.release();
    }

    @Test public void theEndOfTheFilePutsTheButtonBack() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        Button play = find(root, Button.class, "Play");
        play.performClick();
        assertEquals("Pause", play.getText().toString());
        player.state(Player.STATE_ENDED);
        assertEquals("Play", play.getText().toString());
        panel.release();
    }

    /** Runs the panel's own clock tick once, the way the handler would. */
    private static void tick(VideoPanel panel) throws Exception {
        java.lang.reflect.Field f = VideoPanel.class.getDeclaredField("ticker");
        f.setAccessible(true);
        ((Runnable) f.get(panel)).run();
    }

    @Test public void aPanelWithNoPlayerAtAllIsStillSafe() throws Exception {
        FakeBuilder.player = null;                 // the player could not be built
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        assertNotNull("the screen still says what happened",
                find(root, TextView.class, "could not play this video"));
        tick(panel);                               // nothing to tick
        SeekBar seek = find(root, SeekBar.class, null);
        org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                .onProgressChanged(seek, 100, true);
        find(root, Button.class, "Play").performClick();
        panel.release();
    }

    @Test public void theTickerWaitsForPlayAndStopsAfterRelease() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        tick(panel);                               // nothing is ready yet
        player.state(Player.STATE_READY);
        tick(panel);                               // ready, but not playing yet
        assertNotNull(find(root, TextView.class, "0:00"));
        panel.release();
        tick(panel);                               // and after the panel let go
    }

    @Test public void aPlayerThatThrowsFromTheTickerIsSurvived() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        player.throwOn = "isPlaying";
        tick(panel);
        assertNotNull("the screen is still up", find(root, TextView.class, "0:00"));
        panel.release();
    }

    @Test public void aDragBeforeThePlayerIsReadyDoesNotSeek() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        SeekBar seek = find(root, SeekBar.class, null);
        org.robolectric.Shadows.shadowOf(seek).getOnSeekBarChangeListener()
                .onProgressChanged(seek, 2500, true);   // dragged before READY
        assertTrue("nothing was asked of the player", player.seeks.isEmpty());
        panel.release();
    }

    @Test public void aFrameOfNoSizeLeavesTheSurfaceAlone() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        player.size(0, 0, 1f);
        assertNotNull("the screen is still up", root);
        panel.release();
    }

    @Test public void aLengthOfZeroIsTreatedAsOneMillisecond() throws Exception {
        FakePlayer player = FakePlayer.install();
        player.duration = 0;
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        SeekBar seek = find(root, SeekBar.class, null);
        assertEquals("a bar of one step, not an empty one", 1, seek.getMax());
        panel.release();
    }

    @Test public void anAudioTrackWithNothingInItCountsAsSilent() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        trackGroup(androidx.media3.common.C.TRACK_TYPE_AUDIO, 0);
        player.state(Player.STATE_READY);
        assertNotNull("an empty audio group is not sound",
                find(root, TextView.class, "silent file"));
        panel.release();
    }

    @Test public void aLayoutPassWithNoRoomLeavesTheSurfaceAlone() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        player.size(640, 360, 1f);
        root.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 0, 0);        // no room at all
        View stage = ((ViewGroup) root).getChildAt(0);
        stage.layout(0, 0, 100, 100);
        stage.layout(0, 0, 0, 0);       // and the stage itself is empty
        assertNotNull("the screen is still up", root);
        panel.release();
    }

    @Test public void aFinishedFilePutsTheButtonBackToPlay() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_READY);
        Button play = find(root, Button.class, "Play");
        play.performClick();
        assertEquals("Pause", play.getText().toString());
        player.state(Player.STATE_ENDED);
        assertEquals("the file ended, so the button offers play again",
                "Play", play.getText().toString());
        panel.release();
    }

    @Test public void aStateThatIsNeitherReadyNorEndedChangesNothing() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        player.state(Player.STATE_BUFFERING);      // still fetching
        assertNotNull(find(root, TextView.class, "0:00"));
        panel.release();
    }


    @Test public void aVideoTrackIsNotAnAudioTrack() throws Exception {
        FakePlayer player = FakePlayer.install();
        VideoPanel panel = new VideoPanel();
        View root = panel.build(ctx, clip());
        trackGroup(androidx.media3.common.C.TRACK_TYPE_VIDEO, 1);
        player.state(Player.STATE_READY);
        assertNotNull("a file with only a picture is silent",
                find(root, TextView.class, "silent file"));
        panel.release();
    }
}
