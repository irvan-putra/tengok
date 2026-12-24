package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;

/** The debug-only provider that hands the smoke test real content:// files. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FixtureProviderTest {

    private final Context ctx = RuntimeEnvironment.getApplication();
    private FixtureProvider provider;

    @Before public void setUp() {
        provider = new FixtureProvider();
        provider.attachInfo(ctx, null);
    }

    private void write(String name, byte[] data) throws Exception {
        try (FileOutputStream out = new FileOutputStream(new File(ctx.getFilesDir(), name))) {
            out.write(data);
        }
    }

    @Test public void itSaysItIsAlive() {
        assertTrue(provider.onCreate());
    }

    @Test public void aRealFileIsHandedOverReadOnly() throws Exception {
        write("sample.txt", new byte[] {'h', 'i'});
        ParcelFileDescriptor fd = provider.openFile(
                Uri.parse("content://fixtures/sample.txt"), "r");
        assertNotNull(fd);
        assertTrue(fd.getStatSize() >= 0);
        fd.close();
    }

    @Test public void aNameThatTriesToClimbOutIsRefused() {
        for (String bad : new String[] {"..", "a%2F..%2Fb", "sub%2Fdir"}) {
            try {
                provider.openFile(Uri.parse("content://fixtures/" + bad), "r");
                fail(bad + " was accepted");
            } catch (FileNotFoundException e) {
                assertNotNull(e);
            }
        }
    }

    @Test public void aFileThatIsNotThereIsRefused() {
        try {
            provider.openFile(Uri.parse("content://fixtures/missing.bin"), "r");
            fail("a missing file was served");
        } catch (FileNotFoundException e) {
            assertEquals("missing.bin", e.getMessage());
        }
    }

    @Test public void aUriWithNoNameIsRefused() {
        try {
            provider.openFile(Uri.parse("content://fixtures"), "r");
            fail("a nameless uri was served");
        } catch (FileNotFoundException e) {
            assertEquals("bad name", e.getMessage());
        }
    }

    @Test public void theTypeComesFromTheExtension() {
        android.webkit.MimeTypeMap map = android.webkit.MimeTypeMap.getSingleton();
        org.robolectric.Shadows.shadowOf(map).addExtensionMimeTypeMapping("mp3", "audio/mpeg");
        org.robolectric.Shadows.shadowOf(map).addExtensionMimeTypeMapping("txt", "text/plain");
        assertEquals("audio/mpeg", provider.getType(Uri.parse("content://fixtures/a.mp3")));
        assertEquals("text/plain", provider.getType(Uri.parse("content://fixtures/a.TXT")));
        assertEquals("application/octet-stream",
                provider.getType(Uri.parse("content://fixtures/a.unknownthing")));
        assertEquals("application/octet-stream",
                provider.getType(Uri.parse("content://fixtures/noextension")));
        assertEquals("application/octet-stream", provider.getType(Uri.parse("content://fixtures")));
    }

    @Test public void itNeverWritesAnything() {
        assertNull(provider.query(Uri.parse("content://fixtures/x"), null, null, null, null));
        assertNull(provider.insert(Uri.parse("content://fixtures/x"), null));
        assertEquals(0, provider.delete(Uri.parse("content://fixtures/x"), null, null));
        assertEquals(0, provider.update(Uri.parse("content://fixtures/x"), null, null, null));
    }
}
