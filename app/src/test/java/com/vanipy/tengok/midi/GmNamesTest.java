package com.vanipy.tengok.midi;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** General MIDI names: the ranges are closed, and everything outside them says so. */
public class GmNamesTest {

    @Test
    public void theEndsOfTheRangeAreNamed() {
        assertEquals("Acoustic Grand Piano", GmNames.instrument(0));
        assertEquals("Gunshot", GmNames.instrument(127));
        assertEquals("C-1", GmNames.pitch(0));
        assertEquals("G9", GmNames.pitch(127));
    }

    @Test
    public void anythingOutsideTheRangeIsSaidPlainly() {
        assertEquals("Unknown instrument", GmNames.instrument(-1));
        assertEquals("Unknown instrument", GmNames.instrument(128));
        assertEquals("?", GmNames.pitch(-1));
        assertEquals("?", GmNames.pitch(128));
    }
}
