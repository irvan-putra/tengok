package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayOutputStream;

/**
 * The MIDI reader against real files and against files that are wrong in the
 * ways a download or a half-written export goes wrong: every rejection says
 * what is wrong instead of throwing something the screen cannot explain.
 */
public class MidiFileTest {

    private static byte[] b(int... v) {
        byte[] out = new byte[v.length];
        for (int i = 0; i < v.length; i++) out[i] = (byte) v[i];
        return out;
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    private static byte[] be32(int n) {
        return b((n >>> 24) & 0xFF, (n >>> 16) & 0xFF, (n >>> 8) & 0xFF, n & 0xFF);
    }

    private static byte[] chunk(String id, byte[] body) {
        byte[] tag = new byte[]{(byte) id.charAt(0), (byte) id.charAt(1),
                (byte) id.charAt(2), (byte) id.charAt(3)};
        return cat(tag, be32(body.length), body);
    }

    private static byte[] header(int format, int ntracks, int division) {
        return chunk("MThd", b(0, format, (ntracks >> 8) & 0xFF, ntracks & 0xFF,
                (division >> 8) & 0xFF, division & 0xFF));
    }

    private static byte[] midi(int format, int division, byte[]... trackBodies) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] h = header(format, trackBodies.length, division);
        out.write(h, 0, h.length);
        for (byte[] body : trackBodies) {
            byte[] t = chunk("MTrk", body);
            out.write(t, 0, t.length);
        }
        return out.toByteArray();
    }

    private static String reason(byte[] data) {
        try {
            MidiFile.parse(data);
            fail("that file should have been rejected");
            return "";
        } catch (MidiFile.ParseException e) {
            return e.getMessage();
        }
    }

    @Test public void aFileTooShortToBeMidiIsRejected() {
        assertTrue(reason(new byte[10]).contains("too short"));
    }

    @Test public void aFileWithoutTheHeaderIsRejected() {
        assertTrue(reason(b('M', 'T', 'h', 'e', 0, 0, 0, 6, 0, 0, 0, 1, 1, 0xE0))
                .contains("MThd"));
    }

    @Test public void aHeaderChunkThatIsTooShortIsRejected() {
        byte[] h = cat(b('M', 'T', 'h', 'd'), be32(5), b(0, 0, 0, 1, 1, 0xE0));
        assertTrue(reason(h).contains("too short"));
    }

    @Test public void aHeaderChunkThatIsOddlyLongIsRejected() {
        byte[] h = cat(b('M', 'T', 'h', 'd'), be32(2048), new byte[2042]);
        assertTrue(reason(h).contains("oddly long"));
    }

    @Test public void anUnknownMidiFormatIsRejected() {
        assertTrue(reason(midi(3, 480, b(0, 0xFF, 0x2F, 0))).contains("format 3"));
    }

    @Test public void aFileWithNoTracksIsRejected() {
        assertTrue(reason(header(1, 0, 480)).contains("no tracks"));
    }

    @Test public void aSmpteDivisionWithNoTicksPerFrameIsRejected() {
        assertTrue(reason(midi(1, 0xE700, b(0, 0xFF, 0x2F, 0))).contains("SMPTE"));
    }

    @Test public void aTrackChunkWithoutItsHeaderIsRejected() {
        byte[] file = cat(header(1, 1, 480), chunk("JUNK", b(0, 0xFF, 0x2F, 0)));
        assertTrue(reason(file).contains("no MTrk"));
    }

    @Test public void aTruncatedTrackIsRejected() {
        byte[] file = cat(header(1, 1, 480), b('M', 'T', 'r', 'k'), be32(100), b(0, 0xFF));
        assertTrue(reason(file).contains("truncated"));
    }

    @Test public void aTrackMissingAltogetherIsRejected() {
        byte[] file = cat(header(1, 1, 480), b('M', 'T'));
        assertTrue(reason(file).contains("missing"));
    }

    @Test public void aDataByteWithNothingRunningIsRejected() {
        assertTrue(reason(midi(1, 480, b(0, 0x40, 0x40))).contains("running status"));
    }

    @Test public void aTruncatedMetaEventIsRejected() {
        assertTrue(reason(midi(1, 480, b(0, 0xFF, 0x51, 0x0A))).contains("truncated"));
    }

    @Test public void aTempoEventOfTheWrongLengthIsRejected() {
        assertTrue(reason(midi(1, 480, b(0, 0xFF, 0x51, 0x02, 0x00, 0x00)))
                .contains("bad tempo"));
    }

    @Test public void aMetaEventTheReaderDoesNotKnowIsSkipped() {
        MidiFile m = parse(midi(1, 480, b(0, 0xFF, 0x7F, 0x02, 1, 2, 0, 0xFF, 0x2F, 0)));
        assertEquals(1, m.tracks.size());
    }

    @Test public void aTimeSignatureIsKept() {
        MidiFile m = parse(midi(1, 480,
                b(0, 0xFF, 0x58, 0x04, 3, 3, 24, 8, 0, 0xFF, 0x2F, 0)));
        assertEquals(3, m.timeSigNum);
        assertEquals(8, m.timeSigDen);
    }

    @Test public void aTimeSignatureTooShortToReadIsSkipped() {
        MidiFile m = parse(midi(1, 480, b(0, 0xFF, 0x58, 0x01, 3, 0, 0xFF, 0x2F, 0)));
        assertEquals(4, m.timeSigNum);
    }

    @Test public void aKeySignatureIsNamed() {
        MidiFile m = parse(midi(1, 480,
                b(0, 0xFF, 0x59, 0x02, 2, 0, 0, 0xFF, 0x2F, 0)));
        assertEquals("D major", m.keySig);
        MidiFile minor = parse(midi(1, 480,
                b(0, 0xFF, 0x59, 0x02, 2, 1, 0, 0xFF, 0x2F, 0)));
        assertEquals("D minor", minor.keySig);
    }

    @Test public void aKeySignatureOutOfRangeIsLeftBlank() {
        MidiFile m = parse(midi(1, 480,
                b(0, 0xFF, 0x59, 0x02, 20, 0, 0, 0xFF, 0x2F, 0)));
        assertEquals("", m.keySig);
    }

    @Test public void aKeySignatureTooShortToReadIsSkipped() {
        MidiFile m = parse(midi(1, 480, b(0, 0xFF, 0x59, 0x00, 0, 0xFF, 0x2F, 0)));
        assertEquals("", m.keySig);
    }

    @Test public void aVeryLongTrackNameIsCutTo256Characters() {
        byte[] name = new byte[300];
        java.util.Arrays.fill(name, (byte) 'a');
        byte[] body = cat(b(0, 0xFF, 0x03, 0x82, 0x2C), name, b(0, 0xFF, 0x2F, 0));
        MidiFile m = parse(midi(1, 480, body));
        assertEquals(256, m.tracks.get(0).name.length());
    }

    @Test public void aSysExEventIsSkipped() {
        MidiFile m = parse(midi(1, 480, b(0, 0xF0, 0x03, 1, 2, 3, 0, 0xFF, 0x2F, 0)));
        assertEquals(0, m.notes.size());
    }

    @Test public void aTruncatedSysExEventIsRejected() {
        assertTrue(reason(midi(1, 480, b(0, 0xF0, 0x10, 1, 2))).contains("SysEx"));
    }

    @Test public void controllerProgramAndPressureEventsAreKeptVerbatim() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0xB0, 0x07, 0x64,
                0, 0xC0, 0x05,
                0, 0xD0, 0x40,
                0, 0xA0, 0x40, 0x40,
                0, 0xE0, 0x00, 0x40,
                0, 0xFF, 0x2F, 0)));
        assertEquals(5, m.channelEvents.size());
        assertEquals(0x64, m.channelEvents.get(0).bytes[2] & 0xFF);
        assertTrue(m.tracks.get(0).programs.contains(5));
        assertTrue(m.tracks.get(0).channels[0]);
    }

    @Test public void anEventByteTheReaderDoesNotKnowIsRejected() {
        assertTrue(reason(midi(1, 480, b(0, 0xF1))).contains("unknown event byte"));
    }

    @Test public void aNoteNeverSwitchedOffEndsAtTheTrackEnd() {
        MidiFile m = parse(midi(1, 480, b(0, 0x90, 60, 100, 0x60, 0xFF, 0x2F, 0)));
        assertEquals(1, m.notes.size());
        assertEquals(0x60, m.notes.get(0).endTick);
    }

    @Test public void aNoteOnWithNoVelocityIsANoteOff() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0x90, 60, 100,
                0x60, 0x90, 60, 0,
                0, 0xFF, 0x2F, 0)));
        assertEquals(1, m.notes.size());
        assertEquals(100, m.notes.get(0).velocity);
        assertEquals(0x60, m.notes.get(0).endTick);
    }

    @Test public void aTempoChangeSetsTheClock() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20,
                0, 0x90, 60, 100,
                0x83, 0x60, 0x80, 60, 0,
                0, 0xFF, 0x2F, 0)));
        assertEquals(1, m.notes.size());
        assertEquals(0.5, m.notes.get(0).endSec, 0.001);
    }

    @Test public void aSmpteFileRunsOnItsOwnClock() {
        MidiFile m = parse(midi(1, 0xE728, b(
                0, 0x90, 60, 100,
                0x87, 0x68, 0x80, 60, 0,
                0, 0xFF, 0x2F, 0)));
        assertEquals(1.0, m.notes.get(0).endSec, 0.001);
        assertTrue(m.smpte);
    }

    @Test public void aNoteOffWithNoNoteOnIsIgnored() {
        MidiFile m = parse(midi(1, 480, b(0, 0x80, 60, 0, 0, 0xFF, 0x2F, 0)));
        assertEquals(0, m.notes.size());
    }

    @Test public void aTrackThatJustStopsIsAccepted() {
        MidiFile m = parse(midi(1, 480, b(0, 0x90, 60, 100)));
        assertEquals(1, m.notes.size());
    }

    @Test public void aTrackHeaderThatIsWrongInTheMiddleIsRejected() {
        byte[] file = cat(header(1, 1, 480), b('M', 'T', 'r', 'X'), be32(4),
                b(0, 0xFF, 0x2F, 0));
        assertTrue(reason(file).contains("no MTrk"));
        byte[] second = cat(header(1, 1, 480), b('M', 'X', 'r', 'k'), be32(4),
                b(0, 0xFF, 0x2F, 0));
        assertTrue(reason(second).contains("no MTrk"));
    }

    @Test public void aHeaderWrongAtEitherEndIsRejected() {
        assertTrue(reason(b('M', 'h', 'h', 'd', 0, 0, 0, 6, 0, 0, 0, 1, 1, 0xE0))
                .contains("MThd"));
        assertTrue(reason(b('M', 'T', 'h', 'x', 0, 0, 0, 6, 0, 0, 0, 1, 1, 0xE0))
                .contains("MThd"));
    }

    @Test public void aNegativeKeySignatureIsNamed() {
        MidiFile m = parse(midi(1, 480,
                b(0, 0xFF, 0x59, 0x02, 0xF9, 0, 0, 0xFF, 0x2F, 0)));
        assertEquals("Cb major", m.keySig);
    }

    @Test public void aKeySignatureWithExtraBytesIsReadAndSkipped() {
        MidiFile m = parse(midi(1, 480,
                b(0, 0xFF, 0x59, 0x03, 0, 0, 9, 0, 0xFF, 0x2F, 0)));
        assertEquals("C major", m.keySig);
    }

    @Test public void aRepeatedNoteOffChangesNothing() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0x90, 60, 100,
                0x10, 0x80, 60, 0,
                0x10, 0x80, 60, 0,
                0, 0xFF, 0x2F, 0)));
        assertEquals(1, m.notes.size());
    }

    @Test public void aSecondLowerNoteWidensTheTracksRange() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0x90, 72, 100,
                0x10, 0x80, 72, 0,
                0x10, 0x90, 48, 100,
                0x10, 0x80, 48, 0,
                0, 0xFF, 0x2F, 0)));
        assertEquals(2, m.notes.size());
        assertEquals(48, m.tracks.get(0).minPitch);
        assertEquals(72, m.tracks.get(0).maxPitch);
    }

    @Test public void theSameProgramChosenTwiceIsKeptOnce() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0xC0, 5,
                0, 0xC0, 5,
                0, 0xFF, 0x2F, 0)));
        assertEquals(1, m.tracks.get(0).programs.size());
    }

    @Test public void aTempoChangeAfterTheStartIsKept() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20,
                0x83, 0x60, 0xFF, 0x51, 0x03, 0x03, 0xD0, 0x90,
                0x83, 0x60, 0xFF, 0x2F, 0)));
        assertEquals(2, m.tempos.size());
    }

    @Test public void aNumberThatRunsPastTheEndIsRejected() {
        assertTrue(reason(midi(1, 480, b(0, 0x90, 60))).contains("unexpected end"));
    }

    @Test public void aLengthThatRunsPastTheEndIsRejected() {
        assertTrue(reason(midi(1, 480, b(0, 0xFF, 0x51, 0x82))).contains("unexpected end"));
    }

    @Test public void nothingAtAllIsNotAMidiFile() {
        assertTrue(reason(null).contains("too short"));
    }

    @Test public void bytesAfterTheEndOfTheTrackAreIgnored() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0xFF, 0x2F, 0,
                0, 0x90, 60, 100)));
        assertEquals(0, m.notes.size());
    }

    @Test public void aOneByteKeySignatureIsRead() {
        MidiFile m = parse(midi(1, 480,
                b(0, 0xFF, 0x59, 0x01, 0, 0, 0xFF, 0x2F, 0)));
        assertEquals("C major", m.keySig);
    }

    @Test public void aKeySignatureFarBelowTheRangeIsLeftBlank() {
        MidiFile m = parse(midi(1, 480,
                b(0, 0xFF, 0x59, 0x02, 0xEC, 0, 0, 0xFF, 0x2F, 0)));
        assertEquals("", m.keySig);
    }

    @Test public void twoNotesLeftRingingBothCount() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0x90, 72, 100,
                0x10, 0x90, 48, 100,
                0x10, 0xFF, 0x2F, 0)));
        assertEquals(2, m.notes.size());
        assertEquals(48, m.tracks.get(0).minPitch);
    }

    @Test public void twoTemposAtTheVeryStartBothLand() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20,
                0, 0xFF, 0x51, 0x03, 0x03, 0xD0, 0x90,
                0, 0xFF, 0x2F, 0)));
        assertEquals("the later tempo at the same tick wins", 1, m.tempos.size());
        assertEquals(250000, m.tempos.get(0).usPerQuarter);
    }

    @Test public void aLengthWithTooManyContinuationBytesIsRejected() {
        String why = reason(midi(1, 480, b(0, 0xFF, 0x51, 0xFF, 0xFF, 0xFF, 0xFF, 0x7F)));
        assertFalse("a length that runs past the end is rejected: " + why, why.isEmpty());
    }

    private static MidiFile parse(byte[] data) {
        try {
            return MidiFile.parse(data);
        } catch (MidiFile.ParseException e) {
            throw new AssertionError("that file should have parsed: " + e.getMessage(), e);
        }
    }

    @Test public void theReaderRefusesToRunOffTheEnd() throws Exception {
        MidiFile.Reader r = new MidiFile.Reader(new byte[] {1, 2, 3});
        try {
            r.pushBack();
            fail("there is nothing to push back at the start");
        } catch (IllegalStateException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            r.skip(-1);
            fail("a negative skip is not a skip");
        } catch (MidiFile.ParseException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            r.skip(10);
            fail("the bytes are not there");
        } catch (MidiFile.ParseException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            r.text(10);
            fail("the text is not there");
        } catch (MidiFile.ParseException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            r.subReader(10);
            fail("the sub-reader cannot be longer than the rest");
        } catch (MidiFile.ParseException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test public void aTrackWithMoreEventsThanTheLimitIsRefused() {
        int events = 2_000_001;
        byte[] body = new byte[events * 4];
        for (int i = 0; i < events; i++) {
            int o = i * 4;
            body[o] = 0;              // delta
            body[o + 1] = (byte) 0xFF; // meta
            body[o + 2] = 0x01;       // text
            body[o + 3] = 0;          // no bytes
        }
        String reason = reason(midi(0, 480, body));
        assertNotNull(reason);
        assertTrue(reason, reason.contains("too many") || reason.contains("truncated"));
    }

    @Test public void tooManyEventsAcrossTracksAreRefused() {
        int almost = 1_999_999;
        byte[] big = new byte[almost * 4];
        for (int i = 0; i < almost; i++) {
            int o = i * 4;
            big[o] = 0;
            big[o + 1] = (byte) 0xFF;
            big[o + 2] = 0x01;
            big[o + 3] = 0;
        }
        byte[] small = {0, (byte) 0xFF, 0x01, 0, 0, (byte) 0xFF, 0x01, 0};
        String reason = reason(midi(1, 480, big, small));
        assertNotNull("two tracks that add up past the limit", reason);
        assertTrue(reason, reason.contains("too many") || reason.contains("truncated"));
    }

    @Test public void aHeaderWithTheWrongMagicIsRejected() {
        byte[] d = midi(1, 480, b(0, 0xFF, 0x2F, 0));
        d[1] = 'X';
        assertTrue(reason(d).contains("MThd"));
    }

    @Test public void aTrackWithTheWrongMagicIsRejected() {
        byte[] d = cat(header(1, 1, 480), chunk("MTrX", b(0, 0xFF, 0x2F, 0)));
        assertTrue(reason(d).contains("MTrk"));
    }

    @Test public void aTrackKeepsItsLowestAndHighestPitch() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0x90, 60, 100, 0x60, 0x80, 60, 0,
                0, 0x90, 48, 100, 0x60, 0x80, 48, 0,
                0, 0xFF, 0x2F, 0)));
        assertEquals(48, m.tracks.get(0).minPitch);
        assertEquals(60, m.tracks.get(0).maxPitch);
    }

    @Test public void aSingleTempoAtTheStartAndOneLaterInTheTrack() {
        MidiFile single = parse(midi(1, 480,
                b(0, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20, 0, 0xFF, 0x2F, 0)));
        assertEquals(1, single.tempos.size());
        assertEquals(500000, single.tempos.get(0).usPerQuarter);
        MidiFile later = parse(midi(1, 480,
                b(0, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20,
                  0x60, 0xFF, 0x51, 0x03, 0x03, 0xD0, 0x90,
                  0, 0xFF, 0x2F, 0)));
        assertEquals(2, later.tempos.size());
    }

    @Test public void everyByteOfTheChunkMagicIsChecked() {
        for (int i = 0; i < 4; i++) {
            byte[] d = midi(1, 480, b(0, 0xFF, 0x2F, 0));
            d[i] = 'X';
            assertTrue("header magic byte " + i, reason(d).contains("MThd"));
        }
        byte[] base = midi(1, 480, b(0, 0xFF, 0x2F, 0));
        for (int i = 0; i < 4; i++) {
            byte[] d = base.clone();
            d[14 + i] = 'X';
            assertTrue("track magic byte " + i, reason(d).contains("MTrk"));
        }
    }

    @Test public void notesLeftOpenStillSetTheTracksLowestAndHighestPitch() {
        MidiFile m = parse(midi(1, 480, b(
                0, 0x90, 60, 100,
                0, 0x90, 48, 100,
                0, 0xFF, 0x2F, 0)));
        assertEquals(2, m.notes.size());
        assertEquals(48, m.tracks.get(0).minPitch);
        assertEquals(60, m.tracks.get(0).maxPitch);
    }

    @Test public void notesLeftRingingAreClosedAtTheEndOfTheTrack() throws Exception {
        byte[] body = cat(
                b(0x00, 0x90, 60, 64), b(0x00, 0x90, 64, 64), b(0x00, 0x90, 67, 64),
                b(0x00, 0x90, 62, 64), b(0x00, 0x90, 65, 64), b(0x00, 0x90, 59, 64),
                b(0x00, 0x90, 72, 64), b(0x00, 0x90, 61, 64),
                b(0x60, 0xFF, 0x2F, 0x00));
        MidiFile m = MidiFile.parse(midi(0, 480, body));
        assertEquals("every note-on without a note-off is still a note", 8, m.notes.size());
        assertEquals(59, m.tracks.get(0).minPitch);
        assertEquals(72, m.tracks.get(0).maxPitch);
        for (MidiFile.Note n : m.notes) {
            assertEquals("a note left ringing ends with the track", 96, n.endTick);
        }
    }

    @Test public void aTempoAtTheVeryStartReplacesTheDefaultAndTheLastOneWins() throws Exception {
        byte[] body = cat(
                b(0x00, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20),              // 500000 us at tick 0
                b(0x00, 0xFF, 0x51, 0x03, 0x0F, 0x42, 0x40),              // 1000000 us, also tick 0
                b(0x83, 0x60, 0xFF, 0x51, 0x03, 0x03, 0xD0, 0x90),        // 250000 us at tick 480
                b(0x00, 0xFF, 0x2F, 0x00));
        MidiFile m = MidiFile.parse(midi(0, 480, body));
        assertEquals(2, m.tempos.size());
        assertEquals(0, m.tempos.get(0).tick);
        assertEquals("the later tempo at the same tick is the one that counts",
                1000000, m.tempos.get(0).usPerQuarter);
        assertEquals(480, m.tempos.get(1).tick);
    }
}
