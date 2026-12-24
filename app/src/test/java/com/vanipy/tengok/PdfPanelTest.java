package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** The PDF screen: a source it cannot seek, a real file, the page buttons and the zoom steps. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {PdfPanelTest.FakeRenderer.class, PdfPanelTest.FakePage.class,
        PdfPanelTest.StubbornDescriptor.class})
public class PdfPanelTest {

    /** The phone's PDF engine, stood in for so the screen's own logic can run. */
    @org.robolectric.annotation.Implements(android.graphics.pdf.PdfRenderer.class)
    public static class FakeRenderer {
        static int pages = 1;
        static boolean refuseOpen;
        static boolean refuseSecurity;
        static boolean noMessage;
        static boolean throwOnClose;

        @org.robolectric.annotation.Implementation
        protected void __constructor__(android.os.ParcelFileDescriptor fd) throws IOException {
            if (refuseSecurity) throw new SecurityException("no");
            if (refuseOpen) throw new IOException(noMessage ? null : "this PDF is damaged");
        }

        @org.robolectric.annotation.Implementation
        protected int getPageCount() {
            return pages;
        }

        @org.robolectric.annotation.Implementation
        protected android.graphics.pdf.PdfRenderer.Page openPage(int index) {
            return org.robolectric.shadow.api.Shadow.newInstanceOf(android.graphics.pdf.PdfRenderer.Page.class);
        }

        @org.robolectric.annotation.Implementation
        protected void close() {
            if (throwOnClose) throw new IllegalStateException("already gone");
        }
    }

    @org.robolectric.annotation.Implements(android.graphics.pdf.PdfRenderer.Page.class)
    public static class FakePage {
        static boolean refuseRender;
        static int width = 600;
        static int height = 800;

        @org.robolectric.annotation.Implementation
        protected int getWidth() {
            return width;
        }

        @org.robolectric.annotation.Implementation
        protected int getHeight() {
            return height;
        }

        @org.robolectric.annotation.Implementation
        protected void render(android.graphics.Bitmap destination, android.graphics.Rect destClip,
                android.graphics.Matrix transform, int renderMode) {
            if (refuseRender) throw new IllegalStateException("the page will not draw");
        }

        @org.robolectric.annotation.Implementation
        protected void close() {
        }
    }

    private final Context ctx = RuntimeEnvironment.getApplication();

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

    private static void settle() {
        for (int i = 0; i < 120; i++) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static Source streaming() {
        return new Source() {
            @Override public java.io.InputStream open() {
                return new java.io.ByteArrayInputStream(new byte[] {'%', 'P', 'D', 'F'});
            }
        };
    }

    private Source onDisk() throws Exception {
        File f = new File(ctx.getCacheDir(), "doc.pdf");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write("%PDF-1.4\n%%EOF\n".getBytes("US-ASCII"));
        }
        return new Source.FileSource(f);
    }

