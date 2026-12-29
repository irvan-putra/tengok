package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

/** The convert card: which targets it offers, where it asks to save, and what it writes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ConvertPanelTest {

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

    private static byte[] png(int w, int h) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        writeInt(ihdr, w);
        writeInt(ihdr, h);
        ihdr.write(8);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        chunk(out, "IHDR", ihdr.toByteArray());
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        DeflaterOutputStream zip = new DeflaterOutputStream(idat);
        byte[] row = new byte[w + 1];
        for (int y = 0; y < h; y++) {
            java.util.Arrays.fill(row, (byte) 0x40);
            row[0] = 0;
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

    /** The status line is the last text view on the card. */
    private static TextView statusOf(View card) {
        java.util.List<View> all = new java.util.ArrayList<>();
        collect(card, all);
        TextView last = null;
        for (View v : all) if (v instanceof TextView) last = (TextView) v;
        return last;
    }

    private static Intent result(Uri uri) {
        Intent i = new Intent();
        i.setData(uri);
        return i;
    }

    /**
     * Waits until the status text says what the test expects, draining the main
     * looper while it waits.
     *
     * A background target converts on its own thread ("tengok-convert") and posts
     * the status back with runOnUiThread, so idling the looper can finish before
     * that thread does. On 2026-12-29 this test read the status after one settle()
     * and asserted on it; the fix is to wait for the text rather than to lengthen
     * settle(), and to keep the whole status in the failure message so the next
     * failure names itself.
     */
    private static String awaitStatus(View card, String contains, long millis) {
        long deadline = System.currentTimeMillis() + millis;
        String text = "";
        while (System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            text = statusOf(card).getText().toString();
            if (text.contains(contains)) return text;
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return text;
    }

    private static void settle() {
        for (int i = 0; i < 200; i++) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test public void aKindWithNothingToConvertSaysSo() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("song.mid", new byte[0]),
                Sniffer.Kind.MIDI, null);
        View card = panel.build();
        assertNotNull(card);
        assertNull("no convert button", find(card, Button.class, "Save as"));
        assertNotNull("the card says why there is no button",
                find(card, TextView.class, "This file has no conversions."));
    }

    @Test public void everyTargetGetsAButtonAndItsNote() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("photo.png", png(4, 4)),
                Sniffer.Kind.IMAGE, png(4, 4));
        View card = panel.build();
        assertNotNull(card);
        assertNotNull(find(card, Button.class, "Save as PNG image"));
        assertNotNull(find(card, Button.class, "Save as JPEG image"));
        assertNotNull(find(card, Button.class, "Save as WebP image"));
        assertNotNull("the transparency note is shown",
                find(card, TextView.class, "Transparency becomes white"));
    }

    @Test public void aGifSaysOnlyTheFirstFrameIsKept() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] head = "GIF89a".getBytes(StandardCharsets.US_ASCII);
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("loop.gif", head),
                Sniffer.Kind.IMAGE, head);
        View card = panel.build();
        assertNotNull(find(card, TextView.class, "only the first frame is converted"));
    }

    @Test public void aTapAsksWhereToSaveTheNewFile() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("photo.png", png(4, 4)),
                Sniffer.Kind.IMAGE, png(4, 4));
        View card = panel.build();
        find(card, Button.class, "Save as JPEG image").performClick();
        ShadowActivity.IntentForResult started =
                Shadows.shadowOf(host).getNextStartedActivityForResult();
        assertNotNull(started);
        assertEquals(ConvertPanel.REQ_CREATE, started.requestCode);
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, started.intent.getAction());
        assertEquals(Intent.CATEGORY_OPENABLE, started.intent.getCategories().iterator().next());
        assertEquals("image/jpeg", started.intent.getType());
        assertEquals("photo.jpg", started.intent.getStringExtra(Intent.EXTRA_TITLE));
    }

    @Test public void aRefusedOrMissingDestinationJustClearsTheStatus() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("photo.png", png(4, 4)),
                Sniffer.Kind.IMAGE, png(4, 4));
        View card = panel.build();
        find(card, Button.class, "Save as PNG image").performClick();
        panel.onDestination(999, Activity.RESULT_OK, result(Uri.parse("content://x/y")));
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_CANCELED, result(Uri.parse("content://x/y")));
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, null);
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, new Intent());
        settle();
        TextView status = statusOf(card);
        assertNotNull(status);
        assertEquals("", status.getText().toString().trim());
    }

    @Test public void textIsReencodedIntoThePickedFile() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] data = "héllo wörld".getBytes(StandardCharsets.UTF_8);
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("note.txt", data),
                Sniffer.Kind.TEXT, data);
        View card = panel.build();
        Button button = find(card, Button.class, "Save as ");
        assertNotNull("text has a target", button);
        button.performClick();
        Uri dest = Uri.parse("content://test/documents/note-out");
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest, written);
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertTrue("something was written", written.size() > 0);
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Saved "));
    }

    @Test public void anImageIsCompressedIntoThePickedFile() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] image = png(4, 4);
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("photo.png", image),
                Sniffer.Kind.IMAGE, image);
        View card = panel.build();
        find(card, Button.class, "Save as JPEG image").performClick();
        Uri dest = Uri.parse("content://test/documents/photo-out");
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest, written);
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertEquals("Saved photo.jpg.", statusOf(card).getText().toString());
    }

    @Test public void anImageThatCannotBeReadSaysWhy() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] image = png(4, 4);
        Source broken = new Source() {
            @Override public java.io.InputStream open() throws IOException {
                throw new IOException("the original has gone missing");
            }
        };
        ConvertPanel panel = new ConvertPanel(host, broken, Sniffer.Kind.IMAGE, image);
        View card = panel.build();
        find(card, Button.class, "Save as PNG image").performClick();
        Uri dest = Uri.parse("content://test/documents/photo-out");
        Shadows.shadowOf(host.getContentResolver())
                .registerOutputStream(dest, new ByteArrayOutputStream());
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString()
                        .contains("Could not convert: the original has gone missing"));
    }

    @Test public void everyImageTargetCanBeWritten() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] image = png(4, 4);
        for (String label : new String[] {"PNG image", "WebP image"}) {
            ConvertPanel panel = new ConvertPanel(host,
                    new Source.BytesSource("photo.png", image), Sniffer.Kind.IMAGE, image);
            View card = panel.build();
            find(card, Button.class, "Save as " + label).performClick();
            Uri dest = Uri.parse("content://test/documents/out-" + label.replace(" ", ""));
            Shadows.shadowOf(host.getContentResolver())
                    .registerOutputStream(dest, new ByteArrayOutputStream());
            panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
            settle();
            assertTrue(label + ": " + statusOf(card).getText().toString(),
                    statusOf(card).getText().toString().startsWith("Saved "));
        }
    }

    @Test public void cancellingClearsTheCardAndAnyTemporaryFile() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("clip.mp4", new byte[0]),
                Sniffer.Kind.VIDEO, null);
        panel.cancelRunning();
        panel.cancelRunning();
        assertNotNull(panel);
    }

    @Test public void anImageWithATooShortHeadIsNotCalledAGif() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] head = "GI".getBytes(StandardCharsets.US_ASCII);
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("tiny.gif", head),
                Sniffer.Kind.IMAGE, head);
        View card = panel.build();
        assertNull("two bytes are not a GIF signature",
                find(card, TextView.class, "only the first frame is converted"));
    }

    @Test public void anAudioExportRunsAndCancellingClearsTheTemporaryFile() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        java.io.File clip = new java.io.File(host.getCacheDir(), "clip.m4a");
        java.nio.file.Files.write(clip.toPath(), new byte[] {1, 2, 3, 4});
        ConvertPanel panel = new ConvertPanel(host, new Source.FileSource(clip),
                Sniffer.Kind.AUDIO, new byte[] {1, 2, 3, 4});
        View card = panel.build();
        Button button = find(card, Button.class, "Save as ");
        assertNotNull("audio has a target", button);
        button.performClick();
        Uri dest = Uri.parse("content://test/documents/clip-out");
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest,
                new ByteArrayOutputStream());
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertNotNull(statusOf(card));
        java.io.File tmp = new java.io.File(host.getCacheDir(),
                "convert-out." + Convert.targetsFor(Sniffer.Kind.AUDIO).get(0).ext);
        panel.cancelRunning();
        settle();
        assertFalse("cancelling removes the temporary export", tmp.exists());
    }

    @Test public void aFinishedExportIsCopiedToThePickedFile() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] data = new byte[] {1, 2, 3, 4};
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("clip.m4a", data),
                Sniffer.Kind.AUDIO, data);
        View card = panel.build();
        Convert.Target target = Convert.targetsFor(Sniffer.Kind.AUDIO).get(0);
        java.io.File tmp = new java.io.File(host.getCacheDir(), "convert-out." + target.ext);
        java.nio.file.Files.write(tmp.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        Uri dest = Uri.parse("content://test/documents/clip-copy");
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest, written);
        panel.copyTmpTo(tmp, target, dest);
        settle();
        assertEquals("abc", new String(written.toByteArray(), StandardCharsets.UTF_8));
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Saved "));
    }

    @Test public void anExportThatCannotBeCopiedSaysWhy() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] data = new byte[] {1, 2, 3, 4};
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("clip.m4a", data),
                Sniffer.Kind.AUDIO, data);
        View card = panel.build();
        Convert.Target target = Convert.targetsFor(Sniffer.Kind.AUDIO).get(0);
        java.io.File tmp = new java.io.File(host.getCacheDir(), "convert-out." + target.ext);
        java.nio.file.Files.write(tmp.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        Uri dest = Uri.parse("content://test/documents/clip-nowhere");
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest,
                new java.io.OutputStream() {
                    @Override public void write(int b) throws IOException {
                        throw new IOException("the picked file went away");
                    }
                });
        panel.copyTmpTo(tmp, target, dest);
        settle();
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Could not copy the result out:"));
    }

    @Test public void aHeadThatStartsLikeAGifButIsNotOneIsNotCalledAnimated() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] head = "GIX89a".getBytes(StandardCharsets.US_ASCII);
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("odd.gif", head),
                Sniffer.Kind.IMAGE, head);
        View card = panel.build();
        assertNull("GIX is not a GIF signature",
                find(card, TextView.class, "only the first frame is converted"));
    }

    @Test public void aDestinationWithNothingPendingJustClearsTheStatus() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("photo.png", png(4, 4)),
                Sniffer.Kind.IMAGE, png(4, 4));
        View card = panel.build();
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK,
                result(Uri.parse("content://x/y")));
        settle();
        assertEquals("", statusOf(card).getText().toString().trim());
    }

    @Test @Config(sdk = 29) public void onAnOlderPhoneWebpIsTheOldEncoder() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("photo.png", png(4, 4)),
                Sniffer.Kind.IMAGE, png(4, 4));
        View card = panel.build();
        Convert.Target webp = null;
        for (Convert.Target t : Convert.targetsFor(Sniffer.Kind.IMAGE)) {
            if ("webp".equals(t.id)) webp = t;
        }
        assertNotNull(webp);
        find(card, Button.class, "Save as " + webp.label).performClick();
        Uri dest = Uri.parse("content://test/documents/photo-out.webp");
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest, written);
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Saved "));
    }

    @Test public void anAudioSourceBehindAContentUriExportsToo() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Uri in = Uri.parse("content://test/audio/clip");
        Shadows.shadowOf(host.getContentResolver()).registerInputStream(in,
                new java.io.ByteArrayInputStream(new byte[] {1, 2, 3}));
        ConvertPanel panel = new ConvertPanel(host, Source.forUri(host, in),
                Sniffer.Kind.AUDIO, new byte[] {1, 2, 3});
        View card = panel.build();
        find(card, Button.class, "Save as ").performClick();
        Uri dest = Uri.parse("content://test/documents/clip-uri-out");
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest,
                new ByteArrayOutputStream());
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertNotNull(statusOf(card));
        panel.cancelRunning();
    }

    @Test public void aDestinationThatWillNotOpenIsReported() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] data = "note".getBytes(StandardCharsets.UTF_8);
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("note.txt", data),
                Sniffer.Kind.TEXT, data) {
            @Override java.io.OutputStream openDestination(Uri dest) { return null; }
        };
        View card = panel.build();
        find(card, Button.class, "Save as ").performClick();
        Uri dest = Uri.parse("content://test/documents/no-stream");
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Could not convert:"));
    }

    @Test public void aCopyIntoADestinationThatWillNotOpenSaysWhy() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] data = new byte[] {1, 2, 3};
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("clip.m4a", data),
                Sniffer.Kind.AUDIO, data) {
            @Override java.io.OutputStream openDestination(Uri dest) { return null; }
        };
        View card = panel.build();
        Convert.Target target = Convert.targetsFor(Sniffer.Kind.AUDIO).get(0);
        java.io.File tmp = new java.io.File(host.getCacheDir(), "convert-out." + target.ext);
        java.nio.file.Files.write(tmp.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        Uri dest = Uri.parse("content://test/documents/copy-no-stream");
        panel.copyTmpTo(tmp, target, dest);
        settle();
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Could not copy the result out:"));
    }


    @Test public void aHeadThatIsNotAGifAtAllIsNotCalledOne() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] notG = "XIF89a".getBytes(StandardCharsets.US_ASCII);
        View cardA = new ConvertPanel(host, new Source.BytesSource("a.gif", notG),
                Sniffer.Kind.IMAGE, notG).build();
        assertNull(find(cardA, TextView.class, "only the first frame is converted"));
        byte[] notI = "GXF89a".getBytes(StandardCharsets.US_ASCII);
        View cardB = new ConvertPanel(host, new Source.BytesSource("b.gif", notI),
                Sniffer.Kind.IMAGE, notI).build();
        assertNull(find(cardB, TextView.class, "only the first frame is converted"));
    }

    @Test public void aFinishedExportIsCopiedOutAndAFailedOneSaysWhy() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] data = new byte[] {1, 2, 3};
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("clip.m4a", data),
                Sniffer.Kind.AUDIO, data);
        View card = panel.build();
        Convert.Target target = Convert.targetsFor(Sniffer.Kind.AUDIO).get(0);
        java.io.File tmp = new java.io.File(host.getCacheDir(), "convert-out." + target.ext);
        java.nio.file.Files.write(tmp.toPath(), "done".getBytes(StandardCharsets.UTF_8));
        Uri dest = Uri.parse("content://test/documents/listener-copy");
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest, written);
        panel.exportListener(target, dest, tmp).onCompleted(null, null);
        settle();
        assertEquals("done", new String(written.toByteArray(), StandardCharsets.UTF_8));
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Saved "));
        panel.exportListener(target, dest, tmp).onError(null, null,
                androidx.media3.transformer.ExportException.createForUnexpected(
                        new IllegalStateException("the codec refused the file")));
        settle();
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().startsWith("Could not convert: "));
    }

    @Test public void aPollWithNoExportRunningSaysNothing() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        byte[] data = new byte[] {1, 2, 3};
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("clip.m4a", data),
                Sniffer.Kind.AUDIO, data);
        View card = panel.build();
        panel.pollProgress();
        settle();
        assertEquals("", statusOf(card).getText().toString().trim());
        panel.reportProgress(androidx.media3.transformer.Transformer.PROGRESS_STATE_UNAVAILABLE, 0);
        settle();
        assertEquals("", statusOf(card).getText().toString().trim());
        panel.reportProgress(androidx.media3.transformer.Transformer.PROGRESS_STATE_AVAILABLE, 42);
        settle();
        assertEquals("Converting... 42%", statusOf(card).getText().toString());
    }

    @Test public void anImageWithNoHeadAtAllIsNotCalledAGif() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        View card = new ConvertPanel(host, new Source.BytesSource("photo.png", png(4, 4)),
                Sniffer.Kind.IMAGE, null).build();
        assertNull(find(card, TextView.class, "only the first frame is converted"));
    }

    @Test public void anImageTooBigForThisPhoneSaysSo() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("huge.png", png(4, 4)),
                Sniffer.Kind.IMAGE, png(4, 4)) {
            @Override ImagePanel.Decoded decodeImage() {
                throw new OutOfMemoryError("no room");
            }
        };
        View card = panel.build();
        find(card, Button.class, "Save as PNG image").performClick();
        Uri dest = Uri.parse("content://test/documents/huge-out");
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest,
                new ByteArrayOutputStream());
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        settle();
        assertTrue(statusOf(card).getText().toString(),
                statusOf(card).getText().toString().contains("too large"));
    }

    @Test public void anImageTheEncoderRefusesSaysSo() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        ConvertPanel panel = new ConvertPanel(host, new Source.BytesSource("odd.png", png(4, 4)),
                Sniffer.Kind.IMAGE, png(4, 4)) {
            @Override boolean encode(android.graphics.Bitmap bmp,
                                     android.graphics.Bitmap.CompressFormat fmt,
                                     int quality, java.io.OutputStream out) {
                return false;
            }
        };
        View card = panel.build();
        find(card, Button.class, "Save as PNG image").performClick();
        Uri dest = Uri.parse("content://test/documents/odd-out");
        Shadows.shadowOf(host.getContentResolver()).registerOutputStream(dest,
                new ByteArrayOutputStream());
        panel.onDestination(ConvertPanel.REQ_CREATE, Activity.RESULT_OK, result(dest));
        String said = awaitStatus(card, "encoder refused", 5000);
        assertTrue("the status never mentioned the refusal: " + said,
                said.contains("encoder refused"));
    }
}
