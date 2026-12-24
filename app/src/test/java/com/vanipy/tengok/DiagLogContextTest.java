package com.vanipy.tengok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The log on a real app context: where it lives and how it is cleared. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DiagLogContextTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    @Test public void clearEmptiesTheLogThatAppendWrote() {
        DiagLog.append(DiagLog.file(ctx), "11-22 33:44:55.000 VIEW kind=midi");
        assertTrue("the line is in the log", DiagLog.read(ctx).contains("VIEW kind=midi"));
        DiagLog.clear(ctx);
        assertEquals("and clearing takes it away", "", DiagLog.read(ctx));
        assertFalse("the file is gone with it", DiagLog.file(ctx).exists());
        DiagLog.clear(ctx);          // clearing an empty log is not an error
    }
}