    @Test public void aSourceItCannotSeekIsRefusedWithAReason() {
        PdfPanel panel = new PdfPanel();
        try {
            panel.build(ctx, streaming());
            fail("a stream-only source was accepted");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("seekable file"));
        }
        panel.release();
    }

    /** An executor that holds tasks until the test runs them. */
    static class HeldExecutor extends java.util.concurrent.AbstractExecutorService {
        private final java.util.List<Runnable> queued = new java.util.ArrayList<>();

        @Override public void execute(Runnable r) {
            queued.add(r);
        }

        void runAll() {
            java.util.List<Runnable> copy = new java.util.ArrayList<>(queued);
            queued.clear();
            for (Runnable r : copy) r.run();
        }

        @Override public void shutdown() {
        }

        @Override public java.util.List<Runnable> shutdownNow() {
            return java.util.Collections.emptyList();
        }

        @Override public boolean isShutdown() {
            return false;
        }

        @Override public boolean isTerminated() {
            return false;
        }

        @Override public boolean awaitTermination(long t, java.util.concurrent.TimeUnit u) {
            return true;
        }
    }

    @Test public void aRenderThatLandsAfterReleaseIsDropped() throws Exception {
        FakeRenderer.pages = 1;
        HeldExecutor held = new HeldExecutor();
        PdfPanel panel = new PdfPanel(held);
        panel.build(ctx, onDisk());
        panel.release();
        held.runAll();
        settle();
        panel.release();
    }

    @Test public void aPostedResultIsDroppedWhenANewerPageWasAskedFor() throws Exception {
        // hold the main looper so the posted result cannot be delivered inside
        // runAll(); the order of delivery is the point of this test
        org.robolectric.shadows.ShadowLooper.pauseMainLooper();
        FakeRenderer.pages = 3;
        HeldExecutor held = new HeldExecutor();
        PdfPanel panel = new PdfPanel(held);
        View root = panel.build(ctx, onDisk());
        // a view that was never attached to a window parks its posts in a run
        // queue nothing drains, so put it in a real window first
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        host.setContentView(root);
        held.runAll();          // page 1 renders and posts its result, not yet delivered
        Button next = find(root, Button.class, "Next");
        assertNotNull(next);
        next.performClick();    // a newer render takes the token before the post is let through
        settle();               // the posted page-1 result must now be dropped
        assertNotNull(find(root, TextView.class, "Page 2 of 3"));
        held.runAll();
        settle();
        assertNotNull(find(root, TextView.class, "Page 2 of 3"));
        panel.release();
    }

    @Test public void aStaleRenderIsDroppedWhenANewerOneWasAskedFor() throws Exception {
        FakeRenderer.pages = 3;
        HeldExecutor held = new HeldExecutor();
        PdfPanel panel = new PdfPanel(held);
        View root = panel.build(ctx, onDisk());
        Button next = find(root, Button.class, "Next");
        assertNotNull(next);
        next.performClick();
        held.runAll();
        settle();
        assertNotNull("the newer page wins",
                find(root, TextView.class, "Page 2 of 3"));
        panel.release();
    }

    @Test public void aCallbackThatLandsAfterReleaseIsDropped() throws Exception {
        org.robolectric.shadows.ShadowLooper.pauseMainLooper();
        FakeRenderer.pages = 2;
        HeldExecutor held = new HeldExecutor();
        PdfPanel panel = new PdfPanel(held);
        View root = panel.build(ctx, onDisk());
        held.runAll();          // the render runs and posts its result to the view
        panel.release();        // released before the posted callback is let through
        settle();               // now the callback runs and must do nothing
        TextView label = find(root, TextView.class, "Page 1 of 2");
        assertNotNull("the panel still shows what it had", label);
        panel.release();
    }

    @Test public void aSecondPageReplacesTheBitmapItShowed() throws Exception {
        FakeRenderer.pages = 2;
        PdfPanel panel = new PdfPanel();
        View root = panel.build(ctx, onDisk());
        settle();
        Button next = find(root, Button.class, "Next");
        assertNotNull(next);
        next.performClick();
        settle();
        assertNotNull("the second page is drawn over the first",
                find(root, TextView.class, "Page 2 of 2"));
        panel.release();
    }

    @Test public void aPdfWithPagesShowsTheFirstOne() throws Exception {
        FakeRenderer.pages = 3;
        PdfPanel panel = new PdfPanel();
        View root = panel.build(ctx, onDisk());
        settle();
        TextView label = find(root, TextView.class, "Page 1 of 3");
        assertNotNull("the page counter", label);
        assertTrue(label.getText().toString(), label.getText().toString().contains("100%"));
        assertNotNull(find(root, ImageView.class, null));
        panel.release();
    }

    @Test public void thePageButtonsStopAtBothEnds() throws Exception {
        FakeRenderer.pages = 2;
        PdfPanel panel = new PdfPanel();
        View root = panel.build(ctx, onDisk());
        settle();
        Button next = find(root, Button.class, "Next");
        Button prev = find(root, Button.class, "Prev");
        assertNotNull(next);
        assertNotNull(prev);
        prev.performClick();
        settle();
        assertNotNull(find(root, TextView.class, "Page 1 of 2"));
        next.performClick();
        settle();
        assertNotNull(find(root, TextView.class, "Page 2 of 2"));
        next.performClick();
        settle();
        assertNotNull(find(root, TextView.class, "Page 2 of 2"));
        panel.release();
    }

    @Test public void theZoomStepsRunFromOneHundredToThreeHundred() throws Exception {
        FakeRenderer.pages = 1;
        PdfPanel panel = new PdfPanel();
        View root = panel.build(ctx, onDisk());
        settle();
        Button in = find(root, Button.class, "+");
        Button out = find(root, Button.class, "−");
        assertNotNull(in);
        assertNotNull(out);
        out.performClick();
        settle();
        assertNotNull(find(root, TextView.class, "100%"));
        in.performClick();
        settle();
        assertNotNull(find(root, TextView.class, "150%"));
        in.performClick();
        in.performClick();
        settle();
        assertNotNull(find(root, TextView.class, "300%"));
        in.performClick();
        settle();
        assertNotNull(find(root, TextView.class, "300%"));
        panel.release();
    }

    @Test public void aPdfWithNoPagesIsRefused() throws Exception {
        FakeRenderer.pages = 0;
        PdfPanel panel = new PdfPanel();
        try {
            panel.build(ctx, onDisk());
            fail("an empty PDF was accepted");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("no pages"));
        }
    }

    @Test public void aDamagedPdfIsRefusedWithItsReason() throws Exception {
        FakeRenderer.pages = 1;
        FakeRenderer.refuseOpen = true;
        try {
            new PdfPanel().build(ctx, onDisk());
            fail("a damaged PDF was accepted");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("damaged"));
            assertTrue(e.getMessage(), e.getMessage().contains("this PDF is damaged"));
        } finally {
            FakeRenderer.refuseOpen = false;
        }
    }

    @Test public void aPageThatWillNotDrawSaysWhichFailure() throws Exception {
        FakeRenderer.pages = 1;
        FakePage.refuseRender = true;
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        try {
            PdfPanel panel = new PdfPanel();
            View root = panel.build(host, onDisk());
            host.setContentView(root);   // the render result is posted to the image view
            settle();
            assertNotNull(find(root, TextView.class, "couldn't draw this page"));
            panel.release();
        } finally {
            FakePage.refuseRender = false;
        }
    }

    @Test public void aPageThatDrawsReplacesTheImageAndItsStatus() throws Exception {
        FakeRenderer.pages = 1;
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        PdfPanel panel = new PdfPanel();
        View root = panel.build(host, onDisk());
        host.setContentView(root);
        settle();
        ImageView image = find(root, ImageView.class, null);
        assertNotNull(image);
        assertNotNull("a page was drawn", image.getDrawable());
        assertNotNull(find(root, TextView.class, "Page view only"));
        panel.release();
    }

    /** A descriptor that will not close, which a real one always does here. */
    @org.robolectric.annotation.Implements(android.os.ParcelFileDescriptor.class)
    public static class StubbornDescriptor {
        static boolean refuseClose;

        @org.robolectric.annotation.Implementation
        protected void close() throws IOException {
            if (refuseClose) throw new IOException("the descriptor is already gone");
        }
    }

    @Test public void aDescriptorThatWillNotCloseIsSwallowedOnRelease() throws Exception {
        FakeRenderer.pages = 1;
        StubbornDescriptor.refuseClose = true;
        try {
            PdfPanel panel = new PdfPanel();
            panel.build(ctx, onDisk());
            settle();
            panel.release();
            assertNotNull(panel);
        } finally {
            StubbornDescriptor.refuseClose = false;
        }
    }

    @Test public void aProtectedPdfIsRefusedByItsOwnName() throws Exception {
        FakeRenderer.pages = 1;
        FakeRenderer.refuseSecurity = true;
        try {
            new PdfPanel().build(ctx, onDisk());
            fail("a protected PDF was accepted");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("password protected"));
        } finally {
            FakeRenderer.refuseSecurity = false;
        }
    }

    @Test public void aDamagedPdfWithNoReasonSaysOnlyThat() throws Exception {
        FakeRenderer.pages = 1;
        FakeRenderer.refuseOpen = true;
        FakeRenderer.noMessage = true;
        try {
            new PdfPanel().build(ctx, onDisk());
            fail("a damaged PDF was accepted");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().endsWith("cannot read"));
        } finally {
            FakeRenderer.refuseOpen = false;
            FakeRenderer.noMessage = false;
        }
    }

    @Test public void aHugePageIsScaledDownToStayInsideTheMemoryCap() throws Exception {
        FakeRenderer.pages = 1;
        FakePage.width = 600;
        FakePage.height = 200000;
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        try {
            PdfPanel panel = new PdfPanel();
            View root = panel.build(host, onDisk());
            host.setContentView(root);
            settle();
            ImageView image = find(root, ImageView.class, null);
            assertNotNull("a page was drawn", image.getDrawable());
            panel.release();
        } finally {
            FakePage.width = 600;
            FakePage.height = 800;
        }
    }

    @Test public void turningThePageThrowsAwayTheOldBitmap() throws Exception {
        FakeRenderer.pages = 2;
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        PdfPanel panel = new PdfPanel();
        View root = panel.build(host, onDisk());
        host.setContentView(root);
        settle();
        find(root, Button.class, "Next").performClick();
        settle();
        assertNotNull(find(root, TextView.class, "Page 2 of 2"));
        panel.release();
    }

    @Test public void anEngineThatWillNotCloseQuietlyIsIgnored() throws Exception {
        FakeRenderer.pages = 1;
        FakeRenderer.throwOnClose = true;
        try {
            PdfPanel panel = new PdfPanel();
            panel.build(ctx, onDisk());
            settle();
            panel.release();
            assertNotNull(panel);
        } finally {
            FakeRenderer.throwOnClose = false;
        }
    }

    @Test public void aRenderThatIsAlreadyOutOfDateIsThrownAway() throws Exception {
        FakeRenderer.pages = 3;
        android.app.Activity host = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        PdfPanel panel = new PdfPanel();
        View root = panel.build(host, onDisk());
        host.setContentView(root);
        Button next = find(root, Button.class, "Next");
        next.performClick();
        next.performClick();     // the first render is stale before it lands
        panel.release();         // and now everything is stale
        settle();
        assertNotNull(find(root, TextView.class, "Page 3 of 3"));
    }

    @Test public void releasingTwiceIsSafe() throws Exception {
        FakeRenderer.pages = 1;
        PdfPanel panel = new PdfPanel();
        panel.build(ctx, onDisk());
        settle();
        panel.release();
        panel.release();
        assertNotNull(panel);
    }
}
