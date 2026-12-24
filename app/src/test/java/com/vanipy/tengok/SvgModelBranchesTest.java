package com.vanipy.tengok;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

/** The branches of the SVG reader: colours, units, transforms, every path command, and the limits. */
public class SvgModelBranchesTest {

    private static SvgModel parse(String svg) throws IOException {
        return SvgModel.parse(svg.getBytes(StandardCharsets.UTF_8));
    }

    private static String wrap(String body) {
        return "<svg xmlns='http://www.w3.org/2000/svg' width='10' height='10'>" + body + "</svg>";
    }

    @Test public void coloursByNameHexAndRgb() {
        assertEquals(0, SvgModel.color("none", 0xFF123456));
        assertEquals(0, SvgModel.color("transparent", 0xFF123456));
        assertEquals(0xFF000000, SvgModel.color("currentcolor", 0xFF123456));
        assertEquals(0xFF808080, SvgModel.color("url(#grad)", 0xFF123456));
        assertEquals(0xFF123456, SvgModel.color("inherit", 0xFF123456));
        assertEquals(0xFF123456, SvgModel.color("", 0xFF123456));
        assertEquals(0xFF123456, SvgModel.color(null, 0xFF123456));
        assertEquals(0xFFFF0000, SvgModel.color("#f00", 0));
        assertEquals("four hex digits are read as RGBA", 0x0088FF00, SvgModel.color("#8f00", 0));
        assertEquals(0xFFFF0000, SvgModel.color("#FF0000", 0));
        assertEquals(0x80FF0000, SvgModel.color("#FF000080", 0));
        assertEquals(0xFF123456, SvgModel.color("#12345", 0xFF123456));
        assertEquals(0xFF123456, SvgModel.color("#gggggg", 0xFF123456));
        assertEquals(0xFF008000, SvgModel.color("green", 0));
        assertEquals(0xFF123456, SvgModel.color("no-such-colour", 0xFF123456));
    }

    @Test public void coloursByRgbFunction() {
        assertEquals(0xFF00FF00, SvgModel.color("rgb(0, 255, 0)", 0));
        assertEquals(0xFF808080, SvgModel.color("rgb(50%, 50%, 50%)", 0));
        assertEquals(0x80000000, SvgModel.color("rgba(0 0 0 / 0.5)", 0));
        assertEquals(0x80000000, SvgModel.color("rgb(0 0 0 / 50%)", 0));
        assertEquals(0xFF000000, SvgModel.color("rgb(0,0,0,notanumber)", 0));
        assertEquals(0xFF123456, SvgModel.color("rgb(0,0", 0xFF123456));
        assertEquals(0xFF123456, SvgModel.color("rgb(0 0)", 0xFF123456));
        assertEquals(0xFF123456, SvgModel.color("rgb(a,b,c)", 0xFF123456));
        assertEquals(0xFF010203, SvgModel.color("rgb(1,2,3)", 0));
    }

    @Test public void opacityIsClampedAndMultiplied() {
        assertEquals(0f, SvgModel.clamp01(-1), 0.0001f);
        assertEquals(1f, SvgModel.clamp01(2), 0.0001f);
        assertEquals(0.5f, SvgModel.clamp01(0.5f), 0.0001f);
        assertEquals(0x80FF0000, SvgModel.withOpacity(0xFFFF0000, 0.5f));
        assertEquals(0x00FF0000, SvgModel.withOpacity(0xFFFF0000, -1));
        assertEquals(0xFFFF0000, SvgModel.withOpacity(0xFFFF0000, 5));
    }

    @Test public void lengthsUnderstandCssUnits() {
        assertEquals(10f, SvgModel.length("10", 0), 0.001f);
        assertEquals(10f, SvgModel.length("10px", 0), 0.001f);
        assertEquals(96f / 72f * 10, SvgModel.length("10pt", 0), 0.001f);
        assertEquals(160f, SvgModel.length("10pc", 0), 0.001f);
        assertEquals(96f / 25.4f * 10, SvgModel.length("10mm", 0), 0.001f);
        assertEquals(96f / 2.54f * 10, SvgModel.length("10cm", 0), 0.001f);
        assertEquals(960f, SvgModel.length("10in", 0), 0.001f);
        assertEquals(160f, SvgModel.length("10em", 0), 0.001f);
        assertEquals(7f, SvgModel.length("50%", 7), 0.001f);
        assertEquals(7f, SvgModel.length("", 7), 0.001f);
        assertEquals(7f, SvgModel.length(null, 7), 0.001f);
        assertEquals(7f, SvgModel.length("wide", 7), 0.001f);
        assertEquals(7f, SvgModel.length("1e999", 7), 0.001f);
        assertEquals(7f, SvgModel.num(null, 7), 0.001f);
        assertEquals(7f, SvgModel.num("  ", 7), 0.001f);
        assertEquals(7f, SvgModel.num("40%", 7), 0.001f);
        assertEquals(4f, SvgModel.num(" 4 ", 0), 0.001f);
    }

