package com.vanipy.tengok;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.Uri;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** The stored list: what gets remembered, what gets pruned, and what is refused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RecentsStoreTest {

    private final Context ctx = RuntimeEnvironment.getApplication();

    private String diag() throws Exception {
        File f = new File(ctx.getFilesDir(), "diag.log");
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    @Before public void clear() {
        for (Recents.Entry e : Recents.list(ctx)) Recents.remove(ctx, e.uri);
    }

    @Test public void onlyContentUrisAreRemembered() {
        Recents.record(ctx, null, "nothing");
        Recents.record(ctx, Uri.parse("file:///sdcard/note.txt"), "note.txt");
        assertTrue("neither a null uri nor a plain file path is a recents entry",
                Recents.list(ctx).isEmpty());
    }

    @Test public void aPrunedEntryGoesAndTheRestStay() throws Exception {
        Recents.record(ctx, Uri.parse("content://test.docs/document/a"), "a.txt");
        Recents.record(ctx, Uri.parse("content://test.docs/document/b"), "b.txt");
        assertEquals(2, Recents.list(ctx).size());

        Recents.remove(ctx, "content://test.docs/document/a");
        List<String> names = new ArrayList<>();
        for (Recents.Entry e : Recents.list(ctx)) names.add(e.name);
        assertEquals(1, names.size());
        assertEquals("b.txt", names.get(0));
        assertTrue("the prune is on the diagnostics log: " + diag(),
                diag().contains("RECENTS op=remove n=1"));
    }

    @Test public void anEntryWithNoNameIsStoredAsFile() {
        List<Recents.Entry> in = new ArrayList<>();
        in.add(new Recents.Entry("content://test.docs/document/c", null, 5));
        List<Recents.Entry> out = Recents.decode(Recents.encode(in));
        assertEquals(1, out.size());
        assertEquals("file", out.get(0).name);
    }
}
