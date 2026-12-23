package com.vanipy.tengok;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;

public class ZipIndexTest {
    private byte[] zip(String... names) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (String name : names) {
                z.putNextEntry(new ZipEntry(name));
                if (!name.endsWith("/")) z.write("Synthetic content".getBytes("UTF-8"));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }
    @Test public void pathsSizesAndUnicode() throws Exception {
        List<ZipIndex.Entry> e = ZipIndex.parse(zip("folder/", "folder/你好.txt", "../outside.txt"));
        assertEquals(3, e.size()); assertTrue(e.get(0).directory);
        assertEquals("folder/你好.txt", e.get(1).name);
        assertEquals(17, e.get(1).size); assertFalse(e.get(1).encrypted);
        assertEquals("../outside.txt", e.get(2).name); // displayed, never extracted
    }
    @Test public void emptyZip() throws Exception { assertTrue(ZipIndex.parse(zip()).isEmpty()); }
    @Test public void sniffing() throws Exception {
        assertEquals(Sniffer.Kind.ZIP, Sniffer.sniff("x.txt", "text/plain", zip("a")));
        assertEquals(Sniffer.Kind.ZIP, Sniffer.sniff("X.ZIP", null, new byte[0]));
        assertEquals(Sniffer.Kind.ZIP, Sniffer.sniff("file", "application/zip", new byte[0]));
    }
    private void bad(byte[] b) throws Exception {
        try { ZipIndex.parse(b); fail("Expected readable parse error"); }
        catch (IOException expected) { assertNotNull(expected.getMessage()); }
    }
    @Test public void rejectsTruncatedCorruptAndOversized() throws Exception {
        byte[] b = zip("a");
        for (int n = 0; n < b.length; n++) bad(Arrays.copyOf(b, n));
        byte[] c = b.clone(); c[b.length - 6] = (byte) 255; bad(c);
        bad(new byte[32 * 1024 * 1024 + 1]);
    }
    @Test public void rejectsSplitZip64AndEntryFlood() throws Exception {
        byte[] b = zip(); b[b.length - 18] = 1; bad(b);
        b = zip(); b[b.length - 12] = -1; b[b.length - 11] = -1; bad(b);
        String[] names = new String[2001];
        for (int i = 0; i < names.length; i++) names[i] = "a" + i;
        bad(zip(names));
    }
    @Test public void randomBytesNeverThrowUnchecked() throws Exception {
        Random random = new Random(1);
        for (int n=0;n<300;n++) { byte[] b=new byte[n]; random.nextBytes(b); bad(b); }
    }

