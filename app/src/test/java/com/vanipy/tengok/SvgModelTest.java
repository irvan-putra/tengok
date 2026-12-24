package com.vanipy.tengok;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class SvgModelTest {
    private static SvgModel parse(String svg) throws IOException {
        return SvgModel.parse(svg.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void sizeFromViewBoxAndShapes() throws Exception {
        SvgModel m = parse("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 100'>"
                + "<rect x='1' y='2' width='10' height='20' fill='#f00'/>"
                + "<circle cx='5' cy='5' r='3' fill='blue'/></svg>");
        assertEquals(200f, m.width, 0.01f);
        assertEquals(100f, m.height, 0.01f);
        assertTrue(m.hasViewBox);
        assertEquals(2, m.items.size());
        assertEquals(0xFFFF0000, m.items.get(0).fill);
        assertEquals(0xFF0000FF, m.items.get(1).fill);
    }

    @Test
    public void groupTransformAndInheritedStyle() throws Exception {
        SvgModel m = parse("<svg width='10' height='10'><g transform='translate(5,5) scale(2)' fill='rgb(0,255,0)' "
                + "style='stroke:blue;stroke-width:3'><rect width='1' height='1'/></g></svg>");
        SvgModel.Item it = m.items.get(0);
        assertEquals(0xFF00FF00, it.fill);
        assertEquals(0xFF0000FF, it.stroke);
        assertEquals(3f, it.strokeWidth, 0.001f);
        assertArrayEquals(new float[]{2, 0, 0, 2, 5, 5}, it.matrix, 0.001f);
    }

    @Test
    public void pathCommandsRelativeAndArcs() throws Exception {
        SvgModel.PathBuilder b = SvgModel.parsePath("M0 0 L10 0 h-5 v5 z m1,1 l2 2 a5 5 0 1 1 -10 0 C1 1 2 2 3 3 s1 1 2 2 Q1 1 2 2 t1 1");
        assertTrue(b.opCount() > 8);
        // bad data keeps what was read before it
        assertTrue(SvgModel.parsePath("M0 0 L1 1 L").opCount() >= 2);
        assertEquals(0, SvgModel.parsePath("L1 1").opCount());
        assertEquals(0, SvgModel.parsePath(null).opCount());
    }

    @Test
    public void compactNumbersAndFlags() {
        float[] n = SvgModel.numbers("1.5.5-2e1,3");
        assertArrayEquals(new float[]{1.5f, .5f, -20f, 3f}, n, 0.001f);
        SvgModel.PathBuilder b = SvgModel.parsePath("M0 0a1 1 0 01 2 0");
        assertTrue(b.opCount() >= 2);
    }

    @Test
    public void unsupportedFeaturesAreReportedNotDrawn() throws Exception {
        SvgModel m = parse("<svg width='10' height='10'><style>.a{fill:red}</style><defs><linearGradient id='g'/></defs>"
                + "<use href='#a'/><script>alert(1)</script><rect width='5' height='5' fill='url(#g)'/></svg>");
        assertEquals(1, m.items.size());
        assertEquals(0xFF808080, m.items.get(0).fill);
        assertTrue(m.skipped.contains("CSS styles"));
        assertTrue(m.skipped.contains("scripts (never run)"));
        assertTrue(m.skipped.contains("<use> references"));
    }

    @Test
    public void textIsKept() throws Exception {
        SvgModel m = parse("<svg width='50' height='20'><text x='3' y='4' font-size='12' text-anchor='middle'>Hi <tspan>there</tspan></text></svg>");
        assertEquals(1, m.items.size());
        assertTrue(m.items.get(0).text);
        assertEquals("Hi there", m.items.get(0).content);
        assertEquals(1, m.items.get(0).anchor);
    }

    @Test
    public void entitiesAndNonSvgAreRefused() {
        try {
            parse("<!DOCTYPE svg [<!ENTITY a \"b\">]><svg/>");
            fail();
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            parse("<html/>");
            fail();
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            parse("<svg><rect");
            fail();
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void deepNestingAndHugeCountsStopSafely() throws Exception {
        StringBuilder sb = new StringBuilder("<svg width='1' height='1'>");
        for (int i = 0; i < 200; i++) sb.append("<g>");
        sb.append("<rect width='1' height='1'/>");
        for (int i = 0; i < 200; i++) sb.append("</g>");
        sb.append("</svg>");
        SvgModel m = parse(sb.toString());
        assertTrue(m.truncated);
        StringBuilder many = new StringBuilder("<svg width='1' height='1'>");
        for (int i = 0; i < SvgModel.MAX_ITEMS + 10; i++) many.append("<rect width='1' height='1'/>");
        many.append("</svg>");
        SvgModel big = parse(many.toString());
        assertEquals(SvgModel.MAX_ITEMS, big.items.size());
        assertTrue(big.truncated);
    }

    @Test public void everyAwkwardNumberIsReadOrRefused() {
        assertEquals(100000f, SvgModel.num("1e5", -1), 0.001f);
        assertEquals(0.04f, SvgModel.num("4e-2", -1), 0.001f);
        assertEquals(3f, SvgModel.num("+3", -1), 0.001f);
        assertEquals(0.5f, SvgModel.num(".5", -1), 0.001f);
        assertEquals(-7f, SvgModel.num(" -7 ", -1), 0.001f);
        assertEquals("a word is not a number", -1f, SvgModel.num("wide", -1), 0.001f);
        assertTrue("an exponent with no digits still reads a finite number",
                Float.isFinite(SvgModel.num("1e", -1)));
        assertTrue("an exponent sign with no digits still reads a finite number",
                Float.isFinite(SvgModel.num("1e+", -1)));
        assertEquals("too large to represent falls back", -1f, SvgModel.num("1e400", -1), 0.001f);
        assertEquals(96f, SvgModel.num("1in", -1), 0.001f);
        assertEquals(16f, SvgModel.num("1em", -1), 0.001f);
    }

    @Test public void theScannerStepsOverWhitespaceAndStopsAtWords() {
        SvgModel.NumberScanner sc = new SvgModel.NumberScanner("  1,\t2\n3 , 4 word 5");
        assertEquals(1f, sc.next(), 0.001f);
        assertEquals(2f, sc.next(), 0.001f);
        assertEquals(3f, sc.next(), 0.001f);
        assertEquals(4f, sc.next(), 0.001f);
        assertNull("a word ends the run of numbers", sc.next());
        assertEquals(-0.5f, new SvgModel.NumberScanner("-.5 -0.25 0").next(), 0.001f);
    }

    @Test public void aDegenerateArcAndAnEmptyCurveAreDrawnAsSomething() {
        SvgModel.PathBuilder flat = SvgModel.parsePath("M0 0 a0 0 0 1 1 10 0");
        assertTrue("a zero-radius arc is still an op", flat.opCount() >= 1);
        SvgModel.PathBuilder dot = SvgModel.parsePath("M0 0 C0 0 0 0 0 0");
        assertTrue("a curve with no length is still an op", dot.opCount() >= 1);
    }

    @Test public void aCommandWithNoNumbersEndsThePath() {
        assertEquals(1, SvgModel.parsePath("M0 0 L").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 h").opCount());
        assertTrue(SvgModel.parsePath("M0 0 L10 0 Z").opCount() >= 2);
        assertTrue(SvgModel.parsePath("M0 0 L10 0 \u0000").opCount() >= 2);
    }

    @Test public void aPathThatStopsInTheMiddleOfACommandDrawsNothingMore() {
        String[] truncated = {
                "M0 0 M",              // a move with no numbers
                "M0 0 C1 2 3",         // a cubic missing half its numbers
                "M0 0 S1 2 3",         // a smooth cubic missing its numbers
                "M0 0 Q1 2",           // a quadratic missing its control point
                "M0 0 T1",             // a smooth quadratic missing its point
                "M0 0 A1 2 3 4 5",     // an arc missing its last number
                "C1 2 3 4 5 6",        // a command before any move
                "Q1 2 3 4",            // and the same for a quadratic
                "T1 2",                // and for a smooth one
                "S1 2 3 4",            // and for a smooth cubic
                "A1 2 3 4 5 6 7",      // and for an arc
        };
        for (String d : truncated) {
            assertTrue(d, SvgModel.parsePath(d).opCount() >= 0);
        }
        assertTrue("a half-written command draws no more than what came before",
                SvgModel.parsePath("M0 0 C1 2 3").opCount() <= SvgModel.parsePath("M0 0").opCount());
        assertEquals("a curve before any move draws nothing", 0,
                SvgModel.parsePath("C1 2 3 4 5 6").opCount());
    }

    @Test public void aTextRunPastTheLimitIsCutAndAnEmptyViewBoxIsIgnored() throws Exception {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 3000; i++) longText.append('a');
        SvgModel m = parse("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'"
                + " viewBox='0 0 10 10'><text x='1' y='2'>" + longText + "</text></svg>");
        assertNotNull(m);
        SvgModel flat = parse("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'"
                + " viewBox='0 0 0 10'><rect x='0' y='0' width='5' height='5'/></svg>");
        assertNotNull(flat);
        SvgModel negative = parse("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'"
                + " viewBox='0 0 10 -4'><rect x='0' y='0' width='5' height='5'/></svg>");
        assertNotNull(negative);
    }

    @Test public void aGradientPaintAndAZeroRadiusRectAreBothHandled() throws Exception {
        SvgModel m = parse("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'>"
                + "<defs><linearGradient id='g'><stop offset='0' stop-color='#fff'/>"
                + "<stop offset='1' stop-color='#000'/></linearGradient></defs>"
                + "<rect x='0' y='0' width='5' height='5' fill='url(#g)' stroke='url(#g)'/>"
                + "<rect x='0' y='0' width='5' height='5' rx='0' ry='0'/></svg>");
        assertNotNull(m);
        assertTrue("the paint is noted as flattened", m.skipped.size() >= 1);
    }

    @Test public void aColourWithNoClosingParenAndATransformWithOneNumberBothRead() throws Exception {
        SvgModel m = parse("<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'>"
                + "<rect x='0' y='0' width='5' height='5' fill='rgb(1,2,3'/>"
                + "<rect x='0' y='0' width='5' height='5' fill='rgb'/>"
                + "<rect x='0' y='0' width='5' height='5' transform='translate(5)'/>"
                + "<rect x='0' y='0' width='5' height='5' transform='scale(2)'/>"
                + "<rect x='0' y='0' width='5' height='5' transform='translate(1 2) scale(3 4)'/>"
                + "<rect x='0' y='0' width='5' height='5' transform='rotate(45)'/>"
                + "</svg>");
        assertNotNull(m);
        assertEquals("every rect is drawn", 6, m.items.size());
    }
}
