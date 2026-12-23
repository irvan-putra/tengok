package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The Office preview: what it says above the text, and the two buttons it offers. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OfficePanelTest {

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

    private static OfficeText.Result word() {
        OfficeText.Result r = new OfficeText.Result();
        r.format = "Word document";
        r.notes.add("Text only; images are not shown.");
        r.sections.add(new OfficeText.Section("Body", "the quarterly numbers"));
        return r;
    }

    @Test public void aWordPreviewShowsItsFormatNotesAndText() {
        AtomicInteger hexClicks = new AtomicInteger();
        View view = OfficePanel.build(ctx, word(), null, hexClicks::incrementAndGet);
        assertNotNull(find(view, TextView.class, "Word document"));
        assertNotNull(find(view, TextView.class, "Text preview, not the real layout"));
        assertNotNull(find(view, TextView.class, "Text only; images are not shown."));
        assertNotNull(find(view, TextView.class, "Body"));
        assertNotNull(find(view, TextView.class, "the quarterly numbers"));
        assertNull("a Word file offers no ZIP view", find(view, Button.class, "Show ZIP contents"));
        Button hex = find(view, Button.class, "Show raw bytes");
        assertNotNull(hex);
        hex.performClick();
        assertEquals(1, hexClicks.get());
    }

    @Test public void anExcelPreviewUsesTheSheetTypefaceAndOffersZip() {
        OfficeText.Result r = new OfficeText.Result();
        r.format = "Excel workbook";
        r.sections.add(new OfficeText.Section("Sheet1", "a\tb\n1\t2"));
        AtomicInteger zipClicks = new AtomicInteger();
        AtomicInteger hexClicks = new AtomicInteger();
        View view = OfficePanel.build(ctx, r, zipClicks::incrementAndGet, hexClicks::incrementAndGet);
        Button zip = find(view, Button.class, "Show ZIP contents");
        assertNotNull("a workbook offers its ZIP contents", zip);
        zip.performClick();
        assertEquals(1, zipClicks.get());
        find(view, Button.class, "Show raw bytes").performClick();
        assertEquals(1, hexClicks.get());
        assertNotNull(find(view, TextView.class, "Sheet1"));
        TextView cells = find(view, TextView.class, "a\tb");
        assertNotNull(cells);
        assertEquals("sheet cells are monospaced", Typeface.MONOSPACE, cells.getTypeface());
        assertEquals(13f, cells.getTextSize(), 0.01f);
    }

    @Test public void aTruncatedPreviewSaysWhatIsMissing() {
        OfficeText.Result r = word();
        r.truncated = true;
        View view = OfficePanel.build(ctx, r, null, () -> { });
        assertNotNull(find(view, TextView.class, "Stopped at a safety limit"));
    }

    @Test public void proseIsShownAtReadingSize() {
        View view = OfficePanel.build(ctx, word(), null, () -> { });
        TextView body = find(view, TextView.class, "the quarterly numbers");
        assertNotNull(body);
        assertEquals(15f, body.getTextSize(), 0.01f);
        assertTrue("the text can be selected", body.isTextSelectable());
    }
}
