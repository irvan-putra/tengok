package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboCursor;

/** Where the viewer's bytes come from: memory, a real file, and a content Uri. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SourceTest {

    private static final byte[] HELLO = "hello world".getBytes(StandardCharsets.UTF_8);

    private final Context ctx = RuntimeEnvironment.getApplication();

    private static String read(InputStream in) throws IOException {
        try (InputStream s = in) {
            return new String(s.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test public void theBaseSourceHasNoExtrasOfItsOwn() throws Exception {
        Source bare = new Source() {
            @Override public InputStream open() { return new ByteArrayInputStream(HELLO); }
        };
        assertEquals("file", bare.name);
        assertEquals(-1, bare.size);
        assertNull(bare.mediaDataSource());
        assertNull(bare.openFd());
        assertNull(bare.localFile());
        assertNull(bare.uri());
    }

    @Test public void bytesInMemoryCanBeReadAndSeeked() throws Exception {
        Source.BytesSource s = new Source.BytesSource("note.txt", HELLO);
        assertEquals("note.txt", s.name);
        assertEquals(HELLO.length, s.size);
        assertEquals("hello world", read(s.open()));
        android.media.MediaDataSource ds = s.mediaDataSource();
        assertEquals(HELLO.length, ds.getSize());
        byte[] buf = new byte[5];
        assertEquals(5, ds.readAt(0, buf, 0, 5));
        assertEquals("hello", new String(buf, StandardCharsets.UTF_8));
        byte[] tail = new byte[16];
        assertEquals(6, ds.readAt(5, tail, 0, 16));
        assertEquals(-1, ds.readAt(-1, tail, 0, 16));
        assertEquals(-1, ds.readAt(HELLO.length, tail, 0, 16));
        ds.close();
    }

    @Test public void aRealFileReadsAndGivesItsPath() throws Exception {
        File f = File.createTempFile("tengok-source", ".txt");
        Files.write(f.toPath(), HELLO);
        Source.FileSource s = new Source.FileSource(f);
        assertEquals(f.getName(), s.name);
        assertEquals(HELLO.length, s.size);
        assertEquals("hello world", read(s.open()));
        assertNotNull(s.openFd());
        assertEquals(f, s.localFile());
        f.delete();
    }

    @Test public void aFileUriTakesItsNameFromThePath() {
        Source s = Source.forUri(ctx, Uri.parse("file:///tmp/photos/holiday.jpg"));
        assertEquals("holiday.jpg", s.name);
        assertEquals(Uri.parse("file:///tmp/photos/holiday.jpg"), s.uri());
    }

    @Test public void aContentUriAsksTheProviderForNameAndSize() {
        Uri uri = Uri.parse("content://media/external/images/1");
        RoboCursor c = new RoboCursor();
        c.setColumnNames(java.util.Arrays.asList(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE));
        c.setResults(new Object[][]{{"photo.jpg", 1234L}});
        Shadows.shadowOf(ctx.getContentResolver()).setCursor(uri, c);
        Source s = Source.forUri(ctx, uri);
        assertEquals("photo.jpg", s.name);
        assertEquals(1234L, s.size);
    }

    @Test public void aProviderWithNoDisplayNameFallsBackToTheLastSegment() {
        Uri uri = Uri.parse("content://docs/tree/branch/document");
        RoboCursor c = new RoboCursor();
        c.setColumnNames(java.util.Arrays.asList(OpenableColumns.SIZE));
        c.setResults(new Object[][]{{7L}});
        Shadows.shadowOf(ctx.getContentResolver()).setCursor(uri, c);
        Source s = Source.forUri(ctx, uri);
        assertEquals("document", s.name);
        assertEquals(7L, s.size);
    }

    @Test public void anEmptyDisplayNameAndANullSizeFallBack() {
        Uri uri = Uri.parse("content://docs/empty");
        RoboCursor c = new RoboCursor();
        c.setColumnNames(java.util.Arrays.asList(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE));
        c.setResults(new Object[][]{{"", null}});
        Shadows.shadowOf(ctx.getContentResolver()).setCursor(uri, c);
        Source s = Source.forUri(ctx, uri);
        assertEquals("empty", s.name);
        assertEquals(-1, s.size);
    }

    @Test public void aUriWithNoPathAtAllIsJustAFile() {
        Source s = Source.forUri(ctx, Uri.parse("content://"));
        assertEquals("file", s.name);
        assertEquals(-1, s.size);
    }

    @Test public void headTakesOnlyWhatIsThere() throws Exception {
        Source.BytesSource shortFile = new Source.BytesSource("a", "abc".getBytes(StandardCharsets.UTF_8));
        assertEquals("abc", new String(shortFile.head(10), StandardCharsets.UTF_8));
        Source.BytesSource exact = new Source.BytesSource("b", HELLO);
        assertEquals(5, exact.head(5).length);
    }

    @Test public void readAllRefusesMoreThanTheCap() throws Exception {
        Source.BytesSource big = new Source.BytesSource("big", new byte[100]);
        try {
            big.readAll(50);
            fail("a file over the cap is refused before reading");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("over the 50 byte limit"));
        }
        Source unknownSize = new Source() {
            @Override public InputStream open() { return new ByteArrayInputStream(new byte[100]); }
        };
        try {
            unknownSize.readAll(50);
            fail("a stream over the cap is refused while reading");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("over the 50 byte limit"));
        }
        assertEquals(3, new Source.BytesSource("s", "abc".getBytes(StandardCharsets.UTF_8)).readAll(50).length);
    }

    @Test public void aContentUriAsksTheResolverForAFileDescriptor() throws Exception {
        android.net.Uri uri = android.net.Uri.parse("content://media/audio/2");
        Source s = Source.forUri(ctx, uri);
        try {
            assertNull("nothing is registered for this uri in a test", s.openFd());
        } catch (java.io.IOException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            assertNull(new Source.UriSource(ctx, uri).openFd());
        } catch (java.io.IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }
    @Test public void aContentUriThatWillNotOpenSaysTheAccessIsGone() {
        try {
            Source.openContent(Uri.parse("content://gone/thing"), u -> {
                throw new FileNotFoundException("the app that granted this is gone");
            });
            fail("an unopenable content uri must be typed, not thrown as a plain IO failure");
        } catch (Source.AccessLost expected) {
            assertNotNull(expected.getMessage());
        } catch (IOException other) {
            fail("expected AccessLost, got " + other);
        }
    }

    @Test public void aProviderThatHandsBackNoStreamIsAnIOException() {
        try {
            Source.openContent(Uri.parse("content://docs/nothing"), u -> null);
            fail("no stream is a failure, not an empty file");
        } catch (Source.AccessLost unexpected) {
            fail("a null stream is not lost access");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test public void aRegisteredProviderHandsBackAFileDescriptor() throws Exception {
        Uri uri = Uri.parse("content://media/audio/9");
        File f = File.createTempFile("audio", ".mp3");
        f.deleteOnExit();
        Files.write(f.toPath(), HELLO);
        android.content.ContentProvider provider = new android.content.ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public android.os.ParcelFileDescriptor openFile(Uri u, String mode)
                    throws FileNotFoundException {
                return android.os.ParcelFileDescriptor.open(
                        f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
            }
            @Override public android.database.Cursor query(Uri u, String[] projection, String selection,
                    String[] args, String sort) { return null; }
            @Override public String getType(Uri u) { return "audio/mpeg"; }
            @Override public Uri insert(Uri u, android.content.ContentValues values) { return null; }
            @Override public int delete(Uri u, String selection, String[] args) { return 0; }
            @Override public int update(Uri u, android.content.ContentValues values, String selection,
                    String[] args) { return 0; }
        };
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = "media";
        provider.attachInfo(ctx, info);
        Shadows.shadowOf(ctx.getContentResolver()).registerProviderInternal("media", provider);
        Source s = new Source.UriSource(ctx, uri);
        assertNotNull("a registered provider hands back a descriptor", s.openFd());
    }

    @Test public void aFileUriWithNoPathFallsBackToItsSegment() {
        Source s = Source.forUri(ctx, Uri.parse("file:"));
        assertNotNull(s.name);
    }

    @Test public void anEmptyCursorFallsBackToTheSegment() {
        Uri uri = Uri.parse("content://docs/empty/cursor");
        RoboCursor c = new RoboCursor();
        c.setColumnNames(java.util.Arrays.asList(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE));
        c.setResults(new Object[][]{});
        Shadows.shadowOf(ctx.getContentResolver()).setCursor(uri, c);
        Source s = Source.forUri(ctx, uri);
        assertEquals("cursor", s.name);
        assertEquals(-1, s.size);
    }

    @Test public void aNullDisplayNameAndNoSizeColumnFallBack() {
        Uri uri = Uri.parse("content://docs/null/name");
        RoboCursor c = new RoboCursor();
        c.setColumnNames(java.util.Arrays.asList(OpenableColumns.DISPLAY_NAME));
        c.setResults(new Object[][]{{null}});
        Shadows.shadowOf(ctx.getContentResolver()).setCursor(uri, c);
        Source s = Source.forUri(ctx, uri);
        assertEquals("name", s.name);
        assertEquals(-1, s.size);
    }

    @Test public void aProviderThatThrowsWhenAskedForNameAndSizeFallsBack() {
        Uri uri = Uri.parse("content://hostile/doc/1");
        android.content.ContentProvider provider = new android.content.ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public android.database.Cursor query(Uri u, String[] projection, String selection,
                    String[] args, String sort) {
                throw new SecurityException("this provider does not answer questions");
            }
            @Override public String getType(Uri u) { return "application/octet-stream"; }
            @Override public Uri insert(Uri u, android.content.ContentValues values) { return null; }
            @Override public int delete(Uri u, String selection, String[] args) { return 0; }
            @Override public int update(Uri u, android.content.ContentValues values, String selection,
                    String[] args) { return 0; }
        };
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = "hostile";
        provider.attachInfo(ctx, info);
        Shadows.shadowOf(ctx.getContentResolver()).registerProviderInternal("hostile", provider);
        Source s = new Source.UriSource(ctx, uri);
        assertEquals("1", s.name);
        assertEquals(-1, s.size);
    }

    @Test public void aProviderThatAnswersWithNoCursorFallsBack() {
        Uri uri = Uri.parse("content://silent/doc/2");
        android.content.ContentProvider provider = new android.content.ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public android.database.Cursor query(Uri u, String[] projection, String selection,
                    String[] args, String sort) { return null; }
            @Override public String getType(Uri u) { return "application/octet-stream"; }
            @Override public Uri insert(Uri u, android.content.ContentValues values) { return null; }
            @Override public int delete(Uri u, String selection, String[] args) { return 0; }
            @Override public int update(Uri u, android.content.ContentValues values, String selection,
                    String[] args) { return 0; }
        };
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = "silent";
        provider.attachInfo(ctx, info);
        Shadows.shadowOf(ctx.getContentResolver()).registerProviderInternal("silent", provider);
        Source s = new Source.UriSource(ctx, uri);
        assertEquals("2", s.name);
        assertEquals(-1, s.size);
    }

    @Test public void aQueryThatAnswersWithNoCursorFallsBack() {
        Uri uri = Uri.parse("content://nothing/at/all");
        assertNull("nothing is registered for this authority",
                ctx.getContentResolver().query(uri, null, null, null, null));
        Source s = Source.forUri(ctx, uri);
        assertEquals("all", s.name);
        assertEquals(-1, s.size);
    }

    @Test public void aCursorThatFailsAndWillNotCloseFallsBack() {
        Uri uri = Uri.parse("content://docs/broken/cursor");
        RoboCursor c = new RoboCursor() {
            @Override public String getString(int column) { throw new IllegalStateException("bad value"); }
            @Override public void close() { throw new IllegalStateException("bad close"); }
        };
        c.setColumnNames(java.util.Arrays.asList(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE));
        c.setResults(new Object[][]{{"broken", 12}});
        Shadows.shadowOf(ctx.getContentResolver()).setCursor(uri, c);
        Source s = Source.forUri(ctx, uri);
        assertEquals("the name falls back when the row cannot be read", "cursor", s.name);
        assertEquals("the size still reads: only the name column throws", 12, s.size);
    }
}