    @Test public void opensDeflateAndChecksCrc() throws Exception {
        byte[] b = zip("file.txt");
        assertEquals("Synthetic content", new String(ZipIndex.open(b, 0), "UTF-8"));
        for (int i=0; i<b.length-4; i++) if (b[i]==80 && b[i+1]==75 && b[i+2]==1 && b[i+3]==2) {
            b[i+16] ^= 1; break;
        }
        try { ZipIndex.open(b,0); fail("CRC should fail"); } catch(IOException expected) { }
    }
    @Test public void rejectsBombAndEncryption() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("bomb.txt"));z.write(new byte[1024*1024]);z.closeEntry();
        }
        try { ZipIndex.open(out.toByteArray(),0); fail("ratio should fail"); } catch(IOException expected) { }
        byte[] b=zip("a");
        for (int i=0; i<b.length-4; i++) if (b[i]==80 && b[i+1]==75 && b[i+2]==1 && b[i+3]==2) {b[i+8]|=1;break;}
        try { ZipIndex.open(b,0); fail("encryption should fail"); } catch(IOException expected) { }
    }

    private static void p16(byte[] b, int p, int v) {
        b[p] = (byte) (v & 255); b[p + 1] = (byte) ((v >> 8) & 255);
    }
    private static void p32(byte[] b, int p, long v) {
        b[p] = (byte) (v & 255); b[p + 1] = (byte) ((v >> 8) & 255);
        b[p + 2] = (byte) ((v >> 16) & 255); b[p + 3] = (byte) ((v >> 24) & 255);
    }
    private static int central(byte[] b) {
        int eocd = b.length - 22;
        return (int) ((b[eocd + 16] & 255L) | ((b[eocd + 17] & 255L) << 8)
                | ((b[eocd + 18] & 255L) << 16) | ((b[eocd + 19] & 255L) << 24));
    }
    private static int localOf(byte[] b, int c) {
        return (int) ((b[c + 42] & 255L) | ((b[c + 43] & 255L) << 8)
                | ((b[c + 44] & 255L) << 16) | ((b[c + 45] & 255L) << 24));
    }
    private byte[] stored(String name, String body) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            ZipEntry e = new ZipEntry(name);
            byte[] data = body.getBytes("UTF-8");
            e.setMethod(ZipEntry.STORED);
            e.setSize(data.length);
            e.setCompressedSize(data.length);
            CRC32 c = new CRC32();
            c.update(data);
            e.setCrc(c.getValue());
            z.putNextEntry(e);
            z.write(data);
            z.closeEntry();
        }
        return out.toByteArray();
    }

    @Test public void aStoredEntryOpensWithoutInflating() throws Exception {
        assertEquals("stored bytes", new String(ZipIndex.open(stored("plain.txt", "stored bytes"), 0), "UTF-8"));
    }

    @Test public void anIndexPastTheEndAndAFolderAreRefused() throws Exception {
        byte[] b = zip("folder/", "file.txt");
        try { ZipIndex.open(b, 9); fail("no such entry"); } catch (IOException expected) { }
        try { ZipIndex.open(b, -1); fail("no such entry"); } catch (IOException expected) { }
        try { ZipIndex.open(b, 0); fail("a folder has nothing to open"); } catch (IOException expected) { }
    }

    @Test public void anUnsupportedCompressionMethodIsRefused() throws Exception {
        byte[] b = zip("a.txt");
        int c = central(b), l = localOf(b, c);
        p16(b, c + 10, 12);
        p16(b, l + 8, 12);
        try { ZipIndex.open(b, 0); fail("bzip2 is not supported"); } catch (IOException expected) { }
    }

    @Test public void anEntryLargerThanTheOpenLimitIsRefused() throws Exception {
        byte[] b = zip("a.txt");
        int c = central(b);
        p32(b, c + 24, 17L * 1024 * 1024);
        try { ZipIndex.open(b, 0); fail("too big to open"); } catch (IOException expected) { }
    }

    @Test public void localAndCentralHeadersMustAgree() throws Exception {
        byte[] b = zip("a.txt");
        int c = central(b), l = localOf(b, c);
        p16(b, l + 8, 0);
        try { ZipIndex.open(b, 0); fail("the two headers disagree"); } catch (IOException expected) { }
    }

    @Test public void entryDataMustFitInsideTheDirectory() throws Exception {
        byte[] b = zip("a.txt");
        int c = central(b);
        p32(b, c + 20, 100);
        try { ZipIndex.open(b, 0); fail("the data runs past the directory"); } catch (IOException expected) { }
    }

    @Test public void anEntryThatExpandsBeyondItsDeclaredSizeIsRefused() throws Exception {
        byte[] b = zip("a.txt");
        int c = central(b);
        p32(b, c + 24, 3);
        try { ZipIndex.open(b, 0); fail("it claims three bytes and holds more"); } catch (IOException expected) { }
    }

    @Test public void corruptCompressedDataIsRefused() throws Exception {
        byte[] b = zip("a.txt");
        int c = central(b), l = localOf(b, c);
        int start = l + 30 + (b[l + 26] & 255) + (b[l + 27] & 255);
        b[start] = (byte) 0xFF;
        b[start + 1] = (byte) 0xFF;
        try { ZipIndex.open(b, 0); fail("the stream is not deflate"); } catch (IOException expected) { }
    }

    @Test public void aTruncatedCompressedStreamIsRefused() throws Exception {
        byte[] b = zip("a.txt");
        int c = central(b), l = localOf(b, c);
        int packed = (int) ((b[c + 20] & 255L) | ((b[c + 21] & 255L) << 8)
                | ((b[c + 22] & 255L) << 16) | ((b[c + 23] & 255L) << 24));
        p32(b, c + 20, packed - 2);
        try { ZipIndex.open(b, 0); fail("the stream stops early"); } catch (IOException expected) { }
    }
}
