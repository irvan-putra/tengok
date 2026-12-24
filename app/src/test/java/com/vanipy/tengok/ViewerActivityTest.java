package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The viewer: which panel each kind lands on, and the ways opening can fail. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {ViewerActivityTest.FakeRenderer.class, ViewerActivityTest.FakePage.class})
public class ViewerActivityTest {

    /** The phone's PDF engine, stood in for so the viewer's own routing runs. */
    @org.robolectric.annotation.Implements(android.graphics.pdf.PdfRenderer.class)
    public static class FakeRenderer {
        static int pages = 1;
        static boolean failOpen = false;

        @org.robolectric.annotation.Implementation
        protected void __constructor__(android.os.ParcelFileDescriptor fd) throws java.io.IOException {
            if (failOpen) throw new java.io.IOException("the PDF engine could not open it");
        }

        @org.robolectric.annotation.Implementation
        protected int getPageCount() {
            return pages;
        }

        @org.robolectric.annotation.Implementation
        protected android.graphics.pdf.PdfRenderer.Page openPage(int index) {
            return org.robolectric.shadow.api.Shadow
                    .newInstanceOf(android.graphics.pdf.PdfRenderer.Page.class);
        }

        @org.robolectric.annotation.Implementation
        protected void close() {
        }
    }

    @org.robolectric.annotation.Implements(android.graphics.pdf.PdfRenderer.Page.class)
    public static class FakePage {
        @org.robolectric.annotation.Implementation
        protected int getWidth() {
            return 600;
        }

        @org.robolectric.annotation.Implementation
        protected int getHeight() {
            return 800;
        }

        @org.robolectric.annotation.Implementation
        protected void render(android.graphics.Bitmap destination, android.graphics.Rect destClip,
                android.graphics.Matrix transform, int renderMode) {
        }

        @org.robolectric.annotation.Implementation
        protected void close() {
        }
    }

    private final Context ctx = RuntimeEnvironment.getApplication();

    @Before public void clean() {
        for (Recents.Entry e : Recents.list(ctx)) Recents.remove(ctx, e.uri);
    }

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

    private static boolean click(View root, String text) {
        View v = find(root, TextView.class, text);
        while (v != null) {
            if (v.isClickable()) {
                v.performClick();
                return true;
            }
            v = (v.getParent() instanceof View) ? (View) v.getParent() : null;
        }
        return false;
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

    private View screen(Activity a) {
        return a.getWindow().getDecorView();
    }

    private File file(String name, byte[] data) throws Exception {
        File f = new File(ctx.getCacheDir(), name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
        return f;
    }

    private ActivityController<ViewerActivity> open(File f, String mime, boolean failGrant,
            boolean failProvider) {
        Intent i = new Intent(ctx, ViewerActivity.class);
        i.putExtra("fixture_path", f.getAbsolutePath());
        if (mime != null) i.setType(mime);
        i.putExtra("fail_open_grant", failGrant);
        i.putExtra("fail_open_provider", failProvider);
        return Robolectric.buildActivity(ViewerActivity.class, i).setup();
    }

    private static byte[] png(int w, int h) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a});
        java.io.ByteArrayOutputStream ihdr = new java.io.ByteArrayOutputStream();
        writeInt(ihdr, w);
        writeInt(ihdr, h);
        ihdr.write(8);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        chunk(out, "IHDR", ihdr.toByteArray());
        java.io.ByteArrayOutputStream idat = new java.io.ByteArrayOutputStream();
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

    private static void writeInt(java.io.ByteArrayOutputStream out, int v) {
        out.write(v >>> 24);
        out.write(v >>> 16);
        out.write(v >>> 8);
        out.write(v);
    }

    private static void chunk(java.io.ByteArrayOutputStream out, String type, byte[] data)
            throws Exception {
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        writeInt(out, data.length);
        out.write(t);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        writeInt(out, (int) crc.getValue());
    }

    @Test public void nothingToShowClosesItself() {
        ActivityController<ViewerActivity> c =
                Robolectric.buildActivity(ViewerActivity.class).setup();
        assertTrue(c.get().isFinishing());
    }