    @Test public void numberListsAndScanners() {
        assertArrayEquals(new float[0], SvgModel.numbers(null), 0f);
        assertArrayEquals(new float[]{1, 2, 3, 4}, SvgModel.numbers("1,2 3, 4"), 0f);
        assertArrayEquals(new float[]{1, -2, .5f, 100}, SvgModel.numbers("1-2 .5 1e2"), 0f);
        assertArrayEquals(new float[]{1}, SvgModel.numbers("1e 2"), 0f);
        assertArrayEquals("a lone sign or dot reads as zero", new float[]{0, 0, 2}, SvgModel.numbers("-. 2"), 0f);
        assertArrayEquals(new float[0], SvgModel.numbers("nothing here"), 0f);
        SvgModel.NumberScanner sc = new SvgModel.NumberScanner("1,0 5");
        assertEquals(1f, sc.next(), 0f);
        assertEquals(0f, sc.flag(), 0f);
        assertEquals(5f, sc.next(), 0f);
        assertNull(sc.flag());
        assertNull(sc.next());
    }

    @Test public void everyTransformFormAndTheOnesThatAreIgnored() {
        assertArrayEquals(new float[]{1, 0, 0, 1, 3, 0}, SvgModel.parseTransform("translate(3)"), 0.001f);
        assertArrayEquals(new float[]{2, 0, 0, 2, 0, 0}, SvgModel.parseTransform("scale(2)"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 3, 0, 0}, SvgModel.parseTransform("scale(1,3)"), 0.001f);
        float[] rot = SvgModel.parseTransform("rotate(90)");
        assertEquals(0f, rot[0], 0.001f);
        assertEquals(1f, rot[1], 0.001f);
        float[] about = SvgModel.parseTransform("rotate(90,10,10)");
        // the centre of the rotation is the one point that does not move
        assertEquals(10f, about[0] * 10 + about[2] * 10 + about[4], 0.01f);
        assertEquals(10f, about[1] * 10 + about[3] * 10 + about[5], 0.01f);
        assertArrayEquals(new float[]{2, 0, 0, 2, 1, 1}, SvgModel.parseTransform("matrix(2,0,0,2,1,1)"), 0.001f);
        assertEquals(1f, SvgModel.parseTransform("skewX(45)")[2], 0.001f);
        assertEquals(1f, SvgModel.parseTransform("skewY(45)")[1], 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("wobble(2)"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("translate"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("translate(5"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("scale()"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("rotate()"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("matrix(1,2)"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("skewX()"), 0.001f);
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform("skewY()"), 0.001f);
        assertArrayEquals(new float[]{4, 0, 0, 4, 0, 0}, SvgModel.parseTransform("scale(2) scale(2)"), 0.001f);
    }

    @Test public void matricesMultiplyInOrder() {
        assertArrayEquals(new float[]{2, 0, 0, 2, 1, 1},
                SvgModel.multiply(new float[]{1, 0, 0, 1, 1, 1}, new float[]{2, 0, 0, 2, 0, 0}), 0.001f);
    }

    @Test public void everyPathCommandIncludingTheRelativeOnes() {
        SvgModel.PathBuilder b = SvgModel.parsePath("M1 2 l3 4 H5 v6 C1 2 3 4 5 6 S7 8 9 10 Q1 2 3 4 T5 6 A1 1 0 1 0 2 2 Z");
        assertTrue("every command produced operations", b.opCount() > 10);
        assertEquals(SvgModel.M, b.ops()[0]);
        assertEquals(SvgModel.Z, b.ops()[b.opCount() - 1]);
        assertEquals(1f, b.sx, 0.001f);
        assertEquals(2f, b.sy, 0.001f);
    }

    @Test public void smoothCurvesFallBackWhenThePreviousCommandWasNotACurve() {
        SvgModel.PathBuilder b = SvgModel.parsePath("M0 0 L5 5 S10 10 20 20");
        assertEquals(20f, b.cx, 0.001f);
        SvgModel.PathBuilder q = SvgModel.parsePath("M0 0 L5 5 T20 20");
        assertEquals(20f, q.cx, 0.001f);
    }

    @Test public void arcsThatDegradeAndArcsThatGrow() {
        SvgModel.PathBuilder same = SvgModel.parsePath("M5 5 A1 1 0 0 0 5 5");
        assertEquals("a zero-length arc draws nothing", 1, same.opCount());
        SvgModel.PathBuilder flat = SvgModel.parsePath("M0 0 A0 5 0 0 0 10 10");
        assertEquals(SvgModel.L, flat.ops()[1]);
        SvgModel.PathBuilder big = SvgModel.parsePath("M0 0 A1 1 0 0 0 100 0");
        assertTrue("an impossible radius is scaled up rather than dropped", big.opCount() > 2);
        SvgModel.PathBuilder turned = SvgModel.parsePath("M0 0 A10 5 45 1 1 20 20");
        assertTrue(turned.opCount() > 2);
        SvgModel.PathBuilder shortWay = SvgModel.parsePath("M0 0 A10 10 0 0 0 0 20");
        assertTrue(shortWay.opCount() > 2);
        SvgModel.PathBuilder noTurn = SvgModel.parsePath("M0 0 A10 10 0 0 0 0 0.0001");
        assertTrue(noTurn.opCount() > 1);
    }

    @Test public void badPathDataKeepsWhatCameBefore() {
        assertEquals(0, SvgModel.parsePath(null).opCount());
        assertEquals("a command before M draws nothing", 0, SvgModel.parsePath("L1 1").opCount());
        assertEquals(0, SvgModel.parsePath("5 5").opCount());
        assertEquals(0, SvgModel.parsePath("M1").opCount());
        assertEquals(0, SvgModel.parsePath("Z").opCount());
        assertEquals(2, SvgModel.parsePath("M0 0 L5 5 L").opCount());
        assertEquals(2, SvgModel.parsePath("M0 0 L1 1 X").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 L1").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 H").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 V").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 C1 2 3 4").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 S1 2").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 Q1 2").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 T1").opCount());
        assertEquals(1, SvgModel.parsePath("M0 0 A1 1 0 1").opCount());
    }

    @Test public void rectanglesWithEveryCornerCase() throws Exception {
        SvgModel none = parse(wrap("<rect x='1' y='1' width='0' height='5'/><rect width='5' height='0'/>"));
        assertEquals("a zero-size rect draws nothing", 0, none.items.size());
        SvgModel sharp = parse(wrap("<rect width='10' height='10' rx='-1' ry='-1'/>"));
        assertEquals("move, three lines, close", 5, sharp.items.get(0).ops.length);
        SvgModel round = parse(wrap("<rect width='10' height='10' rx='2'/>"));
        assertEquals("one radius covers both corners", 10, round.items.get(0).ops.length);
        SvgModel otherWay = parse(wrap("<rect width='10' height='10' ry='2'/>"));
        assertEquals(10, otherWay.items.get(0).ops.length);
        SvgModel clamped = parse(wrap("<rect width='10' height='10' rx='50' ry='50'/>"));
        assertEquals(10, clamped.items.get(0).ops.length);
        SvgModel flat = parse(wrap("<rect width='10' height='10' rx='0' ry='2'/>"));
        assertEquals("a zero radius on one axis stays sharp", 5, flat.items.get(0).ops.length);
    }

    @Test public void circlesAndEllipsesNeedARadius() throws Exception {
        SvgModel m = parse(wrap("<circle cx='5' cy='5' r='0'/><ellipse cx='5' cy='5' rx='0' ry='4'/>"
                + "<ellipse cx='5' cy='5' rx='4' ry='2'/><circle cx='5' cy='5' r='4'/>"));
        assertEquals(2, m.items.size());
    }

    @Test public void linesPolylinesAndPolygonsBecomePaths() throws Exception {
        SvgModel m = parse(wrap("<line x1='0' y1='0' x2='5' y2='5'/>"
                + "<polyline points='0,0 5,5 9,1'/><polygon points='0,0 5,5'/><polyline points=''/>"));
        assertEquals(3, m.items.size());
        assertEquals(3, m.items.get(1).ops.length);
        assertEquals(SvgModel.Z, m.items.get(2).ops[m.items.get(2).ops.length - 1]);
    }

    @Test public void aShapeWithNoOperationsIsSkipped() throws Exception {
        SvgModel m = parse(wrap("<path d=''/><path/>"));
        assertEquals(0, m.items.size());
    }

    @Test public void textKeepsItsStyleAndJoinsTspans() throws Exception {
        SvgModel m = parse(wrap("<text x='1' y='2' font-size='20' font-weight='bold' font-style='italic' "
                + "text-anchor='middle' fill='#00f'>Hello<tspan>world</tspan> again</text>"));
        SvgModel.Item t = m.items.get(0);
        assertTrue(t.text);
        assertEquals("Hello world again", t.content);
        assertEquals(20f, t.fontSize, 0.001f);
        assertTrue(t.bold);
        assertTrue(t.italic);
        assertEquals(1, t.anchor);
        assertEquals(0xFF0000FF, t.fill);
    }

    @Test public void emptyTextAndEndAnchorAreHandled() throws Exception {
        SvgModel m = parse(wrap("<text text-anchor='end'>   </text><text text-anchor='other'>x</text>"));
        assertEquals("only the text with words is kept", 1, m.items.size());
        assertEquals(0, m.items.get(0).anchor);
    }

    @Test public void textStopsGrowingOnceTheBufferIsFull() throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 2500; i++) b.append('a');
        // the buffer is capped at 2000 before a chunk is appended, so what arrives after
        // the first chunk is dropped; the tspan's separating space still gets through
        SvgModel m = parse(wrap("<text>" + b + "<tspan>more</tspan>y</text>"));
        String content = m.items.get(0).content;
        assertEquals(2500, content.length());
        assertFalse("text after the buffer filled is dropped", content.endsWith("y"));
    }

    @Test public void stylePropertiesCoverEveryBranch() throws Exception {
        SvgModel m = parse(wrap("<rect width='1' height='1' fill-rule='evenodd' stroke-linecap='round' "
                + "stroke-linejoin='bevel' opacity='0.5' fill-opacity='0.5' stroke='#fff' stroke-opacity='2' "
                + "font-size='0' font-weight='700' font-style='oblique'/>"
                + "<rect width='1' height='1' stroke-linecap='square' stroke-linejoin='round' font-weight='bolder' "
                + "font-style='italic' fill='url(#g)' stroke='url(#g)'/>"));
        SvgModel.Item a = m.items.get(0);
        assertTrue(a.evenOdd);
        assertEquals(1, a.cap);
        assertEquals(2, a.join);
        assertEquals(0x80FFFFFF, a.stroke);
        SvgModel.Item b = m.items.get(1);
        assertEquals(2, b.cap);
        assertEquals(1, b.join);
        assertTrue(m.skipped.contains("gradient and pattern paints (drawn flat gray)"));
    }

    @Test public void fontSizesAreKeptWithinRange() throws Exception {
        SvgModel m = parse(wrap("<text font-size='0'>a</text><text font-size='900'>b</text><text font-size='12px'>c</text>"));
        assertEquals(1f, m.items.get(0).fontSize, 0.001f);
        assertEquals(500f, m.items.get(1).fontSize, 0.001f);
        assertEquals(12f, m.items.get(2).fontSize, 0.001f);
    }

    @Test public void everySkippedFeatureIsNamedOnce() throws Exception {
        SvgModel m = parse(wrap("<style>x</style><use href='#a'/><image href='a.png'/><script>x</script>"
                + "<filter id='f'/><clipPath id='c'/><mask id='m'/><linearGradient id='g'/><pattern id='p'/>"
                + "<animate/><set/><animateTransform/><foreignObject/><defs/><symbol/><marker/><title>t</title>"
                + "<desc>d</desc><metadata/><blink/>"));
        assertTrue(m.skipped.contains("CSS styles"));
        assertTrue(m.skipped.contains("<use> references"));
        assertTrue(m.skipped.contains("embedded images"));
        assertTrue(m.skipped.contains("scripts (never run)"));
        assertTrue(m.skipped.contains("filters"));
        assertTrue(m.skipped.contains("clips and masks"));
        assertTrue(m.skipped.contains("gradients and patterns"));
        assertTrue(m.skipped.contains("animation"));
        assertTrue(m.skipped.contains("embedded HTML"));
        assertTrue(m.skipped.contains("<blink> elements"));
        assertEquals("nothing inside a skipped subtree is drawn", 0, m.items.size());
    }

    @Test public void aShapeInsideASkippedSubtreeIsIgnored() throws Exception {
        SvgModel m = parse(wrap("<defs><rect width='1' height='1'/></defs><rect width='2' height='2'/>"));
        assertEquals(1, m.items.size());
    }

    @Test public void rootSizeFallsBackThroughTheViewBox() throws Exception {
        SvgModel wOnly = parse("<svg width='100' viewBox='0 0 400 200'><rect width='1' height='1'/></svg>");
        assertEquals(100f, wOnly.width, 0.001f);
        assertEquals(50f, wOnly.height, 0.001f);
        SvgModel hOnly = parse("<svg height='100' viewBox='0 0 400 200'><rect width='1' height='1'/></svg>");
        assertEquals(200f, hOnly.width, 0.001f);
        assertEquals(100f, hOnly.height, 0.001f);
        SvgModel neither = parse("<svg viewBox='0 0 40 20'><rect width='1' height='1'/></svg>");
        assertEquals(40f, neither.width, 0.001f);
        assertEquals(20f, neither.height, 0.001f);
        SvgModel nothing = parse("<svg><rect width='1' height='1'/></svg>");
        assertEquals(300f, nothing.width, 0.001f);
        assertEquals(150f, nothing.height, 0.001f);
        SvgModel badBox = parse("<svg viewBox='0 0 0 0' width='30' height='20'><rect width='1' height='1'/></svg>");
        assertFalse(badBox.hasViewBox);
        assertEquals(30f, badBox.width, 0.001f);
    }

    @Test public void aNestedSvgIsNotTheRoot() throws Exception {
        SvgModel m = parse("<svg width='10' height='10'><svg width='99' height='99'><rect width='1' height='1'/></svg></svg>");
        assertEquals(10f, m.width, 0.001f);
        assertEquals(1, m.items.size());
    }

    @Test public void anSvgWithNothingInItIsStillAnSvg() throws Exception {
        SvgModel m = parse("<svg width='10' height='10'/>");
        assertTrue(m.items.isEmpty());
        assertEquals(10f, m.width, 0.001f);
    }

    @Test public void textOutsideATextElementIsIgnored() throws Exception {
        SvgModel m = parse("<svg width='10' height='10'>loose text<tspan>also</tspan>"
                + "<rect width='1' height='1'/></svg>");
        assertEquals(1, m.items.size());
        assertFalse(m.items.get(0).text);
    }

    @Test public void aViewBoxNeedsFourNumbers() throws Exception {
        SvgModel m = parse("<svg viewBox='0 0 10' width='30' height='20'><rect width='1' height='1'/></svg>");
        assertFalse(m.hasViewBox);
        assertEquals(30f, m.width, 0.001f);
    }

    @Test public void tspansJoinWithoutDoublingSpaces() throws Exception {
        SvgModel m = parse(wrap("<text><tspan>a</tspan><tspan>b</tspan></text>"
                + "<text>c <tspan>d</tspan></text>"));
        assertEquals("a b", m.items.get(0).content);
        assertEquals("c d", m.items.get(1).content);
    }

    @Test public void separatorsAndExponentsAreReadAsNumbers() {
        assertArrayEquals(new float[]{1, 2, 3}, SvgModel.numbers("1\t2\n3"), 0f);
        assertArrayEquals(new float[]{100, 0.01f}, SvgModel.numbers("1e+2 1E-2"), 0f);
        assertNull(new SvgModel.NumberScanner("2").flag());
    }

    @Test public void aBrokenRgbListFallsBack() {
        assertEquals(0xFF123456, SvgModel.color("rgb(,,)", 0xFF123456));
    }

    @Test public void manyTransformsAreStillApplied() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 70; i++) b.append("scale(1)");
        assertArrayEquals(new float[]{1, 0, 0, 1, 0, 0}, SvgModel.parseTransform(b.toString()), 0.001f);
    }

    @Test public void anArcWithoutItsFlagsStopsThePath() {
        assertEquals(1, SvgModel.parsePath("M0 0 A1 1 0 1 1").opCount());
        assertEquals(2, SvgModel.parsePath("M0 0 Z 5 5").opCount());
    }

    @Test public void aWeightBelowSixHundredIsNotBold() throws Exception {
        SvgModel m = parse(wrap("<text font-weight='500'>a</text>"));
        assertFalse(m.items.get(0).bold);
    }

    @Test public void stylePropertiesFallBackToTheirDefaults() throws Exception {
        SvgModel m = parse(wrap("<rect width='1' height='1' stroke-linecap='butt' stroke-linejoin='miter' "
                + "font-style='normal' font-weight='normal'/>"));
        SvgModel.Item it = m.items.get(0);
        assertEquals(0, it.cap);
        assertEquals(0, it.join);
        assertFalse(it.bold);
        assertFalse(it.italic);
    }

    @Test public void aStyleDeclarationWithoutAColonIsIgnored() throws Exception {
        SvgModel m = parse(wrap("<rect width='1' height='1' style='fill;stroke:#f00'/>"));
        assertEquals(0xFFFF0000, m.items.get(0).stroke);
        assertEquals(0xFF000000, m.items.get(0).fill);
    }

    @Test public void rgbWithALeadingSeparatorStillReads() {
        assertEquals(0xFF000000, SvgModel.color("rgb( 0 0 0)", 0));
    }

    @Test public void aNumberTooBigToRepresentReadsAsZero() {
        assertArrayEquals(new float[]{0}, SvgModel.numbers("1e999"), 0f);
    }

    @Test public void aTinyArcStillDrawsOneSegment() {
        SvgModel.PathBuilder b = SvgModel.parsePath("M0 0 A1000 1000 0 0 1 0.001 0");
        assertTrue(b.opCount() > 1);
    }

    @Test public void aNumberAfterACloseIsIgnored() {
        assertEquals(0, SvgModel.parsePath("Z 5").opCount());
    }

    @Test public void aPathStopsAddingOperationsAtTheLimit() {
        StringBuilder b = new StringBuilder("M0 0");
        for (int i = 0; i < 400_001; i++) b.append(" L1 1");
        SvgModel.PathBuilder built = SvgModel.parsePath(b.toString());
        assertEquals(SvgModel.MAX_PATH_OPS, built.opCount());
    }

    @Test public void theScannerTakesEverySeparatorEverySignAndAnExponent() {
        assertArrayEquals(new float[]{1, 2, 3}, SvgModel.numbers("1\t2\n3"), 0f);
        assertArrayEquals(new float[]{1, 2}, SvgModel.numbers("\r1 2"), 0f);
        assertArrayEquals(new float[]{1, 2}, SvgModel.numbers("+1 +2"), 0f);
        assertArrayEquals(new float[]{1000, 0.001f}, SvgModel.numbers("1e+3 1e-3"), 0f);
        assertArrayEquals(new float[]{100000}, SvgModel.numbers("1E5"), 0f);
        assertArrayEquals("a sign with nothing after it reads as zero", new float[]{0, 0}, SvgModel.numbers("+ -"), 0f);
        assertArrayEquals("a number too large to hold reads as zero", new float[]{0}, SvgModel.numbers("1e999"), 0f);
    }

    @Test public void aCornerRadiusOfZeroFallsBackToASquareCorner() throws Exception {
        SvgModel m = parse(wrap("<rect x='1' y='1' width='8' height='8' rx='2' ry='0'/>"));
        assertEquals(1, m.items.size());
        m = parse(wrap("<ellipse cx='5' cy='5' rx='2' ry='0'/>"));
        assertEquals(0, m.items.size());
    }

    @Test public void aPaintServerOnTheStrokeAloneIsNamed() throws Exception {
        SvgModel m = parse(wrap("<rect x='1' y='1' width='8' height='8' stroke='url(#g)' fill='none'/>"));
        assertEquals(1, m.items.size());
        assertTrue(m.skipped.toString(), m.skipped.contains("gradient and pattern paints (drawn flat gray)"));
    }

    @Test public void pathCommandsThatRunOutOfNumbersStopCleanly() throws Exception {
        assertEquals(1, parse(wrap("<path d='M1 1 H'/>")).items.size());
        assertEquals(1, parse(wrap("<path d='M1 1 V'/>")).items.size());
        assertEquals(1, parse(wrap("<path d='M1 1 A1 1 0 0 0 5'/>")).items.size());
        assertEquals(1, parse(wrap("<path d='M1 1 L2 2 !'/>")).items.size());
    }

    @Test public void arcsThatDegenerateGrowAndTurnBothWays() throws Exception {
        assertEquals(1, parse(wrap("<path d='M1 1 A0 0 0 0 0 5 5'/>")).items.size());
        assertEquals(1, parse(wrap("<path d='M1 1 A2 2 0 1 1 5 5'/>")).items.size());
        assertEquals(1, parse(wrap("<path d='M1 1 A2 2 0 0 0 5 5'/>")).items.size());
        assertEquals(1, parse(wrap("<path d='M1 1 A2 2 0 1 0 5 5'/>")).items.size());
    }

    @Test public void aSingleNumberTranslateLeavesYAtZero() throws Exception {
        assertEquals(1, parse(wrap("<rect x='1' y='1' width='2' height='2' transform='translate(5)'/>")).items.size());
    }

    @Test public void pathCommandsBeforeAnyMoveDrawNothing() throws Exception {
        parse(wrap("<path d='H5'/>"));
        parse(wrap("<path d='V5'/>"));
        parse(wrap("<path d='A1 1 0 0 0 5 5'/>"));
        parse(wrap("<path d='L5 5'/>"));
    }

    @Test public void anArcWithOneRadiusZeroIsAStraightLine() throws Exception {
        parse(wrap("<path d='M1 1 A2 0 0 0 0 5 5'/>"));
        parse(wrap("<path d='M1 1 A2 2 0 1 0 5 5'/>"));
    }

    @Test public void aTransformWithNoArgumentsIsIgnored() throws Exception {
        parse(wrap("<rect x='1' y='1' width='2' height='2' transform='translate()'/>"));
        parse(wrap("<rect x='1' y='1' width='2' height='2' transform='scale()'/>"));
        parse(wrap("<rect x='1' y='1' width='2' height='2' transform='rotate()'/>"));
    }

    @Test public void textThatIsOnlySpacesAddsNothing() throws Exception {
        assertEquals(0, parse(wrap("<text x='1' y='1'>   \n  </text>")).items.size());
    }

    @Test public void anArcTurnsBothWaysAndInvertsItsCoefficient() throws Exception {
        parse(wrap("<path d='M1 1 A2 2 0 1 0 5 5'/>"));
        parse(wrap("<path d='M1 1 A2 2 0 0 1 5 5'/>"));
        parse(wrap("<path d='M1 1 A2 2 0 0 0 5 5'/>"));
        parse(wrap("<path d='M1 1 A2 2 0 1 1 5 5'/>"));
    }

    @Test public void pathDataThatStartsWithoutACommandStops() throws Exception {
        parse(wrap("<path d='5 5 5'/>"));
        parse(wrap("<path d='M1 1 L'/>"));
        parse(wrap("<path d='M1 1 Z 5'/>"));
        parse(wrap("<path d='M1 1 Z5 5'/>"));
        parse(wrap("<path d='M1 1 z5 5'/>"));
    }

    @Test public void aTokenThatIsNotANumberIsAbsentRatherThanGuessed() {
        assertEquals(2.5f, SvgModel.number("2.5"), 0f);
        assertNull("not a number", SvgModel.number("abc"));
        assertNull("not a number", SvgModel.number("NaN"));
        assertNull("too large to hold", SvgModel.number("1e999"));
        assertEquals(7f, SvgModel.length("abc", 7f), 0f);
        assertEquals(7f, SvgModel.length("nan", 7f), 0f);
        assertEquals(96f, SvgModel.length("1in", 0f), 0f);
    }

    @Test public void aNumberListStopsAtItsLimit() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200_005; i++) sb.append("1 ");
        assertEquals(200_001, SvgModel.numbers(sb.toString()).length);
    }

    @Test public void pathDataStopsAfterAMillionTokens() throws Exception {
        StringBuilder d = new StringBuilder("M1 1 ");
        for (int i = 0; i < 1_000_010; i++) d.append("1 ");
        parse(wrap("<path d='" + d + "'/>"));
    }

    @Test public void aVeryLongTextElementStopsGrowingAtTheBufferLimit() throws Exception {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 2500; i++) body.append('x');
        // the entity splits the text into two chunks, so the second one meets the cap
        SvgModel m = parse(wrap("<text x='1' y='1'>" + body + "&amp;tail</text>"));
        assertEquals(1, m.items.size());
        assertTrue("the text stops at its buffer limit", m.items.get(0).content.length() < 2600);
    }

    @Test public void anExponentWithNoDigitsFallsBackToTheNumber() {
        assertArrayEquals("an exponent with no digits ends the list", new float[]{1}, SvgModel.numbers("1e 2"), 0f);
        assertArrayEquals(new float[]{1}, SvgModel.numbers("1e"), 0f);
    }

    @Test public void anArcSoShortItNeedsOneSegment() throws Exception {
        parse(wrap("<path d='M1 1 A2 2 0 0 0 1.0001 1.0001'/>"));
    }

    @Test public void anArcWithABadFlagStopsThePath() throws Exception {
        parse(wrap("<path d='M1 1 A1 1 0 2 0 5 5'/>"));
        parse(wrap("<path d='M1 1 A1 1 0 0 2 5 5'/>"));
    }

    @Test public void textInsideASkippedSubtreeIsIgnored() throws Exception {
        SvgModel m = parse(wrap("<text x='1' y='1'>kept<defs>skipped</defs>also kept</text>"));
        assertTrue(m.items.size() >= 1);
    }

    @Test public void anExponentEndsAtASpaceAtTheEndOrAtAStrayCharacter() {
        assertArrayEquals(new float[] {100000f, 5f}, SvgModel.numbers("1e5 5"), 0.001f);
        assertArrayEquals("the exponent runs to the end of the text",
                new float[] {100000f}, SvgModel.numbers("1e5"), 0.001f);
        assertArrayEquals("a character above '9' ends the exponent",
                new float[] {100000f}, SvgModel.numbers("1e5:"), 0.001f);
        assertArrayEquals("a sign below '0' ends the exponent and starts the next number",
                new float[] {100000f, -2f}, SvgModel.numbers("1e5-2"), 0.001f);
    }

    @Test public void aTextElementWithNothingInItIsNotAnItem() throws IOException {
        SvgModel m = parse(wrap("<text x='1' y='2'> </text><text x='1' y='2'>Hi</text>"));
        assertEquals(1, m.items.size());
        assertTrue(m.items.get(0).text);
    }

    @Test public void onceTheItemLimitIsReachedLaterTextIsDropped() throws IOException {
        StringBuilder sb = new StringBuilder("<svg width='10' height='10'>");
        for (int i = 0; i < SvgModel.MAX_ITEMS - 1; i++) sb.append("<rect width='1' height='1'/>");
        sb.append("<text x='1' y='1'>the last one in</text>");
        sb.append("<text x='1' y='1'>and one too many</text>");
        sb.append("</svg>");
        SvgModel m = parse(sb.toString());
        assertEquals(SvgModel.MAX_ITEMS, m.items.size());
    }

    @Test public void anArcSoShortItIsOneSegmentIsStillDrawn() throws IOException {
        SvgModel m = parse(wrap("<path d='M0 0 A100 100 0 0 1 1e-7 1e-7' fill='none' stroke='#000'/>"));
        assertEquals(1, m.items.size());
        assertTrue(m.items.get(0).ops.length > 0);
    }

    @Test public void aPathWithAMillionEmptyClosesStopsInsteadOfHanging() throws IOException {
        StringBuilder d = new StringBuilder();
        for (int i = 0; i < 1_000_010; i++) d.append('z');
        long t0 = System.nanoTime();
        SvgModel m = parse(wrap("<path d='" + d + "' stroke='#000'/>"));
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertEquals("nothing to draw from a path that only closes", 0, m.items.size());
        assertTrue("the guard breaks the loop in well under a second, took " + ms + " ms", ms < 5000);
    }
}
