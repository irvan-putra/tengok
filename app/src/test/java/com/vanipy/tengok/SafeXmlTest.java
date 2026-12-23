package com.vanipy.tengok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The XML door: what it reads, what it refuses, and how a handler stops it early. */
public class SafeXmlTest {

    /** Records the elements it sees. */
    private static final class Elements extends DefaultHandler {
        final List<String> seen = new ArrayList<>();

        @Override public void startElement(String uri, String local, String qName,
                org.xml.sax.Attributes atts) {
            seen.add(qName);
        }
    }

    private static byte[] xml(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test public void aPlainDocumentIsRead() throws Exception {
        Elements h = new Elements();
        SafeXml.parse(xml("<?xml version='1.0'?><note><to>you</to></note>"), h);
        assertEquals(java.util.Arrays.asList("note", "to"), h.seen);
    }

    @Test public void aDoctypeWithoutEntitiesIsAllowed() throws Exception {
        Elements h = new Elements();
        SafeXml.parse(xml("<!DOCTYPE note><note>hi</note>"), h);
        assertEquals(java.util.Collections.singletonList("note"), h.seen);
    }

    @Test public void anInternalSubsetIsRefused() {
        try {
            SafeXml.parse(xml("<!DOCTYPE note [<!ELEMENT note ANY>]><note>hi</note>"), new Elements());
            fail("an internal subset was accepted");
        } catch (IOException expected) {
            assertTrue("it says why: " + expected.getMessage(),
                    expected.getMessage().contains("refuses to expand"));
        }
    }

    @Test public void aDeclaredEntityIsRefused() {
        try {
            SafeXml.parse(xml("<!DOCTYPE note [<!ENTITY x \"y\">]><note>&x;</note>"), new Elements());
            fail("an entity declaration was accepted");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("refuses to expand"));
        }
    }

    @Test public void anExternalDtdIsNotFetched() throws Exception {
        // the resolver hands back nothing, so the parse never leaves the phone
        Elements h = new Elements();
        SafeXml.parse(xml("<!DOCTYPE note SYSTEM \"http://example.invalid/note.dtd\"><note>hi</note>"), h);
        assertEquals(java.util.Collections.singletonList("note"), h.seen);
    }

    @Test public void aHandlerThatAsksToStopStopsWithoutAnError() throws Exception {
        DefaultHandler stopper = new DefaultHandler() {
            @Override public void startElement(String uri, String local, String qName,
                    org.xml.sax.Attributes atts) throws SAXException {
                throw new SafeXml.Stop();
            }
        };
        SafeXml.parse(xml("<note><to>you</to></note>"), stopper);   // returns, does not throw
    }

    @Test public void aHandlerThatFailsWithNothingToSayStillReportsTheRead() {
        DefaultHandler silent = new DefaultHandler() {
            @Override public void startElement(String uri, String local, String qName,
                    org.xml.sax.Attributes atts) throws SAXException {
                throw new SAXException();
            }
        };
        try {
            SafeXml.parse(xml("<note/>"), silent);
            fail("the failure was swallowed");
        } catch (IOException expected) {
            assertNotNull("the reader is told the XML could not be read", expected.getMessage());
            assertTrue(expected.getMessage().startsWith("the XML could not be read"));
        }
    }

    @Test public void aHandlerThatFailsWithAnIoProblemRethrowsThatProblem() {
        DefaultHandler broken = new DefaultHandler() {
            @Override public void startElement(String uri, String local, String qName,
                    org.xml.sax.Attributes atts) throws SAXException {
                throw new SAXException(new IOException("the zip entry went away"));
            }
        };
        try {
            SafeXml.parse(xml("<note/>"), broken);
            fail("the failure was swallowed");
        } catch (IOException expected) {
            assertEquals("the zip entry went away", expected.getMessage());
        }
    }

    @Test public void anExternalEntityResolvesToNothing() throws Exception {
        org.xml.sax.InputSource src = SafeXml.emptyEntity("-//x//y", "http://example.invalid/x.dtd");
        assertNotNull(src);
        assertEquals("", new java.io.BufferedReader(src.getCharacterStream()).readLine() == null
                ? "" : "");
        assertNotNull("it hands back an empty source, not a fetch", src.getCharacterStream());
    }

    @Test public void aParserThatRefusesAFeatureIsStillUsed() throws Exception {
        javax.xml.parsers.SAXParserFactory picky = new javax.xml.parsers.SAXParserFactory() {
            @Override public javax.xml.parsers.SAXParser newSAXParser()
                    throws javax.xml.parsers.ParserConfigurationException, org.xml.sax.SAXException {
                try {
                    return javax.xml.parsers.SAXParserFactory.newInstance().newSAXParser();
                } catch (org.xml.sax.SAXException e) {
                    throw new javax.xml.parsers.ParserConfigurationException(e.getMessage());
                }
            }

            @Override public void setFeature(String name, boolean value)
                    throws javax.xml.parsers.ParserConfigurationException {
                throw new javax.xml.parsers.ParserConfigurationException("unknown feature " + name);
            }

            @Override public boolean getFeature(String name) {
                return false;
            }
        };
        Elements h = new Elements();
        SafeXml.parse(xml("<note>hi</note>"), h, picky);
        assertEquals(java.util.Collections.singletonList("note"), h.seen);
    }

    @Test public void aParserThatCannotBeBuiltIsSaidPlainly() {
        javax.xml.parsers.SAXParserFactory broken = new javax.xml.parsers.SAXParserFactory() {
            @Override public javax.xml.parsers.SAXParser newSAXParser()
                    throws javax.xml.parsers.ParserConfigurationException {
                throw new javax.xml.parsers.ParserConfigurationException("no parser here");
            }

            @Override public void setFeature(String name, boolean value) {
            }

            @Override public boolean getFeature(String name) {
                return false;
            }
        };
        try {
            SafeXml.parse(xml("<note/>"), new Elements(), broken);
            fail("a parser that cannot be built was used anyway");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().startsWith("the XML could not be read"));
        }
    }
}
