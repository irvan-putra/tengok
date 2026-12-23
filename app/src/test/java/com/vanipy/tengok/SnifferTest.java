package com.vanipy.tengok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SnifferTest {

    private static byte[] bytes(int... vals) {
        byte[] b = new byte[vals.length];
        for (int i = 0; i < vals.length; i++) b[i] = (byte) vals[i];
        return b;
    }

    @Test
    public void magicBytesWin() {
        assertEquals(Sniffer.Kind.MIDI, Sniffer.sniff("x.bin", null, new byte[]{'M', 'T', 'h', 'd', 0, 0, 0, 6}));
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("x.bin", null, bytes(0x89, 'P', 'N', 'G', 13, 10, 26, 10)));
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("x.bin", null, bytes(0xFF, 0xD8, 0xFF, 0xE0)));
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("x.bin", null, new byte[]{'G', 'I', 'F', '8', '9', 'a'}));
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("x.bin", null, new byte[]{'O', 'g', 'g', 'S', 0, 2}));
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("x.bin", null, new byte[]{'f', 'L', 'a', 'C', 0, 0}));
    }

    @Test
    public void magicBeatsWrongExtension() {
        // a .txt file that is really MIDI must open as MIDI
        assertEquals(Sniffer.Kind.MIDI, Sniffer.sniff("song.txt", null, new byte[]{'M', 'T', 'h', 'd', 0, 0, 0, 6}));
    }

    @Test
    public void extensionsWorkWithoutMagic() {
        assertEquals(Sniffer.Kind.MIDI, Sniffer.sniff("tune.mid", null, new byte[0]));
        assertEquals(Sniffer.Kind.MIDI, Sniffer.sniff("tune.MIDI", null, new byte[0]));
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("photo.webp", null, new byte[0]));
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("voice.m4a", null, new byte[0]));
        assertEquals(Sniffer.Kind.TEXT, Sniffer.sniff("notes.md", null, new byte[0]));
    }

    @Test
    public void declaredMimeIsUsed() {
        assertEquals(Sniffer.Kind.MIDI, Sniffer.sniff("download", "audio/midi", new byte[0]));
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("download", "image/png", new byte[0]));
        assertEquals(Sniffer.Kind.TEXT, Sniffer.sniff("download", "application/json", new byte[0]));
    }

    @Test
    public void textHeuristicAndFallback() {
        assertEquals(Sniffer.Kind.TEXT, Sniffer.sniff("noext", null, "hello world\nthis is text\n".getBytes()));
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff("noext", null, bytes(0, 1, 2, 3, 4, 5)));
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff("noext", null, new byte[0]));
        // mostly text with a couple of odd bytes still reads as text
        assertEquals(Sniffer.Kind.TEXT, Sniffer.sniff("noext", null, "nearly all of this is plain english prose with one \u0007 bell".getBytes()));
    }

    @Test
    public void heicFamilyIsImageButMp4IsNot() {
        byte[] heic = new byte[16];
        System.arraycopy(new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'h', 'e', 'i', 'c'}, 0, heic, 0, 12);
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("a.bin", null, heic));
        byte[] mp4 = new byte[16];
        System.arraycopy(new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'}, 0, mp4, 0, 12);
        // not an image; video is its own kind now (hex view + conversion)
        assertEquals(Sniffer.Kind.VIDEO, Sniffer.sniff("a.bin", null, mp4));
    }

    @Test
    public void videoMagicAndM4aStaysAudio() {
        byte[] ebml = new byte[] {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0};
        assertEquals(Sniffer.Kind.VIDEO, Sniffer.sniff("a.bin", null, ebml));
        byte[] m4a = new byte[16];
        System.arraycopy(new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'M', '4', 'A', ' '}, 0, m4a, 0, 12);
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("a.bin", null, m4a));
        assertEquals(Sniffer.Kind.VIDEO, Sniffer.sniff("clip.mkv", null, new byte[4]));
        assertEquals(Sniffer.Kind.VIDEO, Sniffer.sniff("x", "video/mp4", new byte[4]));
    }

    @Test
    public void pdfSvgAndOffice() {
        assertEquals(Sniffer.Kind.PDF, Sniffer.sniff("x.bin", null, "%PDF-1.4\n".getBytes()));
        assertEquals(Sniffer.Kind.PDF, Sniffer.sniff("doc", "application/pdf", new byte[0]));
        assertEquals(Sniffer.Kind.PDF, Sniffer.sniff("a.pdf", null, new byte[0]));
        assertEquals(Sniffer.Kind.SVG, Sniffer.sniff("a.svg", "image/svg+xml", new byte[0]));
        assertEquals(Sniffer.Kind.SVG, Sniffer.sniff("noext", null, "<?xml version=\"1.0\"?>\n<svg xmlns=\"x\"></svg>".getBytes()));
        assertEquals(Sniffer.Kind.TEXT, Sniffer.sniff("page.html", null, "<html><body><svg></svg></body></html>".getBytes()));
        byte[] pk = {'P', 'K', 3, 4, 0, 0};
        assertEquals(Sniffer.Kind.OFFICE, Sniffer.sniff("a.docx", null, pk));
        assertEquals(Sniffer.Kind.OFFICE, Sniffer.sniff("A.XLSX", null, pk));
        assertEquals(Sniffer.Kind.OFFICE, Sniffer.sniff("a.pptx", null, pk));
        assertEquals(Sniffer.Kind.OFFICE, Sniffer.sniff("blob", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", pk));
        assertEquals(Sniffer.Kind.ZIP, Sniffer.sniff("a.zip", null, pk));
        // an old .doc (not a ZIP) stays honest: bytes
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff("old.doc", null, new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, 0, 0, 0, 0}));
    }

    @Test public void anEmptyArchiveIsStillAZip() {
        assertEquals(Sniffer.Kind.ZIP, Sniffer.sniff("x.bin", null, bytes('P', 'K', 5, 6)));
        assertEquals(Sniffer.Kind.ZIP, Sniffer.sniff("x.bin", null, bytes('P', 'K', 7, 8)));
    }

    @Test public void imagesAreRecognisedByTheirOwnHeaders() {
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("x.bin", null, bytes('B', 'M', 0, 0)));
        assertEquals(Sniffer.Kind.IMAGE, Sniffer.sniff("x.bin", null,
                bytes('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P')));
        for (String brand : new String[]{"heic", "heix", "hevc", "mif1", "msf1", "avif", "avis"}) {
            byte[] h = new byte[12];
            h[4] = 'f'; h[5] = 't'; h[6] = 'y'; h[7] = 'p';
            System.arraycopy(brand.getBytes(), 0, h, 8, 4);
            assertEquals(brand, Sniffer.Kind.IMAGE, Sniffer.sniff("x.bin", null, h));
        }
    }

    @Test public void aWaveFileIsAudio() {
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("x.bin", null,
                bytes('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E')));
    }

    @Test public void m4aAndM4bStayAudio() {
        for (String brand : new String[]{"M4A ", "M4B "}) {
            byte[] h = new byte[12];
            h[4] = 'f'; h[5] = 't'; h[6] = 'y'; h[7] = 'p';
            System.arraycopy(brand.getBytes(), 0, h, 8, 4);
            assertEquals(brand, Sniffer.Kind.AUDIO, Sniffer.sniff("x.bin", null, h));
        }
    }

    @Test public void anMp3FrameSyncIsAudio() {
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("x.bin", null, bytes(0xFF, 0xFB, 0x90, 0x00)));
    }

    @Test public void theRestOfTheAudioMimeFamilyIsAudio() {
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("x", "audio/aac", new byte[0]));
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("x", "audio/opus", new byte[0]));
        assertEquals(Sniffer.Kind.AUDIO, Sniffer.sniff("x", "audio/3gpp", new byte[0]));
        assertEquals(Sniffer.Kind.VIDEO, Sniffer.sniff("x", "video/webm", new byte[0]));
        assertEquals(Sniffer.Kind.TEXT, Sniffer.sniff("x", "application/xml", new byte[0]));
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff("x", "application/octet-stream", new byte[0]));
    }

    @Test public void noNameNoHeadAndNoMimeIsHex() {
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff(null, null, null));
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff(null, null, new byte[0]));
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff("noext.", null, new byte[0]));
    }

    @Test public void svgBehindAByteOrderMarkIsStillSvg() {
        byte[] head = new byte[224];
        head[0] = (byte) 0xEF;
        head[1] = (byte) 0xBB;
        head[2] = (byte) 0xBF;
        byte[] rest = "<svg xmlns='x'></svg>".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(rest, 0, head, 3, rest.length);
        for (int i = 3 + rest.length; i < head.length; i++) head[i] = ' ';
        assertTrue("a byte-order mark does not hide the svg element",
                Sniffer.headLooksSvg(head));
    }

    @Test public void aMostlyBinaryHeadIsNotText() {
        byte[] head = new byte[100];
        for (int i = 0; i < 20; i++) head[i] = 1;
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff("noext", null, head));
    }

    @Test public void aFileThatOnlyStartsLikeOneIsNotOne() {
        // each signature and the byte positions the reader actually compares
        Object[][] cases = {
                {"%PDF".getBytes(), new int[]{0, 1, 2, 3}},
                {new byte[]{'P', 'K', 3, 4}, new int[]{0, 1, 2, 3}},
                {new byte[]{'P', 'K', 5, 6}, new int[]{0, 1, 2, 3}},
                {new byte[]{'P', 'K', 7, 8}, new int[]{0, 1, 2, 3}},
                {new byte[]{'M', 'T', 'h', 'd'}, new int[]{0, 1, 2, 3}},
                {new byte[]{(byte) 0x89, 'P', 'N', 'G'}, new int[]{0, 1, 2, 3}},
                {new byte[]{(byte) 0xFF, (byte) 0xD8}, new int[]{0, 1}},
                {new byte[]{'G', 'I', 'F', '8'}, new int[]{0, 1, 2, 3}},
                {new byte[]{'B', 'M'}, new int[]{0, 1}},
                {new byte[]{'O', 'g', 'g', 'S'}, new int[]{0, 1, 2, 3}},
                {new byte[]{'f', 'L', 'a', 'C'}, new int[]{0, 1, 2, 3}},
                {new byte[]{'I', 'D', '3'}, new int[]{0, 1, 2}},
                {new byte[]{(byte) 0x1A, 0x45, (byte) 0xDF, (byte) 0xA3}, new int[]{0, 1, 2, 3}},
                {bytes('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'),
                        new int[]{0, 1, 2, 3, 8, 9, 10, 11}},
                {bytes('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'),
                        new int[]{0, 1, 2, 3, 8, 9, 10, 11}},
                {bytes(0, 0, 0, 0, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'),
                        new int[]{4, 5, 6, 7}}};
        for (Object[] c : cases) {
            byte[] sig = (byte[]) c[0];
            for (int cut : (int[]) c[1]) {
                byte[] h = new byte[16];
                System.arraycopy(sig, 0, h, 0, sig.length);
                h[cut] ^= 0x01;
                assertNull(new String(sig) + " with byte " + cut + " off",
                        Sniffer.byMagic(h));
            }
        }
        assertEquals("an unknown ftyp brand is still the mp4 family",
                Sniffer.Kind.VIDEO, Sniffer.byMagic(
                        bytes(0, 0, 0, 0, 'f', 't', 'y', 'p', 'x', 'x', 'x', 'x')));
    }

    @Test public void shortAndUnknownContainersAreNotMagic() {
        assertNull(Sniffer.byMagic(new byte[]{'R', 'I', 'F', 'F'}));
        assertNull(Sniffer.byMagic(bytes('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'X')));
        assertNull(Sniffer.byMagic(bytes('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'X')));
        assertNull(Sniffer.byMagic(bytes('x', 'x', 'x', 'x', 'f', 't', 'y', 'x', 'm', 'p', '4', '2')));
        assertNull(Sniffer.byMagic(bytes(0xFF, 0x00, 0, 0)));
    }

    @Test public void everyAudioAndTextMimeSpellingIsUnderstood() {
        for (String m : new String[]{"audio/x-midi", "application/x-midi", "application/x-zip-compressed",
                "audio/mpeg", "audio/mp4", "audio/ogg", "audio/flac", "audio/x-wav", "audio/wav"}) {
            Sniffer.Kind k = Sniffer.sniff("x", m, new byte[0]);
            assertTrue(m + " -> " + k, k == Sniffer.Kind.AUDIO || k == Sniffer.Kind.MIDI
                    || k == Sniffer.Kind.ZIP);
        }
        assertEquals(Sniffer.Kind.TEXT, Sniffer.sniff("x", "text/csv", new byte[0]));
    }

    @Test public void everyAudioExtensionIsUnderstood() {
        for (String name : new String[]{"x.aac", "x.opus", "x.amr", "x.3ga"}) {
            assertEquals(name, Sniffer.Kind.AUDIO, Sniffer.sniff(name, null, new byte[0]));
        }
        assertEquals(Sniffer.Kind.HEX, Sniffer.sniff("x.zzz", null, new byte[0]));
    }

    @Test public void markupThatIsNotSvgIsNotSvg() {
        assertFalse(Sniffer.headLooksSvg("<div>plain markup</div>".getBytes()));
        assertFalse(Sniffer.headLooksSvg("<html><svg></svg></html>".getBytes()));
        assertTrue(Sniffer.headLooksSvg("<svg></svg>".getBytes()));
    }

    @Test public void whitespaceOfEveryKindCountsAsText() {
        assertTrue(Sniffer.looksLikeText("a\r\tb\fc".getBytes()));
        assertFalse(Sniffer.looksLikeText(new byte[0]));
        assertFalse(Sniffer.looksLikeText(bytes('a', 0, 'b')));
    }

    @Test public void everySpellingOfTheMidiMimeIsRecognised() {
        assertEquals(Sniffer.Kind.MIDI, Sniffer.byMime("audio/midi"));
        assertEquals(Sniffer.Kind.MIDI, Sniffer.byMime("audio/x-midi"));
        assertEquals(Sniffer.Kind.MIDI, Sniffer.byMime("audio/mid"));
        assertEquals(Sniffer.Kind.MIDI, Sniffer.byMime("application/x-midi"));
        assertNull(Sniffer.byMime(null));
        assertEquals(Sniffer.Kind.TEXT, Sniffer.byMime("text/plain"));
    }

    @Test public void anSvgBeforeAnHtmlTagIsStillAnSvg() {
        assertTrue(Sniffer.headLooksSvg("<svg></svg><html>".getBytes()));
    }

    @Test public void aHeaderOfOddBytesIsNotText() {
        assertFalse(Sniffer.looksLikeText(bytes(1, 2, 3, 4)));
    }
}
