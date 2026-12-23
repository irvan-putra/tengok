package com.vanipy.tengok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The paged hex dump: formatting, paging, and what it says when it cannot read. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class HexPanelTest {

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

    @Test public void formatsOffsetsHexAndAscii() {
        byte[] data = "HELLO".getBytes();
        String out = HexPanel.formatPage(data, data.length, 0);
        assertTrue(out.startsWith("00000000"));
        assertTrue(out.contains("48 45 4c 4c 4f"));
        assertTrue(out.contains("HELLO"));
    }

    @Test public void emptyFileSaysSo() {
        assertTrue(HexPanel.formatPage(new byte[0], 0, 0).contains("empty"));
    }

    @Test public void pageBaseOffsets() {
        String out = HexPanel.formatPage(new byte[32], 32, 4096);
        assertTrue(out.startsWith("00001000"));
    }

    @Test public void aShortRowIsPaddedAndUnprintableBytesAreDots() {
        byte[] data = {0x00, 0x41, (byte) 0xFF};
        String out = HexPanel.formatPage(data, 3, 0);
        String row = out.split("\n")[0];
        assertTrue("the missing bytes are spaces", row.contains("      "));
        assertTrue("unprintable bytes read as dots", row.trim().endsWith(".A."));
        assertTrue("the byte column is split in half", row.contains("   "));
    }

    @Test public void aFullRowSplitsTheBytesInTheMiddle() {
        byte[] data = new byte[16];
        for (int i = 0; i < 16; i++) data[i] = (byte) ('a' + i);
        String row = HexPanel.formatPage(data, 16, 0).split("\n")[0];
        assertTrue(row.contains("61 62 63 64 65 66 67 68  69 6a"));
        assertTrue(row.endsWith("abcdefghijklmnop"));
    }

    @Test public void pagingWalksThroughTheFileAndStopsAtTheEnd() {
        byte[] data = new byte[5000];
        View view = HexPanel.build(ctx, new Source.BytesSource("big.bin", data));
        TextView where = find(view, TextView.class, "page 1");
        assertNotNull(where);
        assertTrue(where.getText().toString().contains("/ 2"));
        Button prev = find(view, Button.class, "Previous");
        Button next = find(view, Button.class, "Next");
        assertFalse("the first page cannot go back", prev.isEnabled());
        assertTrue("a full page can go forward", next.isEnabled());

        next.performClick();
        assertTrue(find(view, TextView.class, "page 2").getText().toString().contains("/ 2"));
        assertFalse("the short last page has no next", next.isEnabled());
        assertTrue(prev.isEnabled());

        prev.performClick();
        assertTrue(find(view, TextView.class, "page 1").getText().toString().contains("/ 2"));
    }

    @Test public void anUnknownSizeSaysSoAndShowsNoPageCount() {
        Source unknown = new Source() {
            @Override public InputStream open() { return new ByteArrayInputStream(new byte[10]); }
        };
        View view = HexPanel.build(ctx, unknown);
        assertNotNull(find(view, TextView.class, "unknown size"));
        String where = find(view, TextView.class, "page 1").getText().toString();
        assertEquals("page 1", where);
    }

    @Test public void aFileThatCannotBeReadSaysWhy() {
        Source broken = new Source() {
            @Override public InputStream open() throws IOException { throw new IOException("boom"); }
        };
        broken.size = 100;
        View view = HexPanel.build(ctx, broken);
        assertNotNull(find(view, TextView.class, "could not read: boom"));
    }

    @Test public void aRealFileIsReadThroughItsDescriptor() throws Exception {
        File f = File.createTempFile("tengok-hex", ".bin");
        Files.write(f.toPath(), new byte[5000]);
        View view = HexPanel.build(ctx, new Source.FileSource(f));
        Button next = find(view, Button.class, "Next");
        assertTrue("the descriptor path reports a full page", next.isEnabled());
        next.performClick();
        assertNotNull(find(view, TextView.class, "page 2"));
        f.delete();
    }

    @Test public void readingPastTheEndGivesNothing() {
        Source.BytesSource empty = new Source.BytesSource("empty", new byte[0]);
        assertNotNull(HexPanel.build(ctx, empty));
        Source.BytesSource onePage = new Source.BytesSource("one", new byte[4096]);
        View view = HexPanel.build(ctx, onePage);
        Button next = find(view, Button.class, "Next");
        assertTrue(next.isEnabled());
        next.performClick();
        assertNotNull("the page past the end is empty", find(view, TextView.class, "(empty file)"));
    }

    /** A stream that refuses to skip, so the page reader has to walk it a byte at a time. */
    private static InputStream stubborn(final byte[] data) {
        final java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(data);
        return new InputStream() {
            @Override public int read() {
                return in.read();
            }

            @Override public int read(byte[] b, int off, int len) {
                return in.read(b, off, len);
            }

            @Override public long skip(long n) {
                return 0;            // this provider will not seek
            }
        };
    }

    @Test public void aProviderThatWillNotSkipStillReachesTheRightPage() {
        byte[] data = new byte[5000];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i & 0xFF);
        Source noSkip = new Source() {
            @Override public InputStream open() { return stubborn(data); }
        };
        View view = HexPanel.build(ctx, noSkip);
        Button next = find(view, Button.class, "Next");
        assertNotNull(next);
        next.performClick();
        assertTrue("page two starts at 0x1000",
                find(view, TextView.class, "00001000").getText().toString().contains("00001000"));
    }

    @Test public void aProviderThatWillNotSkipAndHasNothingLeftShowsAnEmptyPage() {
        Source noSkip = new Source() {
            @Override public InputStream open() { return stubborn(new byte[0]); }
        };
        View view = HexPanel.build(ctx, noSkip);
        Button next = find(view, Button.class, "Next");
        assertNotNull("the panel is up", next);
        next.performClick();
        assertNotNull("and it still says which page it is on",
                find(view, TextView.class, "page"));
    }

    @Test public void aPreviousClickOnTheFirstPageStaysOnTheFirstPage() {
        byte[] data = new byte[5000];
        View view = HexPanel.build(ctx, new Source.BytesSource("big.bin", data));
        Button prev = find(view, Button.class, "Previous");
        assertFalse("the button is off on the first page", prev.isEnabled());
        // the guard behind it, reached the way a stray call would reach it
        org.robolectric.Shadows.shadowOf(prev).getOnClickListener().onClick(prev);
        assertTrue(find(view, TextView.class, "page 1").getText().toString().contains("page 1"));
    }

    @Test public void aStreamThatFailsOnCloseSaysTheReadCouldNotHappen() {
        Source closing = new Source() {
            @Override public InputStream open() {
                return new InputStream() {
                    private int at;

                    @Override public int read() {
                        return at++ < 4 ? 'a' : -1;
                    }

                    @Override public void close() throws IOException {
                        throw new IOException("the provider dropped the stream");
                    }
                };
            }
        };
        View view = HexPanel.build(ctx, closing);
        assertNotNull("the panel says the read did not finish",
                find(view, TextView.class, "could not read"));
    }

    @Test public void aStreamThatFailsToReadAndToCloseSaysTheReadCouldNotHappen() {
        Source both = new Source() {
            @Override public InputStream open() {
                return new InputStream() {
                    @Override public int read() throws IOException {
                        throw new IOException("the provider dropped the read");
                    }

                    @Override public void close() throws IOException {
                        throw new IOException("and the close");
                    }
                };
            }
        };
        View view = HexPanel.build(ctx, both);
        assertNotNull("the panel says the read did not finish",
                find(view, TextView.class, "could not read"));
    }
}
