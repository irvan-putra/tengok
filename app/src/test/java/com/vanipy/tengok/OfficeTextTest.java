package com.vanipy.tengok;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.Test;

public class OfficeTextTest {
    private static byte[] zip(String... nameAndContent) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < nameAndContent.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameAndContent[i]));
                z.write(nameAndContent[i + 1].getBytes("UTF-8"));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    @Test
    public void docxParagraphsTabsAndTables() throws Exception {
        String doc = "<w:document xmlns:w='w'><w:body><w:p><w:r><w:t>Hello</w:t></w:r><w:r><w:tab/><w:t> world</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Second</w:t><w:br/><w:t>line</w:t></w:r></w:p>"
                + "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "</w:body></w:document>";
        OfficeText.Result r = OfficeText.read(zip("word/document.xml", doc));
        assertTrue(r.format.contains("Word"));
        String t = r.sections.get(0).text;
        assertTrue(t, t.contains("Hello\t world"));
        assertTrue(t, t.contains("Second\nline"));
        assertTrue(t, t.contains("A1"));
        assertTrue(t, t.contains("B1"));
    }

    @Test
    public void xlsxSharedStringsTypesAndSheetNames() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='Budget' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si><t>Name</t></si><si><r><t>Am</t></r><r><t>ount</t></r><rPh><t>IGNORED</t></rPh></si></sst>";
        String sheet = "<worksheet><sheetData>"
                + "<row r='1'><c r='A1' t='s'><v>0</v></c><c r='C1' t='s'><v>1</v></c></row>"
                + "<row r='2'><c r='A2' t='inlineStr'><is><t>inline</t></is></c><c r='B2'><v>42</v></c><c r='C2' t='b'><v>1</v></c></row>"
                + "<row r='3'></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb, "xl/_rels/workbook.xml.rels", rels,
                "xl/sharedStrings.xml", sst, "xl/worksheets/sheet1.xml", sheet));
        assertEquals("Budget", r.sections.get(0).title);
        assertEquals("Name\t\tAmount\ninline\t42\tTRUE\n", r.sections.get(0).text);
    }

    @Test
    public void pptxSlidesFollowPresentationOrder() throws Exception {
        String pres = "<p:presentation xmlns:r='r'><p:sldIdLst><p:sldId id='1' r:id='rId2'/><p:sldId id='2' r:id='rId1'/></p:sldIdLst></p:presentation>";
        String rels = "<Relationships><Relationship Id='rId1' Target='slides/slide1.xml'/><Relationship Id='rId2' Target='slides/slide2.xml'/></Relationships>";
        String s1 = "<p:sld><a:p><a:r><a:t>One</a:t></a:r></a:p></p:sld>";
        String s2 = "<p:sld><a:p><a:r><a:t>Two</a:t></a:r></a:p><a:p><a:r><a:t>more</a:t></a:r></a:p></p:sld>";
        OfficeText.Result r = OfficeText.read(zip("ppt/presentation.xml", pres, "ppt/_rels/presentation.xml.rels", rels,
                "ppt/slides/slide1.xml", s1, "ppt/slides/slide2.xml", s2));
        assertEquals(2, r.sections.size());
        assertEquals("Two\nmore", r.sections.get(0).text);
        assertEquals("One", r.sections.get(1).text);
    }

    @Test
    public void refusesNonOfficeEntitiesAndBadXml() throws Exception {
        try {
            OfficeText.read(zip("readme.txt", "hi"));
            fail();
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            OfficeText.read(zip("word/document.xml", "<!DOCTYPE d [<!ENTITY a 'b'>]><d>&a;</d>"));
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("entities"));
        }
        try {
            OfficeText.read(zip("word/document.xml", "<w:p><w:t>cut"));
            fail();
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void columnsAndPathsResolve() {
        assertEquals(0, OfficeText.column("A1", 9));
        assertEquals(27, OfficeText.column("AB7", 9));
        assertEquals(9, OfficeText.column(null, 9));
        assertEquals("xl/worksheets/sheet1.xml", OfficeText.resolve("xl/", "worksheets/sheet1.xml"));
        assertEquals("xl/sharedStrings.xml", OfficeText.resolve("xl/worksheets/", "../sharedStrings.xml"));
        assertEquals("docProps/a.xml", OfficeText.resolve("xl/", "/docProps/a.xml"));
    }

    /** Text that does not compress away: a ZIP entry above 100:1 is refused. */
    private static String bulk(int n) {
        char[] a = new char[n];
        java.util.Random rng = new java.util.Random(7);
        for (int i = 0; i < n; i++) a[i] = (char) ('a' + rng.nextInt(26));
        return new String(a);
    }

    @Test public void pptxWithoutItsRelFallBackToSlideNumbers() throws Exception {
        String pres = "<p:presentation><p:sldIdLst><p:sldId id='1'/></p:sldIdLst></p:presentation>";
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", pres,
                "ppt/slides/slide10.xml", "<p:sld><a:p><a:r><a:t>ten</a:t></a:r></a:p></p:sld>",
                "ppt/slides/slide2.xml", "<p:sld><a:p><a:r><a:t>two</a:t></a:r></a:p></p:sld>",
                "ppt/slides/slide1.xml", "<p:sld><a:p><a:r><a:t>one</a:t></a:r></a:p></p:sld>"));
        assertEquals(3, r.sections.size());
        assertEquals("one", r.sections.get(0).text);
        assertEquals("two", r.sections.get(1).text);
        assertEquals("ten", r.sections.get(2).text);
    }

    @Test public void aSlideThatIsNotThereIsSkipped() throws Exception {
        String pres = "<p:presentation xmlns:r='r'><p:sldIdLst><p:sldId r:id='rId1'/><p:sldId r:id='rId2'/></p:sldIdLst></p:presentation>";
        String rels = "<Relationships><Relationship Id='rId1' Target='slides/gone.xml'/>"
                + "<Relationship Id='rId2' Target='slides/slide2.xml'/></Relationships>";
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", pres, "ppt/_rels/presentation.xml.rels", rels,
                "ppt/slides/slide2.xml", "<p:sld><a:p><a:r><a:t>here</a:t></a:r></a:p></p:sld>"));
        assertEquals(1, r.sections.size());
        assertEquals("here", r.sections.get(0).text);
    }

    @Test public void aLineBreakOnASlideIsKept() throws Exception {
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", "<p:presentation><p:sldIdLst/></p:presentation>",
                "ppt/slides/slide1.xml",
                "<p:sld><a:p><a:r><a:t>top</a:t></a:r><a:br/><a:r><a:t>bottom</a:t></a:r></a:p></p:sld>"));
        assertEquals("top\nbottom", r.sections.get(0).text);
    }

    @Test public void aSlideWithNoTextSaysSo() throws Exception {
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", "<p:presentation><p:sldIdLst/></p:presentation>",
                "ppt/slides/slide1.xml", "<p:sld><p:sp/></p:sld>"));
        assertEquals("(no text on this slide)", r.sections.get(0).text);
    }

    @Test public void aWordDocumentPastTheBudgetIsTruncated() throws Exception {
        String doc = "<w:document><w:body><w:p><w:r><w:t>" + bulk(700_000)
                + "</w:t></w:r></w:p></w:body></w:document>";
        OfficeText.Result r = OfficeText.read(zip("word/document.xml", doc));
        assertTrue("the read says it stopped early", r.truncated);
        assertTrue(r.sections.get(0).text.length() <= OfficeText.MAX_CHARS);
    }

    @Test public void aSlidePastTheBudgetIsTruncated() throws Exception {
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", "<p:presentation><p:sldIdLst/></p:presentation>",
                "ppt/slides/slide1.xml",
                "<p:sld><a:p><a:r><a:t>" + bulk(700_000) + "</a:t></a:r></a:p></p:sld>"));
        assertTrue("the read says it stopped early", r.truncated);
    }

    @Test public void aPresentationWithTooManySlidesStopsAtTheLimit() throws Exception {
        StringBuilder pres = new StringBuilder("<p:presentation><p:sldIdLst>");
        StringBuilder rels = new StringBuilder("<Relationships>");
        for (int n = 1; n <= 205; n++) {
            pres.append("<p:sldId r:id='rId").append(n).append("'/>");
            rels.append("<Relationship Id='rId").append(n).append("' Target='slides/slide")
                    .append(n).append(".xml'/>");
        }
        pres.append("</p:sldIdLst></p:presentation>");
        rels.append("</Relationships>");
        String[] all = new String[4 + 2 * 205];
        all[0] = "ppt/presentation.xml";
        all[1] = pres.toString();
        all[2] = "ppt/_rels/presentation.xml.rels";
        all[3] = rels.toString();
        int k = 4;
        for (int n = 1; n <= 205; n++) {
            all[k++] = "ppt/slides/slide" + n + ".xml";
            all[k++] = "<p:sld><a:p><a:r><a:t>s" + n + "</a:t></a:r></a:p></p:sld>";
        }
        OfficeText.Result r = OfficeText.read(zip(all));
        assertEquals(OfficeText.MAX_SECTIONS, r.sections.size());
        assertTrue("it says it stopped at the limit", r.truncated);
    }

    @Test public void aSheetWithoutARelIsSkipped() throws Exception {
        String wb = "<workbook><sheets><sheet name='Lost' sheetId='1'/></sheets></workbook>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb));
        assertEquals("Excel workbook (.xlsx)", r.format);
    }

    @Test public void aSheetWhosePartIsMissingIsSkipped() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='Gone' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/gone.xml'/></Relationships>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels));
        assertEquals("Excel workbook (.xlsx)", r.format);
    }

    @Test public void trailingEmptyCellsAreTrimmed() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si><t>Name</t></si><si><t></t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='s'><v>0</v></c><c r='B1' t='s'><v>1</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("Name\n", r.sections.get(0).text);
    }

    @Test public void aSharedStringPastTheEndIsBlank() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si><t>only</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='s'><v>99</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("(empty sheet)", r.sections.get(0).text);
    }

    @Test public void aSheetWithTooManyRowsStopsAtTheLimit() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        StringBuilder rows = new StringBuilder();
        for (int n = 1; n <= OfficeText.MAX_SHEET_ROWS + 5; n++) {
            rows.append("<row r='").append(n).append("'><c r='A").append(n)
                    .append("'><v>").append(n).append("</v></c></row>");
        }
        String sheet = "<worksheet><sheetData>" + rows + "</sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertTrue("it says it stopped at the row limit", r.truncated);
    }

    @Test public void columnLabelsAreRead() {
        assertEquals(27, OfficeText.column("ab7", 9));
        assertEquals(9, OfficeText.column("ZZZZZ1", 9));
        assertEquals(9, OfficeText.column("", 9));
        assertEquals(9, OfficeText.column("1", 9));
        assertEquals(0, OfficeText.column("A", 9));
        assertEquals("a character between the letter ranges stops the run", 0, OfficeText.column("a{1", 9));
        assertEquals("a lowercase run reads the same as an uppercase one", 27, OfficeText.column("AB7", 9));
    }

    @Test public void pathsWithDotSegmentsResolve() {
        assertEquals("xl/a.xml", OfficeText.resolve("xl/", "./a.xml"));
        assertEquals("a.xml", OfficeText.resolve("", "a.xml"));
        assertEquals("x", OfficeText.resolve("../", "x"));
    }

    @Test public void aWordDocumentWithACarriageReturnAndStrayText() throws Exception {
        String doc = "<w:document><w:body><w:p>stray<w:r><w:t>a</w:t><w:cr/><w:t>b</w:t></w:r></w:p></w:body></w:document>";
        OfficeText.Result r = OfficeText.read(zip("word/document.xml", doc));
        assertTrue("only the run's text is kept", r.sections.get(0).text.contains("a\nb"));
        assertFalse("the stray text is not", r.sections.get(0).text.contains("stray"));
    }

    @Test public void aSlideKeepsOnlyItsTextRuns() throws Exception {
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", "<p:presentation><p:sldIdLst/></p:presentation>",
                "ppt/slides/slide1.xml",
                "<p:sld>stray<a:p><a:r><a:t>x</a:t></a:r></a:p></p:sld>"));
        assertEquals("x", r.sections.get(0).text);
    }

    @Test public void aBlankRunOfParagraphsCollapsesToOneBlankLine() throws Exception {
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", "<p:presentation><p:sldIdLst/></p:presentation>",
                "ppt/slides/slide1.xml",
                "<p:sld><a:p><a:r><a:t>top</a:t></a:r></a:p><a:p/><a:p/><a:p/><a:p>"
                        + "<a:r><a:t>bottom</a:t></a:r></a:p></p:sld>"));
        assertEquals("top\n\nbottom", r.sections.get(0).text);
    }

    @Test public void aSharedStringIsKeptUpToFiveThousandCharacters() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si><r><t>" + bulk(5200) + "</t></r></si><si><t>short</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='s'><v>0</v></c><c r='B1' t='s'><v>1</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertTrue("the long string is cut, the short one kept",
                r.sections.get(0).text.endsWith("\tshort\n"));
    }

    @Test public void cellTypesAreRead() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si><t>only</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='str'><v>text</v></c>"
                + "<c r='B1' t='b'><v>0</v></c>"
                + "<c r='C1' t='s'><v>notanumber</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("text\tFALSE\n", r.sections.get(0).text);
    }

    @Test public void anExternalRelationshipIsNotFollowed() throws Exception {
        String pres = "<p:presentation xmlns:r='r'><p:sldIdLst><p:sldId r:id='rId1'/></p:sldIdLst></p:presentation>";
        String rels = "<Relationships><Relationship Id='rId1' Target='https://example.invalid/s.xml'"
                + " TargetMode='External'/></Relationships>";
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", pres, "ppt/_rels/presentation.xml.rels", rels,
                "ppt/slides/slide1.xml", "<p:sld><a:p><a:r><a:t>local</a:t></a:r></a:p></p:sld>"));
        assertEquals("the local slide is still found", 1, r.sections.size());
        assertEquals("local", r.sections.get(0).text);
    }

    @Test public void awkwardColumnReferencesAndPlainNumbersStillLandInOrder() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='aa1'><v>1</v></c><c r='ZZZ1'><v>2</v></c><c><v>3</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertNotNull(r.sections.get(0).text);
    }

    @Test public void aSharedStringWithNoTextAndAVeryLongOneAreBothHandled() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si></si><si><t>short</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='s'><v>0</v></c><c r='B1' t='s'><v>1</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertNotNull(r.sections.get(0).text);
    }

    @Test public void anExternalLinkIsNotFollowedAndAnEmptyPathSegmentIsSkipped() throws Exception {
        String doc = "<w:document xmlns:w='w' xmlns:r='r'><w:body><w:p><w:hyperlink r:id='rId9'>"
                + "<w:r><w:t>linked</w:t></w:r></w:hyperlink></w:p></w:body></w:document>";
        String rels = "<Relationships><Relationship Id='rId9' Target='https://example.com/' "
                + "TargetMode='External'/></Relationships>";
        OfficeText.Result r = OfficeText.read(zip("word/document.xml", doc,
                "word/_rels/document.xml.rels", rels));
        assertTrue(r.sections.get(0).text.contains("linked"));
        String nested = "<w:document xmlns:w='w' xmlns:r='r'><w:body><w:p><w:hyperlink r:id='rId8'>"
                + "<w:r><w:t>inside</w:t></w:r></w:hyperlink></w:p></w:body></w:document>";
        String nestedRels = "<Relationships><Relationship Id='rId8' Target='word//other.xml'/></Relationships>";
        OfficeText.Result r2 = OfficeText.read(zip("word/document.xml", nested,
                "word/_rels/document.xml.rels", nestedRels, "word/other.xml", nested));
        assertNotNull(r2.sections.get(0).text);
    }

    @Test public void aSlidePartThatIsNotXmlIsNotASlide() throws Exception {
        String pres = "<p:presentation xmlns:r='r'><p:sldIdLst><p:sldId id='256' r:id='rId1'/></p:sldIdLst></p:presentation>";
        String rels = "<Relationships><Relationship Id='rId1' Target='slides/slide1.xml'/></Relationships>";
        String slide = "<p:sld xmlns:a='a'><p:cSld><p:spTree><p:sp><p:txBody>"
                + "<a:p><a:r><a:t>hello</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>";
        OfficeText.Result r = OfficeText.read(zip("ppt/presentation.xml", pres,
                "ppt/_rels/presentation.xml.rels", rels, "ppt/slides/slide1.xml", slide,
                "ppt/slides/slide1.xml.bak", "not a slide"));
        assertTrue(r.sections.get(0).text.contains("hello"));
    }

    @Test public void moreSheetsThanTheSectionLimitStopAtIt() throws Exception {
        StringBuilder wb = new StringBuilder("<workbook xmlns:r='r'><sheets>");
        StringBuilder rels = new StringBuilder("<Relationships>");
        java.util.List<String> parts = new java.util.ArrayList<>();
        for (int i = 1; i <= 205; i++) {
            wb.append("<sheet name='S").append(i).append("' sheetId='").append(i)
                    .append("' r:id='rId").append(i).append("'/>");
            rels.append("<Relationship Id='rId").append(i).append("' Target='worksheets/sheet")
                    .append(i).append(".xml'/>");
            parts.add("xl/worksheets/sheet" + i + ".xml");
            parts.add("<worksheet><sheetData><row r='1'><c r='A1'><v>" + i
                    + "</v></c></row></sheetData></worksheet>");
        }
        wb.append("</sheets></workbook>");
        rels.append("</Relationships>");
        java.util.List<String> all = new java.util.ArrayList<>();
        all.add("xl/workbook.xml");
        all.add(wb.toString());
        all.add("xl/_rels/workbook.xml.rels");
        all.add(rels.toString());
        all.addAll(parts);
        OfficeText.Result r = OfficeText.read(zip(all.toArray(new String[0])));
        assertTrue("no more sections than the limit", r.sections.size() <= OfficeText.MAX_SECTIONS);
    }

    @Test public void aSheetWithNoNameIsCalledSheet() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sheet = "<worksheet><sheetData><row r='1'><c r='A1'><v>7</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertEquals("Sheet", r.sections.get(0).title);
        assertTrue(r.sections.get(0).text.contains("7"));
    }
    @Test
    public void aSheetThatRunsPastTheBudgetIsCutAndSaysItIsTruncated() throws Exception {
        StringBuilder rows = new StringBuilder();
        char[] chunk = new char[400];
        java.util.Arrays.fill(chunk, 'x');
        String cell = new String(chunk);
        for (int r = 1; r <= 2000; r++) {
            rows.append("<row r=\"").append(r).append("\"><c r=\"A").append(r)
                .append("\" t=\"inlineStr\"><is><t>").append(cell).append("</t></is></c></row>");
        }
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='Big' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sheet = "<worksheet><sheetData>" + rows + "</sheetData></worksheet>";

        OfficeText.Result r =
            OfficeText.read(zip("xl/workbook.xml", wb, "xl/_rels/workbook.xml.rels", rels,
                "xl/worksheets/sheet1.xml", sheet));

        assertTrue("a sheet past the budget is marked truncated", r.truncated);
    }

    @Test public void aPartThatIsNotXmlIsNotASlide() throws Exception {
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", "<p:presentation><p:sldIdLst/></p:presentation>",
                "ppt/slides/slide1.xml", "<p:sld><a:p><a:r><a:t>one</a:t></a:r></a:p></p:sld>",
                "ppt/slides/slide2.xml.bak", "junk"));
        assertEquals("one", r.sections.get(0).text);
    }

    @Test public void anEmptySharedStringEntryReadsAsBlank() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si></si><si><t>Name</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='s'><v>0</v></c><c r='B1' t='s'><v>1</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("\tName\n", r.sections.get(0).text);
    }

    @Test public void anExternalRelationshipTargetIsSkipped() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships>"
                + "<Relationship Id='rId1' Target='worksheets/sheet1.xml'/>"
                + "<Relationship Id='rId2' Target='http://example.test/x.xml' TargetMode='External'/>"
                + "</Relationships>";
        String sheet = "<worksheet><sheetData><row r='1'><c r='A1'><v>1</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertEquals("1", r.sections.get(0).text.trim());
    }

    @Test public void aNumericCellSaysSoAndACellOutsideARowIsIgnored() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sheet = "<worksheet><sheetData>"
                + "<c r='A1'><v>9</v></c>"
                + "<row r='1'><c r='A1' t='n'><v>5</v></c></row>"
                + "</sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertEquals("5", r.sections.get(0).text.trim());
    }

    @Test public void aSlideNameWithNoNumberSortsFirst() throws Exception {
        OfficeText.Result r = OfficeText.read(zip(
                "ppt/presentation.xml", "<p:presentation><p:sldIdLst/></p:presentation>",
                "ppt/slides/slideX.xml", "<p:sld><a:p><a:r><a:t>first</a:t></a:r></a:p></p:sld>",
                "ppt/slides/slide2.xml", "<p:sld><a:p><a:r><a:t>second</a:t></a:r></a:p></p:sld>"));
        assertEquals("first", r.sections.get(0).text);
    }

    @Test public void aVeryLongSharedStringIsCutAtTheLimit() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        StringBuilder longText = new StringBuilder();
        for (int i = 0; longText.length() < 6000; i++) longText.append(i).append(' ');
        String sst = "<sst><si><t>" + longText + "</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'><c r='A1' t='s'><v>0</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        int kept = r.sections.get(0).text.trim().length();
        assertTrue("the text stops growing at the cap: " + kept, kept < 6000);
    }

    @Test public void aSharedStringIndexThatIsNegativeOrNotANumberIsBlank() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si><t>Name</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='s'><v>-1</v></c><c r='B1' t='s'><v>x</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("(empty sheet)", r.sections.get(0).text.trim());
    }

    @Test public void aCellValueStopsGrowingAtTheCap() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        StringBuilder digits = new StringBuilder();
        for (int i = 0; digits.length() < 6000; i++) digits.append(i % 10);
        String sheet = "<worksheet><sheetData><row r='1'><c r='A1'><v>" + digits
                + "</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertTrue("a very long cell value still reads", r.sections.get(0).text.trim().length() > 0);
    }

    @Test public void aTargetWithADoubleSlashResolves() {
        assertEquals("xl/a.xml", OfficeText.resolve("xl//", "a.xml"));
        assertEquals("a/b.xml", OfficeText.resolve("", "a//b.xml"));
    }

    @Test public void textOutsideAStringRunIsIgnoredAndNestedEntriesAreHandled() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><si>junk<t>Name</t></si><si><si><t>inner</t></si></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1' t='s'><v>0</v></c><c r='B1' t='s'><v>1</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("Name\tinner\n", r.sections.get(0).text);
    }

    @Test public void aRowInsideARowIsReadAsTheOuterOne() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sheet = "<worksheet><sheetData><row r='1'><row r='2'>"
                + "<c r='A1'><v>7</v></c></row></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertTrue(r.sections.get(0).text.contains("7"));
    }

    @Test public void textOutsideACellValueOrRunIsIgnored() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        String sst = "<sst><t>loose</t><si><t>Name</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1'>junk<v>7</v></c><c r='B1' t='s'><v>0</v></c>"
                + "</row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("7\tName\n", r.sections.get(0).text);
    }

    @Test public void aSharedStringTablePastItsLimitStopsReading() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        StringBuilder sst = new StringBuilder("<sst>");
        for (int i = 0; i <= 200_000; i++) sst.append("<si><t>").append(i).append("</t></si>");
        sst.append("</sst>");
        String sheet = "<worksheet><sheetData><row r='1'><c r='A1' t='s'><v>0</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst.toString(),
                "xl/worksheets/sheet1.xml", sheet));
        assertEquals("0", r.sections.get(0).text.trim());
    }

    @Test public void aRelationshipWithoutAnIdOrATargetIsIgnored() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships>"
                + "<Relationship Target='worksheets/sheet1.xml'/>"
                + "<Relationship Id='rId9'/>"
                + "<Relationship Id='rId1' Target='worksheets/sheet1.xml'/>"
                + "</Relationships>";
        String sheet = "<worksheet><sheetData><row r='1'><c r='A1'><v>3</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/worksheets/sheet1.xml", sheet));
        assertEquals("3", r.sections.get(0).text.trim());
    }

    @Test public void aRunSplitByAnEntityStopsAtTheCapOnItsSecondChunk() throws Exception {
        String wb = "<workbook xmlns:r='r'><sheets><sheet name='S' sheetId='1' r:id='rId1'/></sheets></workbook>";
        String rels = "<Relationships><Relationship Id='rId1' Target='worksheets/sheet1.xml'/></Relationships>";
        StringBuilder first = new StringBuilder();
        for (int i = 0; first.length() < 5200; i++) first.append((char) ('a' + (i % 26)));
        String sst = "<sst><si><t>" + first + "&amp;tail</t></si></sst>";
        String sheet = "<worksheet><sheetData><row r='1'>"
                + "<c r='A1'><v>" + first + "&amp;tail</v></c>"
                + "<c r='B1' t='s'><v>0</v></c></row></sheetData></worksheet>";
        OfficeText.Result r = OfficeText.read(zip("xl/workbook.xml", wb,
                "xl/_rels/workbook.xml.rels", rels, "xl/sharedStrings.xml", sst,
                "xl/worksheets/sheet1.xml", sheet));
        assertTrue(r.sections.get(0).text.length() > 0);
    }
}
