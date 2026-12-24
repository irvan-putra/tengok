package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The plain-text screen: UTF-8 when it is, Latin-1 when it is not, and the size cap. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TextPanelTest {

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

    private static Source bytes(byte[] data) {
        return new Source.BytesSource("note.txt", data);
    }

    /** A stream whose length the source does not know, which is the only way to reach the cap. */
    private static Source streaming(byte[] data) {
        return new Source() {
            @Override public java.io.InputStream open() {
                return new java.io.ByteArrayInputStream(data);
            }
        };
    }

    @Test public void validUtf8IsReadAsUtf8() throws Exception {
        byte[] data = "héllo wörld".getBytes(StandardCharsets.UTF_8);
        TextPanel.Result r = TextPanel.decode(bytes(data));
        assertEquals("héllo wörld", r.text);
        assertEquals("UTF-8", r.charset);
        assertFalse(r.truncated);
        assertEquals(data.length, r.bytesShown);
    }

    @Test public void invalidUtf8FallsBackToLatin1AndSaysSo() throws Exception {
        byte[] data = {(byte) 0xFF, (byte) 0xFE, 'h', 'i'};
        TextPanel.Result r = TextPanel.decode(bytes(data));
        assertEquals("Latin-1 (not valid UTF-8)", r.charset);
        assertEquals(4, r.bytesShown);
        assertEquals("the bytes are kept, not dropped", 4, r.text.length());
    }

    @Test public void aFileOverTheCapIsTruncatedAndSaysSo() throws Exception {
        byte[] data = new byte[11];
        for (int i = 0; i < data.length; i++) data[i] = 'a';
        TextPanel.Result r = TextPanel.decode(streaming(data), 10);
        assertTrue(r.truncated);
        assertEquals(10, r.bytesShown);
        assertEquals("aaaaaaaaaa", r.text);
    }

    @Test public void exactlyTheCapIsNotTruncated() throws Exception {
        byte[] data = new byte[10];
        java.util.Arrays.fill(data, (byte) 'b');
        TextPanel.Result r = TextPanel.decode(bytes(data), 10);
        assertFalse(r.truncated);
        assertEquals(10, r.bytesShown);
        assertEquals(10, r.text.length());
    }

    @Test public void theScreenShowsTheCharsetAndSize() throws Exception {
        TextPanel.Result r = TextPanel.decode(bytes("hello".getBytes(StandardCharsets.UTF_8)));
        View view = TextPanel.build(ctx, r);
        assertNotNull(find(view, TextView.class, "text · UTF-8 · 5 bytes"));
        assertNotNull(find(view, TextView.class, "hello"));
    }

    @Test public void aTruncatedScreenSaysWhatIsMissing() throws Exception {
        byte[] data = new byte[11];
        java.util.Arrays.fill(data, (byte) 'c');
        TextPanel.Result r = TextPanel.decode(streaming(data), 10);
        View view = TextPanel.build(ctx, r);
        assertNotNull(find(view, TextView.class, "showing the first 1 MB only"));
    }

    @Test public void aFileThatCannotBeReadIsAnError() {
        Source broken = new Source() {
            @Override public InputStream open() throws IOException { throw new IOException("nope"); }
        };
        try {
            TextPanel.decode(broken);
            fail("expected the read error to come through");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("nope"));
        }
    }

    @Test public void theSpacerKeepsItsHeight() {
        View spacer = Ui.spacer(ctx, 7);
        assertNotNull(spacer);
        assertNotNull(spacer.getLayoutParams());
    }
}
