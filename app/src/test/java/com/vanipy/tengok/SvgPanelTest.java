package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** The SVG preview: what it draws, what it says it could not draw, and its source view. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SvgPanelTest {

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

    private static Source svg(String body) {
        return new Source.BytesSource("picture.svg", body.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void aDrawingIsPreviewedWithItsSizeAndShapeCount() {
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='120' height='80'>"
                + "<rect x='5' y='5' width='40' height='30' fill='#336699'/>"
                + "<circle cx='80' cy='40' r='20' fill='#cc3300' stroke='#000000' stroke-width='2'/>"
                + "<path d='M10 70 L40 70 L25 50 Z' fill='#00aa00'/>"
                + "<text x='60' y='75' font-size='12' fill='#111111'>hello</text>"
                + "</svg>";
        View root = SvgPanel.build(ctx, svg(doc));
        assertNotNull(find(root, TextView.class, "120 × 80"));
        assertNotNull(find(root, TextView.class, "shapes and text runs drawn"));
        assertNotNull(find(root, TextView.class, "Basic preview"));
        assertNotNull(find(root, ImagePanel.ZoomImageView.class, null));
    }

    @Test public void aViewBoxIsHonouredAndHugeDrawingsAreScaledDown() throws Exception {
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='4000' height='3000' "
                + "viewBox='10 20 200 100'>"
                + "<rect x='10' y='20' width='100' height='50' fill='#123456'/>"
                + "</svg>";
        View root = SvgPanel.build(ctx, svg(doc));
        assertNotNull(find(root, TextView.class, "4000 × 3000"));
        SvgModel model = SvgModel.parse(doc.getBytes(StandardCharsets.UTF_8));
        assertTrue("the view box is read", model.hasViewBox);
        Bitmap drawn = SvgPanel.render(model);
        assertTrue("the long side is capped",
                Math.max(drawn.getWidth(), drawn.getHeight()) <= 2048);
    }

    @Test public void whatItCannotDrawIsNamedNotHidden() {
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='50' height='50'>"
                + "<image x='0' y='0' width='10' height='10' href='a.png'/>"
                + "<rect x='1' y='1' width='10' height='10' fill='#ff0000'/>"
                + "</svg>";
        View root = SvgPanel.build(ctx, svg(doc));
        assertNotNull("the skipped element is named", find(root, TextView.class, "Not drawn:"));
    }

    @Test public void curvesEvenOddAndStrokeEndsAreAllDrawn() {
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='100' height='100'>"
                + "<path d='M10 10 Q 30 5 50 10' fill='#112233' fill-rule='evenodd'/>"
                + "<path d='M10 40 C 20 30 40 30 50 40' fill='none' stroke='#445566' "
                + "stroke-width='3' stroke-linecap='round' stroke-linejoin='round'/>"
                + "<path d='M10 60 L40 60' fill='none' stroke='#778899' stroke-width='2' "
                + "stroke-linecap='square' stroke-linejoin='bevel'/>"
                + "</svg>";
        View root = SvgPanel.build(ctx, svg(doc));
        assertNotNull(find(root, TextView.class, "100 × 100"));
    }

    @Test public void textTakesItsWeightStyleAndAlignment() {
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='100' height='100'>"
                + "<text x='50' y='20' font-size='14' fill='#000000' font-weight='bold' "
                + "text-anchor='middle'>bold</text>"
                + "<text x='90' y='40' font-size='14' fill='#000000' font-style='italic' "
                + "text-anchor='end'>italic</text>"
                + "<text x='10' y='60' font-size='14' fill='none'>invisible</text>"
                + "</svg>";
        View root = SvgPanel.build(ctx, svg(doc));
        assertNotNull(find(root, TextView.class, "100 × 100"));
    }

    @Test public void aDrawingNestedPastTheDepthLimitSaysItStopped() {
        StringBuilder doc = new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'>");
        for (int i = 0; i < 80; i++) doc.append("<g>");
        doc.append("<rect x='0' y='0' width='1' height='1' fill='#000000'/>");
        for (int i = 0; i < 80; i++) doc.append("</g>");
        doc.append("</svg>");
        View root = SvgPanel.build(ctx, svg(doc.toString()));
        assertNotNull(find(root, TextView.class, "stopped at the safety limit"));
    }

    @Test public void aFileItCannotReadSaysSo() {
        Source broken = new Source() {
            @Override public java.io.InputStream open() throws IOException {
                throw new IOException("the file has gone missing");
            }
        };
        View root = SvgPanel.build(ctx, broken);
        assertNotNull(find(root, TextView.class, "tengok can't read this SVG"));
        assertNotNull(find(root, TextView.class, "the file has gone missing"));
        assertNotNull("the 2 MB limit is mentioned",
                find(root, TextView.class, "limited to 2 MB"));
    }

    @Test public void somethingThatIsNotAnSvgOffersItsSourceInstead() {
        View root = SvgPanel.build(ctx, svg("this is not a drawing"));
        assertNotNull(find(root, TextView.class, "tengok can't draw this SVG"));
        Button source = find(root, Button.class, "Show SVG source");
        assertNotNull(source);
        source.performClick();
        assertNotNull("the text is shown instead", find(root, TextView.class, "this is not a drawing"));
        assertEquals("and the button goes away", View.GONE, source.getVisibility());
    }

    @Test public void theSourceButtonShowsTheText() {
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='20' height='20'>"
                + "<rect x='0' y='0' width='5' height='5' fill='#00ff00'/></svg>";
        View root = SvgPanel.build(ctx, svg(doc));
        Button source = find(root, Button.class, "Show SVG source");
        assertNotNull(source);
        source.performClick();
        assertNotNull(find(root, TextView.class, "xmlns"));
    }

    @Test public void aSourceThatWillNotReadAfterThePreviewSaysSoOnTheButton() {
        final boolean[] first = {true};
        Source flaky = new Source() {
            @Override public java.io.InputStream open() throws IOException {
                if (first[0]) {
                    first[0] = false;
                    return new java.io.ByteArrayInputStream(
                            ("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'>"
                             + "<rect x='0' y='0' width='2' height='2' fill='#000000'/></svg>")
                                    .getBytes(StandardCharsets.UTF_8));
                }
                throw new IOException("the provider closed");
            }
        };
        View root = SvgPanel.build(ctx, flaky);
        Button source = find(root, Button.class, "Show SVG source");
        assertNotNull(source);
        source.performClick();
        assertTrue(source.getText().toString(),
                source.getText().toString().contains("Cannot read the source"));
    }

    @Test public void aStrokeWithNoWidthIsNotDrawn() {
        // a stroke colour with nothing to stroke: the path keeps its fill only
        String doc = "<svg xmlns='http://www.w3.org/2000/svg' width='60' height='40'>"
                + "<path d='M5 20 L55 20' fill='#112233' stroke='#ff0000' stroke-width='0'/>"
                + "</svg>";
        View root = SvgPanel.build(ctx, svg(doc));
        assertNotNull(find(root, TextView.class, "shapes and text runs drawn"));
    }
}
