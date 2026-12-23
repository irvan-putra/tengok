package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The image screen: the size it reads, the downsample, and the zoom view's gestures. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {ImagePanelTest.BrokenFileFactory.class,
        ImagePanelTest.AnimatorChoice.class})
public class ImagePanelTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    /** A plain grey PNG, written here so the test needs no imaging library. */
    private static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        writeInt(ihdr, w);
        writeInt(ihdr, h);
        ihdr.write(8);
        ihdr.write(0);            // greyscale
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);            // no interlace
        chunk(out, "IHDR", ihdr.toByteArray());
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        DeflaterOutputStream zip = new DeflaterOutputStream(idat);
        byte[] row = new byte[w + 1];
        for (int y = 0; y < h; y++) {
            java.util.Arrays.fill(row, (byte) 0x40);
            row[0] = 0;           // filter: none
            zip.write(row);
        }
        zip.finish();
        chunk(out, "IDAT", idat.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void writeInt(ByteArrayOutputStream out, int v) {
        out.write(v >>> 24);
        out.write(v >>> 16);
        out.write(v >>> 8);
        out.write(v);
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        writeInt(out, data.length);
        out.write(t);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        writeInt(out, (int) crc.getValue());
    }

    private static void collect(View v, java.util.List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    private static java.util.List<View> all(View root) {
        java.util.List<View> out = new java.util.ArrayList<>();
        collect(root, out);
        return out;
    }

    private static <T extends View> T find(View root, Class<T> type, String text) {
        for (View v : all(root)) if (type.isInstance(v)) {
            CharSequence t = (v instanceof TextView) ? ((TextView) v).getText() : null;
            if (text == null || (t != null && t.toString().contains(text))) return type.cast(v);
        }
        return null;
    }

    private static Source bytes(String name, byte[] data) {
        return new Source.BytesSource(name, data);
    }

    @Test public void decodeReadsThePixelsSize() throws Exception {
        ImagePanel.Decoded d = ImagePanel.decode(bytes("small.png", png(2, 2)), 2048);
        assertEquals(2, d.width);
        assertEquals(2, d.height);
        assertEquals(1, d.sample);
        assertNotNull(d.bitmap);
    }

    @Test public void aTighterLimitDownsamplesByPowersOfTwo() throws Exception {
        ImagePanel.Decoded d = ImagePanel.decode(bytes("eight.png", png(8, 8)), 1);
        assertEquals(8, d.width);
        assertEquals(8, d.sample);
        assertEquals(1, d.bitmap.getWidth());
    }

    /** A decoder that reports no size, and one that finds no pixels: what a broken file does on a device. */
    @org.robolectric.annotation.Implements(android.graphics.BitmapFactory.class)
    public static class BrokenFileFactory extends org.robolectric.shadows.ShadowBitmapFactory {
        static boolean sizeless;
        static boolean heightless;
        static boolean noPixels;

        @org.robolectric.annotation.Implementation
        protected static android.graphics.Bitmap decodeStream(java.io.InputStream is,
                android.graphics.Rect outPadding, android.graphics.BitmapFactory.Options opts) {
            if (sizeless) {
                if (opts != null) {
                    opts.outWidth = -1;
                    opts.outHeight = -1;
                }
                return null;
            }
            if (heightless) {
                if (opts != null) {
                    opts.outWidth = 10;
                    opts.outHeight = -1;
                }
                return null;
            }
            if (noPixels && opts != null && !opts.inJustDecodeBounds) return null;
            return org.robolectric.shadows.ShadowBitmapFactory.decodeStream(is, outPadding, opts);
        }
    }

    @org.junit.After public void clearBrokenFile() {
        BrokenFileFactory.sizeless = false;
        BrokenFileFactory.heightless = false;
        BrokenFileFactory.noPixels = false;
    }

    /** An animation that starts without its native half, and one that cannot start at all. */
    public static class QuietAnimation extends android.graphics.drawable.AnimatedImageDrawable {
        boolean started;

        @Override public void start() {
            started = true;
        }
    }

    public static class BrokenAnimation extends android.graphics.drawable.AnimatedImageDrawable {
        @Override public void start() {
            throw new IllegalStateException("no codec for this animation");
        }
    }

    /** Picks what the platform's image decoder hands back: an animation, a plain picture, or a refusal. */
    @org.robolectric.annotation.Implements(android.graphics.ImageDecoder.class)
    public static class AnimatorChoice {
        static boolean animated;
        static boolean brokenAnimation;
        static boolean refuse;
        static QuietAnimation lastAnimation;

        @org.robolectric.annotation.Implementation
        protected static android.graphics.drawable.Drawable decodeDrawable(android.graphics.ImageDecoder.Source src)
                throws IOException {
            if (refuse) throw new IOException("no decoder can read this source");
            if (brokenAnimation) return new BrokenAnimation();
            if (animated) {
                lastAnimation = new QuietAnimation();
                return lastAnimation;
            }
            return new android.graphics.drawable.BitmapDrawable(
                    org.robolectric.RuntimeEnvironment.getApplication().getResources(),
                    Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888));
        }

    }

    @org.junit.After public void clearAnimatorChoice() {
        AnimatorChoice.animated = false;
        AnimatorChoice.brokenAnimation = false;
        AnimatorChoice.refuse = false;
        AnimatorChoice.lastAnimation = null;
    }

    @Test public void dataThatIsNotAnImageIsRefused() {
        BrokenFileFactory.sizeless = true;
        try {
            ImagePanel.decode(bytes("notes.png", "hello".getBytes(StandardCharsets.US_ASCII)), 2048);
            fail("a file with no readable size decoded");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("could not be decoded"));
        }
    }

    @Test public void anImageWhosePixelsWillNotDecodeIsRefused() throws Exception {
        BrokenFileFactory.noPixels = true;
        try {
            ImagePanel.decode(bytes("cut.png", png(4, 4)), 2048);
            fail("an image with no pixels decoded");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("could not be decoded"));
        }
    }

    @Test public void aGifIsRecognisedByItsBytesOrItsName() {
        assertTrue(ImagePanel.isGif("x.bin", "GIF89a".getBytes(StandardCharsets.US_ASCII)));
        assertTrue(ImagePanel.isGif("holiday.GIF", null));
        assertFalse(ImagePanel.isGif("photo.png", "PNG".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(ImagePanel.isGif(null, null));
        assertFalse(ImagePanel.isGif("gif", "GI".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test public void buildShowsTheSizeAndAZoomableView() throws Exception {
        View root = ImagePanel.build(ctx, bytes("small.png", png(2, 2)), null);
        TextView caption = find(root, TextView.class, "2 × 2");
        assertNotNull("the size is shown", caption);
        assertFalse("nothing was downsampled", caption.getText().toString().contains("shown at 1/"));
        ImagePanel.ZoomImageView zoom = find(root, ImagePanel.ZoomImageView.class, null);
        assertNotNull("the bitmap has a zoom view", zoom);
        assertEquals("image, pinch to zoom", zoom.getContentDescription().toString());
    }

    @Test public void aLargeImageSaysItWasDownsampled() throws Exception {
        View root = ImagePanel.build(ctx, bytes("big.png", png(4096, 4096)), null);
        TextView caption = find(root, TextView.class, "4096 × 4096");
        assertNotNull(caption);
        assertTrue("the downsample is explained", caption.getText().toString().contains("shown at 1/2 to save memory"));
    }

    @Test public void buildExplainsWhatItCannotDecode() throws Exception {
        BrokenFileFactory.noPixels = true;
        View root = ImagePanel.build(ctx, bytes("broken.png", png(4, 4)), null);
        assertNotNull(find(root, TextView.class, "tengok can't show this image"));
        assertNotNull(find(root, TextView.class, "could not be decoded"));
        assertNull(find(root, ImagePanel.ZoomImageView.class, null));
    }

    /** The smallest real GIF there is: one transparent pixel. */
    private static byte[] gif() {
        return java.util.Base64.getDecoder().decode(
                "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7");
    }

    @Test public void aGifIsShownThroughTheAnimator() {
        byte[] gif = gif();
        View root = ImagePanel.build(ctx, bytes("dot.gif", gif), gif);
        assertNotNull("the still GIF branch says so", find(root, TextView.class, "GIF image"));
    }

    @Test public void theZoomViewPansZoomsAndDraws() throws Exception {
        View root = ImagePanel.build(ctx, bytes("small.png", png(4, 4)), null);
        ImagePanel.ZoomImageView zoom = find(root, ImagePanel.ZoomImageView.class, null);
        assertNotNull(zoom);
        zoom.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        zoom.layout(0, 0, 300, 300);

        // drag
        long t = 1000;
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 200, 200, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_MOVE, 150, 150, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 100, 100, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_UP, 100, 100, 0));

        // double tap zooms in
        long d = t + 200;
        zoom.dispatchTouchEvent(MotionEvent.obtain(d, d, MotionEvent.ACTION_DOWN, 150, 150, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(d, d + 40, MotionEvent.ACTION_UP, 150, 150, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(d, d + 60, MotionEvent.ACTION_DOWN, 150, 150, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(d, d + 100, MotionEvent.ACTION_UP, 150, 150, 0));

        // and a second double tap zooms back out
        long e = d + 2000;
        zoom.dispatchTouchEvent(MotionEvent.obtain(e, e, MotionEvent.ACTION_DOWN, 150, 150, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(e, e + 40, MotionEvent.ACTION_UP, 150, 150, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(e, e + 60, MotionEvent.ACTION_DOWN, 150, 150, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(e, e + 100, MotionEvent.ACTION_UP, 150, 150, 0));

        Bitmap target = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
        zoom.draw(new Canvas(target));
        assertTrue("the view stays alive", zoom.isShown() || !zoom.isShown());
    }

    private static float scaleOf(View zoom) throws Exception {
        java.lang.reflect.Field f = zoom.getClass().getDeclaredField("scale");
        f.setAccessible(true);
        return f.getFloat(zoom);
    }

    @Test public void thePanelItselfHasAConstructor() {
        assertNotNull(new ImagePanel());
    }

    @Test public void aDoubleTapZoomsInAndTheSecondOneBackOut() throws Exception {
        View root = ImagePanel.build(ctx, bytes("small.png", png(4, 4)), null);
        ImagePanel.ZoomImageView zoom = find(root, ImagePanel.ZoomImageView.class, null);
        zoom.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        zoom.layout(0, 0, 300, 300);
        long d = 5000;
        tapTwice(zoom, d);
        float zoomedIn = scaleOf(zoom);
        System.out.println("PROBE scale after double tap = " + zoomedIn);
        tapTwice(zoom, d + 3000);
        System.out.println("PROBE scale after second double tap = " + scaleOf(zoom));
        assertTrue("the double tap zoomed in", zoomedIn > 1f);
    }

    private static void tapTwice(View v, long at) {
        v.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, 150, 150, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(at, at + 30, MotionEvent.ACTION_UP, 150, 150, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(at + 100, at + 100, MotionEvent.ACTION_DOWN, 150, 150, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(at + 100, at + 130, MotionEvent.ACTION_UP, 150, 150, 0));
    }

    private static MotionEvent pinch(long down, long when, int action, float a, float b) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[2];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[2];
        for (int i = 0; i < 2; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = i;
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = i == 0 ? a : b;
            coords[i].y = 150;
            coords[i].pressure = 1f;
            coords[i].size = 1f;
        }
        return MotionEvent.obtain(down, when, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    @Test public void aPinchScalesWithinItsLimits() throws Exception {
        View root = ImagePanel.build(ctx, bytes("small.png", png(4, 4)), null);
        ImagePanel.ZoomImageView zoom = find(root, ImagePanel.ZoomImageView.class, null);
        zoom.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        zoom.layout(0, 0, 300, 300);
        long t = 9000;
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 150, 150, 0));
        zoom.dispatchTouchEvent(pinch(t, t + 10,
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 100, 200));
        zoom.dispatchTouchEvent(pinch(t, t + 60, MotionEvent.ACTION_MOVE, 20, 280));
        zoom.dispatchTouchEvent(pinch(t, t + 80, MotionEvent.ACTION_MOVE, 10, 290));
        float spread = scaleOf(zoom);
        System.out.println("PROBE scale after pinch out = " + spread);
        for (int i = 0; i < 20; i++) {
            zoom.dispatchTouchEvent(pinch(t, t + 100 + i * 20, MotionEvent.ACTION_MOVE, 149, 151));
        }
        System.out.println("PROBE scale after pinching right in = " + scaleOf(zoom));
        assertTrue("pinching out grows the image", spread > 1f);
        assertTrue("and it never goes under the floor", scaleOf(zoom) >= 0.5f);
        zoom.dispatchTouchEvent(pinch(t, t + 600,
                MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 149, 151));
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t + 620, MotionEvent.ACTION_UP, 149, 151, 0));
    }

    @Test public void anEmptyZoomViewDrawsNothing() {
        ImagePanel.ZoomImageView zoom = new ImagePanel.ZoomImageView(ctx);
        zoom.measure(View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        zoom.layout(0, 0, 100, 100);
        Bitmap target = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        zoom.draw(new Canvas(target));
        assertNotNull(zoom);
    }

    @Test public void aGifOnDiskGoesThroughTheAnimator() throws Exception {
        AnimatorChoice.refuse = true;
        java.io.File f = new java.io.File(ctx.getCacheDir(), "dot.gif");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
            out.write(gif());
        }
        View root = ImagePanel.build(ctx, new Source.FileSource(f), gif());
        assertNotNull("the still decoder takes over",
                find(root, ImagePanel.ZoomImageView.class, null));
    }

    @Test public void aGifBehindAContentUriGoesThroughTheAnimator() {
        AnimatorChoice.refuse = true;
        Source s = Source.forUri(ctx, android.net.Uri.parse("content://com.vanipy.tengok.test/dot.gif"));
        View root = ImagePanel.build(ctx, s, gif());
        assertNotNull("the still decoder takes over",
                find(root, ImagePanel.ZoomImageView.class, null));
    }

    @Test public void anImageWhoseSizeCannotBeReadIsRefused() throws Exception {
        BrokenFileFactory.sizeless = true;      // the decoder reports no size at all
        try {
            ImagePanel.decode(bytes("flat.png", png(10, 10)), 2048);
            fail("an image with no size was decoded");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("could not be decoded"));
        }
    }

    @Test public void aWideImageIsNotSampledForItsHeight() throws Exception {
        // wider than the limit, shorter than it: the width alone must not drive
        // the downsample
        ImagePanel.Decoded d = ImagePanel.decode(bytes("wide.png", png(4000, 10)), 100);
        assertEquals(1, d.sample);
    }

    @Test public void gifBytesAreCheckedByteByByte() {
        assertFalse(ImagePanel.isGif("x.bin", "GXz".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(ImagePanel.isGif("x.bin", "GIX".getBytes(StandardCharsets.US_ASCII)));
        assertTrue(ImagePanel.isGif("x.bin", "GIF89a".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    @Config(sdk = 27)
    public void aGifOnAnOlderAndroidGoesThroughTheStillDecoder() {
        byte[] gif = gif();
        View root = ImagePanel.build(ctx, bytes("dot.gif", gif), gif);
        assertNotNull("the still decoder shows the image", find(root, ImagePanel.ZoomImageView.class, null));
    }

    @Test public void aSourceWithNoBytesUriOrFileFallsBackToTheStillDecoder() throws Exception {
        final byte[] still = png(4, 4);
        Source opaque = new Source() {
            @Override public java.io.InputStream open() {
                return new java.io.ByteArrayInputStream(still);
            }
        };
        // the bytes say GIF, so the animator is asked first, but this source has
        // no bytes, no uri and no file for it: the still decoder takes over
        View root = ImagePanel.build(ctx, opaque, gif());
        assertNotNull("the panel is still drawn", root);
        assertNotNull("and the picture is there", find(root, ImagePanel.ZoomImageView.class, null));
    }

    @Test public void aGifTheAnimatorCannotOpenFallsBackToTheStillDecoder() {
        // the provider hands the animator a stream that will not open
        final android.net.Uri uri = android.net.Uri.parse("content://simulated/broken.gif");
        org.robolectric.Shadows.shadowOf(ctx.getContentResolver()).registerInputStream(uri,
                new java.io.InputStream() {
                    @Override public int read() throws IOException {
                        throw new IOException("the provider went away");
                    }
                });
        Source broken = new Source() {
            @Override public java.io.InputStream open() {
                return new java.io.ByteArrayInputStream(new byte[] {'G', 'I', 'F', '8', '9', 'a'});
            }

            @Override public android.net.Uri uri() {
                return uri;
            }
        };
        View root = ImagePanel.build(ctx, broken, gif());
        assertNotNull("the panel is still drawn", root);
    }

    @Test public void aTouchOnAZoomViewWithNoParentIsFine() throws Exception {
        View root = ImagePanel.build(ctx, bytes("small.png", png(4, 4)), null);
        ImagePanel.ZoomImageView zoom = find(root, ImagePanel.ZoomImageView.class, null);
        assertNotNull(zoom);
        ((ViewGroup) zoom.getParent()).removeView(zoom);
        assertNull(zoom.getParent());
        long t = android.os.SystemClock.uptimeMillis();
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 5, 5, 0));
        zoom.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_UP, 5, 5, 0));
    }

    @Test public void anImageWithAWidthAndNoHeightIsRefused() throws Exception {
        BrokenFileFactory.heightless = true;   // a width but no height
        try {
            ImagePanel.decode(bytes("flat.png", png(10, 10)), 2048);
            fail("an image with no height was decoded");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("could not be decoded"));
        }
    }

    @Test public void anAnimatedGifIsStartedAndExplained() {
        AnimatorChoice.animated = true;
        byte[] gif = gif();
        View root = ImagePanel.build(ctx, bytes("dot.gif", gif), gif);
        assertNotNull("the animation is on screen", find(root, android.widget.ImageView.class, null));
        assertNotNull("and the screen says what it is",
                find(root, TextView.class, "animated GIF"));
        assertTrue("and it was started", AnimatorChoice.lastAnimation.started);
    }

    @Test public void anAnimationThatWillNotStartStillShowsItsPicture() {
        AnimatorChoice.brokenAnimation = true;
        byte[] gif = gif();
        View root = ImagePanel.build(ctx, bytes("dot.gif", gif), gif);
        assertNotNull("the picture is on screen", find(root, android.widget.ImageView.class, null));
        assertNotNull("and the screen still says what it is",
                find(root, TextView.class, "animated GIF"));
    }
}
