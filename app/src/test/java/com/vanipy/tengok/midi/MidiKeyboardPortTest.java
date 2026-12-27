package com.vanipy.tengok.midi;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiManager;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;
import android.os.Handler;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The keyboard's port path, driven against a mocked MIDI service.
 *
 * The SDK stub jar has no MidiOutputPort constructor, so a JVM test cannot
 * build a real port. Mockito's inline mock maker allocates one without calling
 * a constructor, and answers the calls the real code makes the way a working
 * device would: openOutputPort(0) hands back the port, connect() keeps the
 * receiver the keyboard passes, and close() on either side can be made to fail
 * the way a device that goes away mid-song fails.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MidiKeyboardPortTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    /** A mocked service that hands out one device with one output port. */
    private static final class Service {
        final MidiManager manager = mock(MidiManager.class);
        final MidiDeviceInfo info = mock(MidiDeviceInfo.class);
        final MidiDevice device = mock(MidiDevice.class);
        final MidiOutputPort port = mock(MidiOutputPort.class);
        MidiReceiver connected;

        Service() throws IOException {
            when(info.getOutputPortCount()).thenReturn(1);
            when(manager.getDevices()).thenReturn(new MidiDeviceInfo[] {info});
            when(device.openOutputPort(0)).thenReturn(port);
            doAnswer(inv -> {
                connected = inv.getArgument(0);
                return null;
            }).when(port).connect(any(MidiReceiver.class));
            doAnswer(inv -> {
                MidiManager.OnDeviceOpenedListener l = inv.getArgument(1);
                l.onDeviceOpened(device);
                return null;
            }).when(manager).openDevice(any(MidiDeviceInfo.class),
                    any(MidiManager.OnDeviceOpenedListener.class), any(Handler.class));
        }
    }

    @Test public void aPortIsOpenedConnectedAndItsKeysReachTheListener() throws Exception {
        Service s = new Service();
        List<String> heard = new ArrayList<>();
        MidiKeyboard keyboard = new MidiKeyboard((p, v) -> heard.add(p + "@" + v), s.manager);
        ShadowLog.clear();
        keyboard.open();
        assertNotNull("the port is connected to the keyboard's receiver", s.connected);
        boolean logged = false;
        for (ShadowLog.LogItem item : ShadowLog.getLogsForTag("tengok")) {
            if (item.msg != null && item.msg.startsWith("TENGOK-GAME-MIDI keyboard connected")) logged = true;
        }
        assertTrue("the connect is said in the diagnostic log", logged);
        byte[] bytes = {(byte) 0x90, 60, 100};
        s.connected.onSend(bytes, 0, bytes.length, 0);
        ShadowLooper.idleMainLooper();
        assertEquals(Arrays.asList("60@100"), heard);
        keyboard.close();
        verify(s.port).close();
        verify(s.device).close();
    }

    @Test public void openingTwiceLeavesTheFirstKeyboardInPlace() throws Exception {
        Service s = new Service();
        MidiKeyboard keyboard = new MidiKeyboard((p, v) -> { }, s.manager);
        keyboard.open();
        keyboard.open();
        verify(s.manager, times(1)).openDevice(any(MidiDeviceInfo.class),
                any(MidiManager.OnDeviceOpenedListener.class), any(Handler.class));
        keyboard.close();
    }

    @Test public void aDeviceWithNoOutputPortIsNeverOpened() throws Exception {
        Service s = new Service();
        when(s.info.getOutputPortCount()).thenReturn(0);
        MidiKeyboard keyboard = new MidiKeyboard((p, v) -> { }, s.manager);
        keyboard.open();
        verify(s.manager, never()).openDevice(any(MidiDeviceInfo.class),
                any(MidiManager.OnDeviceOpenedListener.class), any(Handler.class));
        keyboard.close();
    }

    @Test public void aDeviceThatWillNotOpenLeavesNoKeyboard() throws Exception {
        Service s = new Service();
        doAnswer(inv -> {
            MidiManager.OnDeviceOpenedListener l = inv.getArgument(1);
            l.onDeviceOpened(null);
            return null;
        }).when(s.manager).openDevice(any(MidiDeviceInfo.class),
                any(MidiManager.OnDeviceOpenedListener.class), any(Handler.class));
        MidiKeyboard keyboard = new MidiKeyboard((p, v) -> { }, s.manager);
        keyboard.open();
        verify(s.device, never()).openOutputPort(anyInt());
        keyboard.close();
    }

    @Test public void aPortThatWillNotOpenClosesTheDeviceAgain() throws Exception {
        Service s = new Service();
        when(s.device.openOutputPort(0)).thenThrow(new RuntimeException("no port for you"));
        MidiKeyboard keyboard = new MidiKeyboard((p, v) -> { }, s.manager);
        keyboard.open();
        verify(s.device).close();
        keyboard.close();
    }

    @Test public void closingSurvivesAPortAndADeviceThatThrow() throws Exception {
        Service s = new Service();
        MidiKeyboard keyboard = new MidiKeyboard((p, v) -> { }, s.manager);
        keyboard.open();
        doThrow(new IOException("port gone")).when(s.port).close();
        doThrow(new IOException("device gone")).when(s.device).close();
        keyboard.close();
        verify(s.port).close();
        verify(s.device).close();
    }

    @Test public void aByteWithNoStatusBitIsSteppedOverOneAtATime() {
        List<Integer> heard = new ArrayList<>();
        byte[] bytes = {0x40, 0x40, 0x40, (byte) 0x90, 61, 90};
        MidiKeyboard.parse(bytes, 0, bytes.length, (p, v) -> heard.add(p));
        assertEquals("the trailing key still arrives", Arrays.asList(61), heard);
    }

    @Test public void aDeviceThatHandsBackNoPortIsLeftAlone() throws Exception {
        Service s = new Service();
        when(s.device.openOutputPort(0)).thenReturn(null);
        MidiKeyboard keyboard = new MidiKeyboard((p, v) -> { }, s.manager);
        keyboard.open();
        verify(s.port, never()).connect(any(MidiReceiver.class));
        keyboard.close();
    }
}