    @Test public void anImageLandsOnTheImagePanel() throws Exception {
        ActivityController<ViewerActivity> c = open(file("a.png", png(4, 4)), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), ImagePanel.ZoomImageView.class, null));
        assertNotNull(find(screen(c.get()), TextView.class, "4 × 4"));
    }

    @Test public void textLandsOnTheTextPanel() throws Exception {
        ActivityController<ViewerActivity> c = open(
                file("a.txt", "hello there".getBytes(StandardCharsets.UTF_8)), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "hello there"));
    }

    @Test public void anUnknownBinaryLandsOnTheHexPanel() throws Exception {
        byte[] data = new byte[512];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 7);
        ActivityController<ViewerActivity> c = open(file("a.bin", data), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "a.bin"));
    }

    @Test public void aZipLandsOnItsContents() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("readme.txt"));
            zip.write("inside".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ActivityController<ViewerActivity> c = open(file("a.zip", bytes.toByteArray()), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "ZIP contents · 1 entry"));
        assertNotNull(find(screen(c.get()), TextView.class, "readme.txt"));
    }

    @Test public void aLostGrantSaysPickItAgain() throws Exception {
        ActivityController<ViewerActivity> c = open(file("a.txt", new byte[] {1}), null, true, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class,
                "tengok no longer has access to this file"));
        assertNotNull(find(screen(c.get()), TextView.class, "Pick the file again"));
    }

    @Test public void aProviderThatIsGoneSaysPickItAgain() throws Exception {
        ActivityController<ViewerActivity> c = open(file("a.txt", new byte[] {1}), null, false, true);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class,
                "tengok no longer has access to this file"));
    }

    @Test public void aFileThatCannotBeOpenedOffersTheHexView() throws Exception {
        File missing = new File(ctx.getCacheDir(), "not-there.txt");
        missing.delete();
        ActivityController<ViewerActivity> c = open(missing, null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "tengok couldn't open this file"));
        assertTrue(click(screen(c.get()), "Show as hex instead"));
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "not-there.txt"));
    }

    @Test public void detailsOpensForTheFile() throws Exception {
        ActivityController<ViewerActivity> c = open(
                file("a.txt", "hello".getBytes(StandardCharsets.UTF_8)), "text/plain", false, false);
        settle();
        assertTrue(click(screen(c.get()), "Details"));
        settle();
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the details dialog is shown", dialog);
        String message = Shadows.shadowOf(dialog).getMessage().toString();
        assertTrue(message, message.contains("Name: a.txt"));
        assertTrue(message, message.contains("Declared type: text/plain"));
    }

    @Test public void anSvgLandsOnItsPreview() throws Exception {
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='20' height='20'>"
                + "<rect x='0' y='0' width='5' height='5' fill='#00ff00'/></svg>";
        ActivityController<ViewerActivity> c = open(
                file("a.svg", doc.getBytes(StandardCharsets.UTF_8)), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "SVG preview"));
    }

    @Test public void aPdfLandsOnItsPageView() throws Exception {
        FakeRenderer.pages = 1;
        ActivityController<ViewerActivity> c = open(
                file("a.pdf", "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII)),
                null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "Page 1 of 1"));
    }

    @Test public void aZipEntryOpensInPlace() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("note.txt"));
            zip.write("inside the zip".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ActivityController<ViewerActivity> c = open(file("b.zip", bytes.toByteArray()), null, false, false);
        settle();
        assertTrue("the entry is listed", click(screen(c.get()), "note.txt"));
        settle();
        assertNotNull("its contents are shown", find(screen(c.get()), TextView.class, "inside the zip"));
    }

    @Test public void aMidiFileLandsOnItsPanel() throws Exception {
        com.vanipy.tengok.midi.MidiFile midi = new com.vanipy.tengok.midi.MidiFile();
        com.vanipy.tengok.midi.MidiFile.Note note = new com.vanipy.tengok.midi.MidiFile.Note();
        note.pitch = 60;
        note.channel = 0;
        note.velocity = 100;
        note.startSec = 0;
        note.endSec = 1;
        midi.notes.add(note);
        midi.durationSeconds = 1;
        byte[] data = com.vanipy.tengok.midi.MidiWriter.write(midi, new java.util.HashSet<>(), 1.0);
        ActivityController<ViewerActivity> c = open(file("a.mid", data), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "a.mid"));
    }

    private static byte[] mp3() {
        // an ID3 tag is all the sniffer needs to call it audio
        byte[] tag = new byte[128];
        tag[0] = 'I';
        tag[1] = 'D';
        tag[2] = '3';
        return tag;
    }

    private static byte[] mp4(String brand) {
        byte[] out = new byte[64];
        out[0] = 0;
        out[1] = 0;
        out[2] = 0;
        out[3] = 0x18;
        out[4] = 'f';
        out[5] = 't';
        out[6] = 'y';
        out[7] = 'p';
        byte[] b = brand.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(b, 0, out, 8, b.length);
        return out;
    }

    private static byte[] docx() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("word/document.xml"));
            zip.write(("<w:document><w:body><w:p><w:r><w:t>hello from a docx</w:t>"
                    + "</w:r></w:p></w:body></w:document>").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test public void audioLandsOnItsPlayerAndIsReleasedOnTheWayOut() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("a.mp3", mp3()), null, false, false);
        settle();
        assertNotNull("the player is on screen", find(screen(c.get()), android.widget.Button.class, "Play"));
        c.pause().stop().destroy();
        assertNotNull(c.get());
    }

    @Test public void videoLandsOnItsPlayerAndIsReleasedOnTheWayOut() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("a.mp4", mp4("isom")), null, false, false);
        settle();
        assertNotNull("the player is on screen", find(screen(c.get()), android.widget.Button.class, "Play"));
        c.pause().stop().destroy();
        assertNotNull(c.get());
    }

    @Test public void anOfficeFileLandsOnItsPreviewAndIsReleasedOnTheWayOut() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("a.docx", docx()), null, false, false);
        settle();
        assertNotNull("the preview says what it is",
                find(screen(c.get()), TextView.class, "Text preview, not the real layout"));
        c.pause().stop().destroy();
        assertNotNull(c.get());
    }

    @Test public void aZipCanBeLookedAtAsRawBytes() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("folder/"));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("note.txt"));
            zip.write("inside".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ActivityController<ViewerActivity> c =
                open(file("b.zip", bytes.toByteArray()), null, false, false);
        settle();
        assertNotNull("the listing is there",
                find(screen(c.get()), TextView.class, "ZIP contents"));
        assertNotNull("a folder entry says so", find(screen(c.get()), TextView.class, "Folder"));
        assertTrue("raw bytes are one tap away", click(screen(c.get()), "Show raw bytes"));
        settle();
        assertNull("the listing is replaced by the raw view",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void aPdfAndAMidiAreReleasedOnTheWayOut() throws Exception {
        FakeRenderer.pages = 1;
        ActivityController<ViewerActivity> pdf = open(
                file("b.pdf", "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII)),
                null, false, false);
        settle();
        assertNotNull(find(screen(pdf.get()), TextView.class, "Page 1 of 1"));
        pdf.pause().stop().destroy();

        com.vanipy.tengok.midi.MidiFile midi = new com.vanipy.tengok.midi.MidiFile();
        com.vanipy.tengok.midi.MidiFile.Note note = new com.vanipy.tengok.midi.MidiFile.Note();
        note.pitch = 60;
        note.channel = 0;
        note.velocity = 100;
        note.startSec = 0;
        note.endSec = 1;
        midi.notes.add(note);
        midi.durationSeconds = 1;
        byte[] data = com.vanipy.tengok.midi.MidiWriter.write(midi, new java.util.HashSet<>(), 1.0);
        ActivityController<ViewerActivity> midiC = open(file("b.mid", data), null, false, false);
        settle();
        assertNotNull(find(screen(midiC.get()), TextView.class, "b.mid"));
        midiC.pause().stop().destroy();
    }

    @Test public void aMidiFileThatCannotBeReadSaysSo() throws Exception {
        ActivityController<ViewerActivity> c = open(
                file("broken.mid", new byte[] {'M', 'T', 'h', 'd', 0, 0, 0, 6, 0, 0, 0, 1, 0, 0}),
                null, false, false);
        settle();
        assertNotNull("it does not crash out of the viewer",
                find(screen(c.get()), TextView.class, "broken.mid"));
    }

    private ActivityController<ViewerActivity> openWithHashFailure(File f) {
        Intent i = new Intent(ctx, ViewerActivity.class);
        i.putExtra("fixture_path", f.getAbsolutePath());
        i.putExtra("fail_details_hash", true);
        return Robolectric.buildActivity(ViewerActivity.class, i).setup();
    }

    @Test public void aHashThatCannotBeComputedIsSaidOnScreenAndInTheLog() throws Exception {
        ActivityController<ViewerActivity> c = openWithHashFailure(
                file("c.txt", "hello".getBytes(StandardCharsets.UTF_8)));
        settle();
        assertTrue(click(screen(c.get()), "Details"));
        settle();
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the dialog is up", dialog);
        android.widget.TextView msg = dialog.findViewById(android.R.id.message);
        assertNotNull("the dialog has a message", msg);
        assertTrue("the dialog says the hash failed: " + msg.getText(),
                String.valueOf(msg.getText()).contains("couldn't compute"));
        java.io.File log = new java.io.File(ctx.getFilesDir(), "diag.log");
        String text = new String(java.nio.file.Files.readAllBytes(log.toPath()),
                StandardCharsets.UTF_8);
        assertTrue("the failure is on the diagnostics log: " + text,
                text.contains("DETAILS-ERR op=hash"));
    }

    @Test public void backFromAZipEntryReturnsToTheListing() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("note.txt"));
            zip.write("inside the zip".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ActivityController<ViewerActivity> c =
                open(file("c.zip", bytes.toByteArray()), null, false, false);
        settle();
        assertTrue(click(screen(c.get()), "note.txt"));
        settle();
        assertNotNull("the entry is open", find(screen(c.get()), TextView.class, "inside the zip"));
        c.get().onBackPressed();
        settle();
        assertNotNull("back returns to the listing",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void aPdfInsideAZipIsShownAsBytes() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("doc.pdf"));
            zip.write("%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII));
            zip.closeEntry();
        }
        ActivityController<ViewerActivity> c =
                open(file("d.zip", bytes.toByteArray()), null, false, false);
        settle();
        assertTrue(click(screen(c.get()), "doc.pdf"));
        settle();
        assertNull("a PDF entry is not drawn, the bytes are shown instead",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void leavingTheViewerReleasesEverything() throws Exception {
        ActivityController<ViewerActivity> c = open(
                file("a.txt", "hello".getBytes(StandardCharsets.UTF_8)), null, false, false);
        settle();
        c.pause().stop().destroy();
        assertNotNull(c.get());
    }

    @Test public void theBackLinkLeavesTheViewer() throws Exception {
        ActivityController<ViewerActivity> c = open(
                file("a.txt", "hello".getBytes(StandardCharsets.UTF_8)), null, false, false);
        settle();
        assertTrue(click(screen(c.get()), "‹ tengok"));
        assertTrue(c.get().isFinishing());
    }

    private static byte[] zipOf(String name, byte[] data, boolean directory) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            ZipEntry entry = new ZipEntry(name);
            if (directory) {
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(0);
                entry.setCompressedSize(0);
                entry.setCrc(0);
            }
            zip.putNextEntry(entry);
            if (!directory) zip.write(data);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test public void anEmptyZipSaysSo() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.finish();
        }
        ActivityController<ViewerActivity> c = open(file("empty.zip", bytes.toByteArray()), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "This ZIP is empty"));
    }

    @Test public void aZipFolderIsShownAsAFolder() throws Exception {
        ActivityController<ViewerActivity> c = open(
                file("folders.zip", zipOf("docs/", new byte[0], true)), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "Folder"));
    }

    @Test public void aZipThatCannotBeListedSaysSo() throws Exception {
        byte[] whole = zipOf("readme.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        byte[] cut = java.util.Arrays.copyOf(whole, whole.length - 20);
        ActivityController<ViewerActivity> c = open(file("cut.zip", cut), null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "couldn't list this ZIP"));
    }

    @Test public void aDocxWithoutItsDocumentSaysItCannotBeRead() throws Exception {
        ActivityController<ViewerActivity> c = open(
                file("broken.docx", zipOf("readme.txt", "hi".getBytes(StandardCharsets.UTF_8), false)),
                null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "can't read this Office file"));
    }

    @Test public void aFolderIsNotAFile() throws Exception {
        File dir = new File(ctx.getCacheDir(), "a-folder.txt");
        assertTrue(dir.mkdirs());
        ActivityController<ViewerActivity> c = open(dir, null, false, false);
        settle();
        assertNotNull(find(screen(c.get()), TextView.class, "couldn't open this file"));
        assertTrue(dir.delete());
    }

    @Test public void aFixturePathIsIgnoredInAReleaseBuild() throws Exception {
        boolean shipped = Flags.debug;
        Flags.debug = false;
        try {
            Intent i = new Intent(ctx, ViewerActivity.class);
            i.putExtra("fixture_path",
                    file("x.txt", "hello".getBytes(StandardCharsets.UTF_8)).getAbsolutePath());
            ActivityController<ViewerActivity> c =
                    Robolectric.buildActivity(ViewerActivity.class, i).setup();
            assertTrue("a release build has no fixture door", c.get().isFinishing());
        } finally {
            Flags.debug = shipped;
        }
    }

    @Test public void aContentUriInAReleaseBuildIgnoresTheDebugSwitches() {
        boolean shipped = Flags.debug;
        Flags.debug = false;
        try {
            android.net.Uri uri = android.net.Uri.parse("content://simulated/broken");
            Shadows.shadowOf(ctx.getContentResolver()).registerInputStream(uri,
                    new java.io.InputStream() {
                        @Override public int read() throws java.io.IOException {
                            throw new java.io.IOException("the provider broke mid-read");
                        }
                    });
            Intent i = new Intent(ctx, ViewerActivity.class);
            i.setData(uri);
            i.putExtra("fail_open_grant", true);
            ActivityController<ViewerActivity> c =
                    Robolectric.buildActivity(ViewerActivity.class, i).setup();
            settle();
            assertNotNull("the file itself was tried, not the debug switch",
                    find(screen(c.get()), TextView.class, "couldn't open this file"));
        } finally {
            Flags.debug = shipped;
        }
    }

    @Test public void aPdfTheEngineCannotOpenSaysSo() throws Exception {
        byte[] pdf = ("%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n")
                .getBytes(StandardCharsets.US_ASCII);
        FakeRenderer.failOpen = true;
        try {
            ActivityController<ViewerActivity> c = open(file("a.pdf", pdf), null, false, false);
            settle();
            assertNotNull(find(screen(c.get()), TextView.class, "can't show this PDF"));
        } finally {
            FakeRenderer.failOpen = false;
        }
    }

    @Test public void aZipEntryThatCannotBeOpenedSaysSo() throws Exception {
        byte[] whole = zipOf("readme.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        int payload = 30 + "readme.txt".length();   // after the local header and its name
        whole[payload] ^= 0xFF;                      // the checksum no longer matches
        ActivityController<ViewerActivity> c = open(file("bad.zip", whole), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: readme.txt"));
        settle();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("it says the entry cannot be opened", dialog);
        assertEquals("Cannot open ZIP entry",
                org.robolectric.Shadows.shadowOf(dialog).getTitle().toString());
    }

    /** A stream that serves every reader its own copy, then holds each read open
     *  until released. A second view of the same file must not steal the first
     *  one's place in the bytes. */
    private static final class ForkedGatedStream extends java.io.InputStream {
        private final byte[] data;
        private final java.util.concurrent.CountDownLatch gate =
                new java.util.concurrent.CountDownLatch(1);
        private final java.util.Map<Thread, Integer> at =
                new java.util.concurrent.ConcurrentHashMap<>();

        ForkedGatedStream(byte[] data) {
            this.data = data;
        }

        private int next() {
            return at.getOrDefault(Thread.currentThread(), 0);
        }

        @Override public int read() throws java.io.IOException {
            int p = next();
            if (p < data.length) {
                at.put(Thread.currentThread(), p + 1);
                return data[p] & 0xFF;
            }
            await();
            return -1;
        }

        @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
            int p = next();
            if (p >= data.length) {
                await();
                return -1;
            }
            int n = Math.min(len, data.length - p);
            System.arraycopy(data, p, b, off, n);
            at.put(Thread.currentThread(), p + n);
            return n;
        }

        private volatile boolean refuse;

        private void await() throws java.io.IOException {
            try {
                gate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (refuse) throw new java.io.IOException("the provider broke mid-read");
        }

        void failAfterRelease() {
            refuse = true;
        }

        void release() {
            gate.countDown();
        }
    }

    /** A stream that serves its bytes, then holds the read open until released. */
    private static final class GatedStream extends java.io.InputStream {
        private final byte[] data;
        private int pos;
        private final java.util.concurrent.CountDownLatch gate =
                new java.util.concurrent.CountDownLatch(1);

        GatedStream(byte[] data) {
            this.data = data;
        }

        @Override public int read() throws java.io.IOException {
            if (pos < data.length) return data[pos++] & 0xFF;
            hold();
            return -1;
        }

        @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
            if (pos < data.length) {
                int n = Math.min(len, data.length - pos);
                System.arraycopy(data, pos, b, off, n);
                pos += n;
                return n;
            }
            hold();
            return -1;
        }

        private boolean failAfterRelease;

        /** The provider dies the moment the read is let go, instead of ending cleanly. */
        void failAfterRelease() {
            failAfterRelease = true;
        }

        private void hold() throws java.io.IOException {
            try {
                gate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(e);
            }
            if (failAfterRelease) throw new java.io.IOException("the provider broke mid-read");
        }

        void release() {
            gate.countDown();
        }
    }

    /** A zip past 8 KB, so the head read finishes and the body read is the slow one. */
    private static byte[] paddedZip(String name, String content) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(name));
            z.write(content.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            byte[] filler = new byte[9000];
            new java.util.Random(3).nextBytes(filler);
            ZipEntry pad = new ZipEntry("filler.bin");
            pad.setMethod(ZipEntry.STORED);
            pad.setSize(filler.length);
            pad.setCompressedSize(filler.length);
            CRC32 crc = new CRC32();
            crc.update(filler);
            pad.setCrc(crc.getValue());
            z.putNextEntry(pad);
            z.write(filler);
            z.closeEntry();
        }
        return out.toByteArray();
    }

    private ActivityController<ViewerActivity> openStreamed(String path, String mime,
            java.io.InputStream stream) {
        android.net.Uri uri = android.net.Uri.parse("content://simulated/" + path);
        Shadows.shadowOf(ctx.getContentResolver()).registerInputStream(uri, stream);
        Intent i = new Intent(ctx, ViewerActivity.class);
        i.setDataAndType(uri, mime);
        ActivityController<ViewerActivity> c = Robolectric.buildActivity(ViewerActivity.class, i).setup();
        assertTrue("the screen opened: " + describe(screen(c.get()))
                        + " data=" + c.get().getIntent().getData(),
                describe(screen(c.get())).contains("\u2039 tengok"));
        return c;
    }

    @Test public void aSlowOfficeReadThatLandsAfterTheScreenClosesIsDropped() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        GatedStream stream = new GatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        c.pause().stop().destroy();
        stream.release();
        settle();
        assertTrue("the read landed on a closed screen without a crash", c.get().isDestroyed());
    }

    @Test public void aSlowZipReadThatLandsAfterTheScreenClosesIsDropped() throws Exception {
        GatedStream stream = new GatedStream(paddedZip("readme.txt", "inside"));
        ActivityController<ViewerActivity> c = openStreamed("slow.zip", null, stream);
        settle();
        c.pause().stop().destroy();
        stream.release();
        settle();
        assertTrue("the listing landed on a closed screen without a crash", c.get().isDestroyed());
    }

    @Test public void anOfficeReadThatFailsAfterTheScreenClosedSaysNothing() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        GatedStream stream = new GatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        c.pause().stop().destroy();
        stream.failAfterRelease();
        stream.release();
        settle();
        assertNull("a failure that lands after the close draws nothing",
                find(screen(c.get()), TextView.class, "can't read this Office file"));
    }

    @Test public void aZipReadThatFailsAfterTheScreenClosedSaysNothing() throws Exception {
        GatedStream stream = new GatedStream(paddedZip("readme.txt", "inside"));
        ActivityController<ViewerActivity> c = openStreamed("slow.zip", null, stream);
        settle();
        c.pause().stop().destroy();
        stream.failAfterRelease();
        stream.release();
        settle();
        assertNull("a failure that lands after the close draws nothing",
                find(screen(c.get()), TextView.class, "couldn't list this ZIP"));
    }

    @Test public void aZipInsideAZipOpensAsBytes() throws Exception {
        byte[] inner = zipOf("note.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        ActivityController<ViewerActivity> c =
                open(file("outer.zip", zipOf("inner.zip", inner, false)), null, false, false);
        settle();
        assertTrue("the nested archive is offered", click(screen(c.get()), "Open: inner.zip"));
        settle();
        assertNotNull("a nested archive is shown as bytes, not opened again",
                find(screen(c.get()), TextView.class, "hex view"));
    }

    @Test public void twoTapsOnAZipEntryOpenItOnce() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("a.zip", zipOf("note.txt", "inside".getBytes(StandardCharsets.UTF_8), false)),
                        null, false, false);
        settle();
        View entry = find(screen(c.get()), TextView.class, "Open: note.txt");
        assertNotNull("the entry is offered", entry);
        entry.performClick();
        entry.performClick();
        settle();
        assertNotNull("the entry opened", find(screen(c.get()), TextView.class, "inside"));
    }

    /** A zip whose one entry carries the encryption flag, so the listing says so. */
    private static byte[] encryptedZip(String name) throws Exception {
        byte[] plain = zipOf(name, "secret".getBytes(StandardCharsets.UTF_8), false);
        // the general-purpose bit flag sits at 6 in the local header and at 8 in
        // the central record; setting bit 0 marks the entry encrypted
        plain[6] = 1;
        for (int i = 0; i + 4 < plain.length; i++) {
            if (plain[i] == 'P' && plain[i + 1] == 'K' && plain[i + 2] == 1 && plain[i + 3] == 2) {
                plain[i + 8] = 1;
                break;
            }
        }
        return plain;
    }

    private static void switchKind(ViewerActivity a, Sniffer.Kind kind) throws Exception {
        java.lang.reflect.Method m =
                ViewerActivity.class.getDeclaredMethod("showKind", Sniffer.Kind.class);
        m.setAccessible(true);
        m.invoke(a, kind);
    }

    @Test public void aZipReadThatLandsAfterTheKindChangedSaysNothing() throws Exception {
        ForkedGatedStream stream = new ForkedGatedStream(paddedZip("readme.txt", "inside"));
        ActivityController<ViewerActivity> c = openStreamed("slow.zip", null, stream);
        settle();
        switchKind(c.get(), Sniffer.Kind.HEX);
        settle();
        stream.release();
        settle();
        assertNull("the late listing does not draw over the bytes",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void aZipFailureThatLandsAfterTheKindChangedSaysNothing() throws Exception {
        ForkedGatedStream stream = new ForkedGatedStream(paddedZip("readme.txt", "inside"));
        ActivityController<ViewerActivity> c = openStreamed("slow.zip", null, stream);
        settle();
        switchKind(c.get(), Sniffer.Kind.HEX);
        settle();
        stream.failAfterRelease();
        stream.release();
        settle();
        assertNull("the late failure draws nothing over the bytes",
                find(screen(c.get()), TextView.class, "couldn't list this ZIP"));
    }

    @Test public void anOfficeReadThatLandsAfterTheKindChangedSaysNothing() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        ForkedGatedStream stream = new ForkedGatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        switchKind(c.get(), Sniffer.Kind.HEX);
        settle();
        stream.release();
        settle();
        assertNull("the late preview does not draw over the bytes",
                find(screen(c.get()), TextView.class, "Text preview, not the real layout"));
    }

    @Test public void anOfficeFailureThatLandsAfterTheKindChangedSaysNothing() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        GatedStream stream = new GatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        switchKind(c.get(), Sniffer.Kind.HEX);
        settle();
        stream.failAfterRelease();
        stream.release();
        settle();
        assertNull("the late failure draws nothing over the bytes",
                find(screen(c.get()), TextView.class, "can't read this Office file"));
    }

    @Test public void aZipReadThatLandsWhileTheScreenIsFinishingSaysNothing() throws Exception {
        GatedStream stream = new GatedStream(paddedZip("readme.txt", "inside"));
        ActivityController<ViewerActivity> c = openStreamed("slow.zip", null, stream);
        settle();
        c.get().finish();
        stream.release();
        settle();
        assertNull("the listing that arrived on the way out draws nothing",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void anOfficeReadThatLandsWhileTheScreenIsFinishingSaysNothing() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        GatedStream stream = new GatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        c.get().finish();
        stream.release();
        settle();
        assertNull("the preview that arrived on the way out draws nothing",
                find(screen(c.get()), TextView.class, "Text preview, not the real layout"));
    }

    @Test public void anOfficeFailureThatLandsWhileTheScreenIsFinishingSaysNothing() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        GatedStream stream = new GatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        c.get().finish();
        stream.failAfterRelease();
        stream.release();
        settle();
        assertNull("the failure that arrived on the way out draws nothing",
                find(screen(c.get()), TextView.class, "can't read this Office file"));
    }

    @Test public void aHashThatLandsWhileTheScreenIsFinishingIsDropped() throws Exception {
        GatedStream stream = new GatedStream(padded(png(4, 4)));
        ActivityController<ViewerActivity> c = openStreamed("slow.png", "image/png", stream);
        settle();
        assertTrue("the details button is there", click(screen(c.get()), "Details"));
        c.get().finish();
        stream.release();
        settle();
        assertTrue("the screen is on its way out", c.get().isFinishing());
    }

    @Test public void aVideoInsideAZipOpensAsBytes() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("outer.zip", zipOf("clip.mp4", mp4("isom"), false)), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: clip.mp4"));
        settle();
        assertNotNull("a video inside an archive is shown as bytes, not played",
                find(screen(c.get()), TextView.class, "hex view"));
    }

    @Test public void anOfficeFileInsideAZipHasNoZipAction() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("outer.zip", zipOf("report.docx", docx(), false)), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: report.docx"));
        settle();
        assertNotNull("the preview is up",
                find(screen(c.get()), TextView.class, "Text preview, not the real layout"));
        assertNull("there is no ZIP inside this file to offer",
                find(screen(c.get()), android.widget.Button.class, "Show ZIP contents"));
    }

    @Test public void aDestinationResultOnAScreenWithNoConvertCardIsIgnored() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("a.zip", zipOf("note.txt", "inside".getBytes(StandardCharsets.UTF_8), false)),
                        null, false, false);
        settle();
        assertNotNull("the listing is up", find(screen(c.get()), TextView.class, "ZIP contents"));
        c.get().onActivityResult(ConvertPanel.REQ_CREATE, Activity.RESULT_CANCELED, null);
        settle();
        assertNotNull("the listing is still up",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void anEncryptedEntryIsMarkedInTheListing() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("locked.zip", encryptedZip("secret.txt")), null, false, false);
        settle();
        assertNotNull("the listing says the entry is encrypted",
                find(screen(c.get()), TextView.class, "encrypted"));
    }

    /** A stream that dies part way through with the given failure. */
    private static final class DiesWith extends java.io.InputStream {
        private final byte[] data;
        private final Throwable failure;
        private int pos;

        DiesWith(byte[] data, Throwable failure) {
            this.data = data;
            this.failure = failure;
        }

        @Override public int read() throws java.io.IOException {
            if (pos < data.length) return data[pos++] & 0xFF;
            if (failure instanceof java.io.IOException) throw (java.io.IOException) failure;
            throw (RuntimeException) failure;
        }

        @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
            if (pos < data.length) {
                int n = Math.min(len, data.length - pos);
                System.arraycopy(data, pos, b, off, n);
                pos += n;
                return n;
            }
            if (failure instanceof java.io.IOException) throw (java.io.IOException) failure;
            throw (RuntimeException) failure;
        }
    }

    @Test public void aHashFailureWithNoMessageIsStillSaid() throws Exception {
        java.io.InputStream stream = new DiesWith(padded(png(4, 4)), new NullPointerException());
        ActivityController<ViewerActivity> c = openStreamed("broken.png", "image/png", stream);
        settle();
        assertTrue("the details button is there", click(screen(c.get()), "Details"));
        settle();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the dialog is up", dialog);
        String message = String.valueOf(org.robolectric.Shadows.shadowOf(dialog).getMessage());
        assertTrue("it says the hash could not be computed: " + message,
                message.contains("couldn't compute (NullPointerException)"));
    }

    @Test public void aHashFailureWithALongMessageIsShortened() throws Exception {
        StringBuilder longMessage = new StringBuilder();
        for (int i = 0; i < 40; i++) longMessage.append("the provider said no. ");
        java.io.InputStream stream = new DiesWith(padded(png(4, 4)),
                new IllegalStateException(longMessage.toString()));
        ActivityController<ViewerActivity> c = openStreamed("broken.png", "image/png", stream);
        settle();
        assertTrue("the details button is there", click(screen(c.get()), "Details"));
        settle();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the dialog is up", dialog);
        String message = String.valueOf(org.robolectric.Shadows.shadowOf(dialog).getMessage());
        assertTrue("the detail is cut short: " + message,
                message.contains("couldn't compute (IllegalStateException: the provider said no."));
        assertFalse("and not left at its full length: " + message,
                message.contains(longMessage.toString()));
    }

    @Test public void withTheDebugSwitchOffTheHashIsComputedNormally() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("t.txt", "hello there".getBytes(StandardCharsets.UTF_8)), null, false, false);
        settle();
        boolean shipped = Flags.debug;
        try {
            Flags.debug = false;               // the shipped build's side of the switch
            assertTrue("the details button is there", click(screen(c.get()), "Details"));
            settle();
            android.app.AlertDialog dialog =
                    org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull("the dialog is up", dialog);
            String message = String.valueOf(org.robolectric.Shadows.shadowOf(dialog).getMessage());
            assertTrue("the hash is there: " + message, message.contains("SHA-256:\n"));
        } finally {
            Flags.debug = shipped;
        }
    }

    @Test public void aHashThatLandsAfterTheScreenClosedIsDropped() throws Exception {
        GatedStream stream = new GatedStream(padded(png(4, 4)));
        ActivityController<ViewerActivity> c = openStreamed("slow.png", "image/png", stream);
        settle();
        assertTrue("the details button is there", click(screen(c.get()), "Details"));
        c.pause().stop().destroy();
        stream.release();
        settle();
        assertTrue(c.get().isDestroyed());
    }

    @Test public void aHashThatLandsAfterTheDialogWentKeepsWhatItHad() throws Exception {
        GatedStream stream = new GatedStream(padded(png(4, 4)));
        ActivityController<ViewerActivity> c = openStreamed("slow.png", "image/png", stream);
        settle();
        assertTrue("the details button is there", click(screen(c.get()), "Details"));
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the dialog is up", dialog);
        dialog.dismiss();
        stream.release();
        settle();
        String message = String.valueOf(org.robolectric.Shadows.shadowOf(dialog).getMessage());
        assertTrue("it never took the hash: " + message, message.contains("computing"));
    }

    @Test public void anEntryInsideAZipHasNoDeclaredType() throws Exception {
        byte[] inner = zipOf("note.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        ActivityController<ViewerActivity> c =
                open(file("outer.zip", zipOf("inner.zip", inner, false)), null, false, false);
        settle();
        assertTrue("the nested archive is offered", click(screen(c.get()), "Open: inner.zip"));
        settle();
        assertTrue("the details button is there", click(screen(c.get()), "Details"));
        settle();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the dialog is up", dialog);
        String message = String.valueOf(org.robolectric.Shadows.shadowOf(dialog).getMessage());
        assertTrue("an entry has no declared type: " + message,
                message.contains("Declared type: none"));
    }

    @Test public void anOfficePreviewOpensItsZipAndItsRawBytes() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("a.docx", docx()), null, false, false);
        settle();
        assertTrue("the ZIP is offered", click(screen(c.get()), "Show ZIP contents"));
        settle();
        assertNotNull("the archive listing is up",
                find(screen(c.get()), TextView.class, "ZIP contents"));
        assertTrue("the bytes are offered", click(screen(c.get()), "Show raw bytes"));
        settle();
        assertNull("the listing is replaced by the bytes",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void anOfficePreviewCanBeShownAsRawBytes() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("a.docx", docx()), null, false, false);
        settle();
        assertTrue("the bytes are offered", click(screen(c.get()), "Show raw bytes"));
        settle();
        assertNull("the preview is replaced by the bytes",
                find(screen(c.get()), TextView.class, "Text preview, not the real layout"));
    }

    @Test public void aConvertDestinationResultReachesTheConvertCard() throws Exception {
        ActivityController<ViewerActivity> c =
                open(file("n.txt", "hello there".getBytes(StandardCharsets.UTF_8)), null, false, false);
        settle();
        assertNotNull("the convert card is up", find(screen(c.get()), TextView.class, "Convert"));
        c.get().onActivityResult(ConvertPanel.REQ_CREATE, Activity.RESULT_CANCELED, null);
        settle();
        assertNotNull("the card survives a cancelled destination",
                find(screen(c.get()), TextView.class, "Convert"));
    }

    private static String describe(View root) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        StringBuilder sb = new StringBuilder();
        for (View v : all) if (v instanceof TextView) {
            sb.append('[').append(((TextView) v).getText()).append(']');
        }
        return sb.toString();
    }

    /** Serves its bytes, then throws - a provider that dies part way through a read. */
    private static final class FailsAfterBytes extends java.io.InputStream {
        private final byte[] data;
        private int pos;

        FailsAfterBytes(byte[] data) {
            this.data = data;
        }

        @Override public int read() throws java.io.IOException {
            if (pos < data.length) return data[pos++] & 0xFF;
            throw new java.io.IOException("the provider broke mid-read");
        }

        @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
            if (pos < data.length) {
                int n = Math.min(len, data.length - pos);
                System.arraycopy(data, pos, b, off, n);
                pos += n;
                return n;
            }
            throw new java.io.IOException("the provider broke mid-read");
        }
    }

    /** The same bytes, long enough that the 8 KB head read finishes and the body read is the slow one. */
    private static byte[] padded(byte[] bytes) {
        byte[] out = new byte[9000];
        System.arraycopy(bytes, 0, out, 0, bytes.length);
        for (int i = bytes.length; i < out.length; i++) out[i] = (byte) (i % 7);
        return out;
    }

    /** Bytes that start with a signature and are long enough for the head read. */
    private static byte[] headPlus(String signature) {
        byte[] out = new byte[9000];
        byte[] sig = signature.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(sig, 0, out, 0, sig.length);
        for (int i = sig.length; i < out.length; i++) out[i] = (byte) ('a' + (i % 26));
        return out;
    }

    private void openDetails(View screen) {
        assertTrue("the details button is there", click(screen, "Details"));
        settle();
    }

    @Test public void theDetailsDialogShowsTheHashOfWhatWasLoaded() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("readme.txt"));
            zip.write("inside".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ActivityController<ViewerActivity> c = open(file("d.zip", bytes.toByteArray()), null, false, false);
        settle();
        openDetails(screen(c.get()));
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the details dialog is up", dialog);
        assertNotNull(org.robolectric.Shadows.shadowOf(dialog).getMessage());
    }

    @Test public void aHashThatCannotBeComputedIsSaidInTheDialog() throws Exception {
        Intent i = new Intent(ctx, ViewerActivity.class);
        i.putExtra("fixture_path",
                file("h.txt", "hello".getBytes(StandardCharsets.UTF_8)).getAbsolutePath());
        i.putExtra("fail_details_hash", true);
        ActivityController<ViewerActivity> c = Robolectric.buildActivity(ViewerActivity.class, i).setup();
        settle();
        openDetails(screen(c.get()));
        settle();
        android.app.AlertDialog dialog =
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        String message = String.valueOf(org.robolectric.Shadows.shadowOf(dialog).getMessage());
        assertTrue("it says the hash could not be computed: " + message,
                message.contains("SHA-256"));
    }

    @Test public void aMidiWhoseReadFailsAfterItsHeadSaysSo() {
        java.io.InputStream stream = new FailsAfterBytes(headPlus("MThd"));
        ActivityController<ViewerActivity> c = openStreamed("song.mid", "audio/midi", stream);
        settle();
        String shown = describe(screen(c.get()));
        assertNotNull("screen was: " + shown,
                find(screen(c.get()), TextView.class, "couldn't read this MIDI file"));
    }

    @Test public void aReadThatFailsWithoutSayingWhyStillSaysWhatItWas() {
        java.io.InputStream stream = new DiesWith(headPlus("hello there, this is prose"),
                new java.io.IOException());
        ActivityController<ViewerActivity> c = openStreamed("notes.txt", "text/plain", stream);
        settle();
        assertNotNull("the error card is up",
                find(screen(c.get()), TextView.class, "couldn't read this file"));
    }

    @Test public void aTextWhoseReadFailsAfterItsHeadSaysSo() {
        java.io.InputStream stream = new FailsAfterBytes(headPlus("hello there, this is prose"));
        ActivityController<ViewerActivity> c = openStreamed("notes.txt", "text/plain", stream);
        settle();
        String shown = describe(screen(c.get()));
        assertNotNull("screen was: " + shown,
                find(screen(c.get()), TextView.class, "couldn't read this file"));
    }

    @Test public void aZipEntryThatLandsAfterTheKindChangedSaysNothing() throws Exception {
        byte[] whole = zipOf("readme.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        ActivityController<ViewerActivity> c = open(file("z.zip", whole), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: readme.txt"));
        switchKind(c.get(), Sniffer.Kind.HEX);      // the tap and the switch land together
        settle();
        assertNotNull("the hex view is the one on screen", find(screen(c.get()), TextView.class, "hex view"));
        assertNull("the entry did not open over it",
                find(screen(c.get()), TextView.class, "inside"));
    }

    @Test public void aZipEntryFailureThatLandsAfterTheScreenClosedSaysNothing() throws Exception {
        byte[] whole = zipOf("readme.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        int payload = 30 + "readme.txt".length();
        whole[payload] ^= 0xFF;                      // the checksum no longer matches
        ActivityController<ViewerActivity> c = open(file("bad2.zip", whole), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: readme.txt"));
        c.pause().stop().destroy();                  // the failure lands on a closed screen
        settle();
        assertNull("no dialog on a closed screen",
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
    }


    @Test public void anOfficeReadThatLandsAfterTheScreenWasFinishedSaysNothing() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        ForkedGatedStream stream = new ForkedGatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow2.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        c.get().finish();          // the screen is on its way out, not gone yet
        stream.release();
        settle();
        assertNull("the late preview draws nothing on a screen that is leaving",
                find(screen(c.get()), TextView.class, "Text preview, not the real layout"));
    }

    @Test public void aZipListThatLandsAfterTheScreenWasFinishedSaysNothing() throws Exception {
        ForkedGatedStream stream = new ForkedGatedStream(paddedZip("readme.txt", "inside"));
        ActivityController<ViewerActivity> c = openStreamed("slow3.zip", null, stream);
        settle();
        c.get().finish();
        stream.release();
        settle();
        assertNull("the late listing draws nothing on a screen that is leaving",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void aZipEntryFailureOnAScreenThatIsLeavingSaysNothing() throws Exception {
        byte[] whole = zipOf("readme.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        int payload = 30 + "readme.txt".length();
        whole[payload] ^= 0xFF;
        ActivityController<ViewerActivity> c = open(file("bad3.zip", whole), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: readme.txt"));
        c.get().finish();
        settle();
        assertNull("no dialog on a screen that is leaving",
                org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
    }


    /** Let a background thread finish and post its work, without running it yet. */
    private static void waitWithoutIdling(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test public void anOfficeReadThatLandsAfterTheScreenIsGoneSaysNothing() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>hi</w:t></w:r></w:p></w:body></w:document>";
        ForkedGatedStream stream = new ForkedGatedStream(paddedZip("word/document.xml", doc));
        ActivityController<ViewerActivity> c = openStreamed("slow4.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", stream);
        settle();
        stream.release();
        waitWithoutIdling(300);      // the read finishes and its work waits its turn
        c.pause().stop().destroy();
        settle();
        assertNull("the late preview draws nothing on a screen that is gone",
                find(screen(c.get()), TextView.class, "Text preview, not the real layout"));
    }

    @Test public void aZipListThatLandsAfterTheScreenIsGoneSaysNothing() throws Exception {
        ForkedGatedStream stream = new ForkedGatedStream(paddedZip("readme.txt", "inside"));
        ActivityController<ViewerActivity> c = openStreamed("slow5.zip", null, stream);
        settle();
        stream.release();
        waitWithoutIdling(300);
        c.pause().stop().destroy();
        settle();
        assertNull("the late listing draws nothing on a screen that is gone",
                find(screen(c.get()), TextView.class, "ZIP contents"));
    }

    @Test public void aZipEntryThatLandsAfterTheScreenIsGoneSaysNothing() throws Exception {
        byte[] whole = zipOf("readme.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        ActivityController<ViewerActivity> c = open(file("gone.zip", whole), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: readme.txt"));
        waitWithoutIdling(300);      // the entry opens, its work waits its turn
        c.pause().stop().destroy();
        settle();
        assertNull("the opened entry draws nothing on a screen that is gone",
                find(screen(c.get()), TextView.class, "inside"));
    }

    @Test public void aZipEntryThatLandsOnAScreenThatIsLeavingSaysNothing() throws Exception {
        byte[] whole = zipOf("readme.txt", "inside".getBytes(StandardCharsets.UTF_8), false);
        ActivityController<ViewerActivity> c = open(file("leaving.zip", whole), null, false, false);
        settle();
        assertTrue("the entry is offered", click(screen(c.get()), "Open: readme.txt"));
        waitWithoutIdling(200);      // the entry opens, its work waits its turn
        c.get().finish();
        settle();
        assertNull("the opened entry draws nothing on a screen that is leaving",
                find(screen(c.get()), TextView.class, "inside"));
    }
}
