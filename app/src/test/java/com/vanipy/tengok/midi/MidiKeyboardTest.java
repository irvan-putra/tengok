package com.vanipy.tengok.midi;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiManager;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;
import android.os.Handler;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/** The real-keyboard input: no MIDI support, no device, a device, and the bytes it sends. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {MidiKeyboardTest.FakeMidi.class, MidiKeyboardTest.FakeDevice.class,
        MidiKeyboardTest.FakePort.class, MidiKeyboardTest.FakeSender.class})
public class MidiKeyboardTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    @Implements(MidiManager.class)
    public static class FakeMidi {
        static MidiDeviceInfo[] devices = new MidiDeviceInfo[0];
        static MidiDevice next;
        static boolean refuse;
        static MidiDeviceInfo asked;

        @Implementation
        protected MidiDeviceInfo[] getDevices() {
            return devices;
        }

        @Implementation
        protected void openDevice(MidiDeviceInfo info, MidiManager.OnDeviceOpenedListener l, Handler h) {
            asked = info;
            l.onDeviceOpened(refuse ? null : next);
        }
    }

    @Implements(MidiDevice.class)
    public static class FakeDevice {
        static MidiOutputPort port;
        static boolean noPort;
        static boolean closed;
        static boolean throwOnClose;

        @Implementation
        protected MidiOutputPort openOutputPort(int id) {
            if (noPort) throw new RuntimeException("the device will not give a port");
            return port;
        }

        @Implementation
        protected void close() {
            if (throwOnClose) throw new RuntimeException("the port went away");
            closed = true;
        }
    }

    /** connect() is declared on MidiSender, so that is where it has to be caught. */
    @Implements(android.media.midi.MidiSender.class)
    public static class FakeSender {
        @Implementation
        protected void connect(MidiReceiver receiver) {
            FakePort.connected = receiver;
        }
    }

    @Implements(MidiOutputPort.class)
    public static class FakePort {
        @Implementation
        protected void onConnect(MidiReceiver receiver) {
            connected = receiver;
        }

        static MidiReceiver connected;
        static boolean closed;
        static boolean throwOnClose;

        @Implementation
        protected void connect(MidiReceiver receiver) {
            connected = receiver;
        }

        @Implementation
        protected void close() {
            if (throwOnClose) throw new RuntimeException("the device went away");
            closed = true;
        }
    }

    private static MidiDeviceInfo info(int outputs) {
        MidiDeviceInfo i = Shadow.newInstanceOf(MidiDeviceInfo.class);
        org.robolectric.util.ReflectionHelpers.setField(i, "mOutputPortCount", outputs);
        org.robolectric.util.ReflectionHelpers.setField(i, "mInputPortCount", 1);
        org.robolectric.util.ReflectionHelpers.setField(i, "mType", MidiDeviceInfo.TYPE_USB);
        return i;
    }

    private MidiKeyboard keyboard(MidiKeyboard.Listener listener) {
        return new MidiKeyboard(listener, Shadow.newInstanceOf(MidiManager.class));
    }

    @After public void reset() {
        FakeMidi.devices = new MidiDeviceInfo[0];
        FakeMidi.next = null;
        FakeMidi.refuse = false;
        FakeMidi.asked = null;
        FakeDevice.port = null;
        FakeDevice.noPort = false;
        FakeDevice.closed = false;
        FakePort.connected = null;
        FakePort.closed = false;
    }

    @Test public void aPhoneWithNoMidiSupportIsSimplyUnavailable() {
        Shadows.shadowOf(ctx.getPackageManager())
                .setSystemFeature(PackageManager.FEATURE_MIDI, false);
        MidiKeyboard keyboard = new MidiKeyboard(ctx, (pitch, velocity) -> { });
        assertFalse(keyboard.available());
        keyboard.open();
        assertNull("nothing was asked of a manager that is not there", FakeMidi.asked);
        keyboard.close();
    }

    @Test public void aPhoneWithMidiButNoKeyboardJustDoesNothing() {
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> { });
        assertTrue(keyboard.available());
        keyboard.open();
        assertNull("no device was opened", FakeMidi.asked);
        keyboard.close();
    }

    @Test public void aDeviceThatWillNotOpenLeavesNoKeyboard() {
        FakeMidi.devices = new MidiDeviceInfo[] {info(1)};
        FakeMidi.refuse = true;
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> { });
        keyboard.open();
        keyboard.close();
    }

    @Test public void aPortThatWillNotOpenIsClosedAgain() {
        FakeMidi.devices = new MidiDeviceInfo[] {info(1)};
        FakeMidi.next = Shadow.newInstanceOf(MidiDevice.class);
        FakeDevice.noPort = true;
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> { });
        keyboard.open();
        assertTrue("the half-open device is closed", FakeDevice.closed);
    }

    @Test public void theKeysArriveAndTheOtherMessagesAreSteppedOver() throws Exception {
        FakeMidi.devices = new MidiDeviceInfo[] {info(1)};
        FakeMidi.next = Shadow.newInstanceOf(MidiDevice.class);
        FakeDevice.port = Shadow.newInstanceOf(MidiOutputPort.class);
        java.util.List<String> heard = new java.util.ArrayList<>();
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> heard.add(pitch + "@" + velocity));
        keyboard.open();
        byte[] bytes = {
                (byte) 0x90, 60, 100,        // key down
                (byte) 0x90, 62, 0,          // key down with no velocity: silent
                (byte) 0x80, 60, 0,          // key up
                (byte) 0xC0, 5,              // program change: one data byte
                (byte) 0xD0, 5,              // channel pressure: one data byte
                (byte) 0xE0, 0, 64,          // pitch bend: two data bytes
                (byte) 0xB0, 7, 100,         // controller: two data bytes
                (byte) 0x90, 64, 127,        // another key down
        };
        MidiKeyboard.parse(bytes, 0, bytes.length, (pitch, velocity) -> heard.add(pitch + "@" + velocity));
        assertEquals(java.util.Arrays.asList("60@100", "64@127"), heard);
        keyboard.close();
    }

    @Test public void anOffsetAndAPartialMessageAreHandled() throws Exception {
        FakeMidi.devices = new MidiDeviceInfo[] {info(1)};
        FakeMidi.next = Shadow.newInstanceOf(MidiDevice.class);
        FakeDevice.port = Shadow.newInstanceOf(MidiOutputPort.class);
        java.util.List<Integer> heard = new java.util.ArrayList<>();
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> heard.add(pitch));
        keyboard.open();
        byte[] bytes = {9, 9, (byte) 0x90, 67, 80, (byte) 0x90, 69};
        MidiKeyboard.parse(bytes, 2, 3, (pitch, velocity) -> heard.add(pitch));  // one whole key down
        MidiKeyboard.parse(bytes, 5, 2, (pitch, velocity) -> heard.add(pitch));  // and one cut short
        assertEquals(java.util.Collections.singletonList(67), heard);
        keyboard.close();
    }

    @Test public void theReceiverHandsAKeyToTheListenerOnTheMainThread() throws Exception {
        final java.util.List<String> heard = new java.util.ArrayList<>();
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> heard.add(pitch + "@" + velocity));
        byte[] bytes = {(byte) 0x90, 60, 100};
        keyboard.receiver().onSend(bytes, 0, bytes.length, 0);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertEquals("60@100", heard.get(0));
    }


    @Test public void closingSurvivesAPortAndADeviceThatThrow() {
        FakeMidi.devices = new MidiDeviceInfo[] {info(1)};
        FakeMidi.refuse = false;
        FakeMidi.next = Shadow.newInstanceOf(MidiDevice.class);
        FakeDevice.noPort = false;
        FakeDevice.port = Shadow.newInstanceOf(MidiOutputPort.class);
        FakePort.connected = null;
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> { });
        keyboard.open();
        FakePort.throwOnClose = true;
        FakeDevice.throwOnClose = true;
        keyboard.close();
        FakePort.throwOnClose = false;
        FakeDevice.throwOnClose = false;
        assertNotNull(keyboard);
    }

    @Test public void aDeviceWithNoOutputPortIsSkipped() {
        FakeMidi.devices = new MidiDeviceInfo[] {info(0)};
        FakeMidi.refuse = false;
        FakeMidi.next = Shadow.newInstanceOf(MidiDevice.class);
        FakePort.connected = null;
        MidiKeyboard keyboard = keyboard((pitch, velocity) -> { });
        keyboard.open();
        assertNull("a device with no output port is not opened", FakePort.connected);
        keyboard.close();
        assertNotNull(keyboard);
    }
}
