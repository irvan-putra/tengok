package com.vanipy.tengok;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.vanipy.tengok.midi.MidiFile;
import com.vanipy.tengok.midi.MidiPanel;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Hosts the right panel for one file. Detection picks a panel; every panel
 * still fails safe with a readable message and an offer of the hex view.
 */
public class ViewerActivity extends Activity {
    private static final String TAG = "tengok";

    private Source source;
    private Source archiveParent;
    private byte[] archiveBytes;
    private boolean zipBusy;

    private Sniffer.Kind kind;
    private byte[] head;
    private byte[] buffered;
    private LinearLayout root;
    private FrameLayout content;
    private TextView titleView;
    private MidiPanel midiPanel;
    private AudioPanel audioPanel;
    private VideoPanel videoPanel;
    private PdfPanel pdfPanel;
    private ConvertPanel convertPanel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri uri = getIntent().getData();
        String fixturePath = Flags.debug ? getIntent().getStringExtra("fixture_path") : null;
        if (uri == null && fixturePath == null) {
            finish();
            return;
        }
        source = uri != null ? Source.forUri(this, uri) : new Source.FileSource(new File(fixturePath));
        DiagLog.watch(source.name);
        if (uri != null) Recents.record(this, uri, source.name);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF1F2A5C);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10));

        TextView back = new TextView(this);
        back.setText("‹ tengok");
        back.setTextSize(16);
        back.setTextColor(0xFFFFFFFF);
        back.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 12), 0);
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back);

        titleView = new TextView(this);
        titleView.setText(source.name);
        titleView.setTextSize(16);
        titleView.setTextColor(0xFFFFFFFF);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setMaxLines(1);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView details = new TextView(this);
        details.setText("Details");
        details.setTextSize(15);
        details.setTextColor(0xFFFFB300);
        details.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        details.setOnClickListener(v -> showDetails());
        bar.addView(details);

        root.addView(bar);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        render();
    }

    private void render() {
        try {
            if (Flags.debug && getIntent().getBooleanExtra("fail_open_grant", false)) {
                throw new SecurityException("simulated lost grant");
            }
            if (Flags.debug && getIntent().getBooleanExtra("fail_open_provider", false)) {
                throw new FileNotFoundException("No content provider: content://simulated/gone");
            }
            head = source.head(8192);
        } catch (SecurityException e) {
            // The read grant is gone: Android's per-app persisted-grant budget
            // was full when the file was first opened (so nothing persisted),
            // or the provider revoked it. Fail safe, never crash, and point at
            // the only fix - picking the file again. No hex fallback: every
            // further read of this Uri would fail the same way.
            showAccessLost(e);
            return;
        } catch (FileNotFoundException e) {
            // A content:// Uri whose provider Android can no longer resolve
            // (the sharing app was uninstalled, or its provider is invisible
            // to tengok under package visibility) fails here with
            // "No content provider: ..." rather than SecurityException. It is
            // the same situation as a lost grant - a remembered share whose
            // one-time access died with the process - so it gets the same
            // fail-safe: pick the file again, no hex fallback.
            if (e.getMessage() != null && e.getMessage().startsWith("No content provider")) {
                showAccessLost(e);
            } else {
                showError("tengok couldn't open this file", "open", e);
            }
            return;
        } catch (IOException e) {
            showError("tengok couldn't open this file", "open", e);
            return;
        }
        String declared = getIntent().getType();
        kind = Sniffer.sniff(source.name, declared, head);
        DiagLog.log(this, "VIEW kind=" + kind.name().toLowerCase(java.util.Locale.ROOT)
                + " size=" + source.size
                + " declared=" + DiagLog.mime(declared)
                + " scheme=" + (source.uri() == null ? "file" : source.uri().getScheme()));
        showKind(kind);
    }

    private void showKind(Sniffer.Kind k) {
        kind = k;
        releasePlayers();
        if (convertPanel != null) {   // guards a route nothing reaches today: see tools/coverage-exceptions.json
            convertPanel.cancelRunning();
            convertPanel = null;
        }
        content.removeAllViews();
        switch (k) {
            case ZIP:
                showZip();
                break;
            case MIDI:
                showMidi();
                break;
            case IMAGE:
                addWithConvert(ImagePanel.build(this, source, head), k);
                break;
            case AUDIO:
                audioPanel = new AudioPanel();
                addWithConvert(audioPanel.build(this, source), k);
                break;
            case TEXT:
                showText();
                break;
            case VIDEO:
                videoPanel = new VideoPanel();
                addWithConvert(videoPanel.build(this, source), k);
                break;
            case PDF:
                showPdf();
                break;
            case SVG:
                content.addView(SvgPanel.build(this, source));
                break;
            case OFFICE:
                showOffice();
                break;
            case HEX:
            default:
                content.addView(HexPanel.build(this, source));
                break;
        }
    }

    /** Panel on top, Convert card docked below when the kind has targets. */
    private void addWithConvert(android.view.View panelView, Sniffer.Kind k) {
        if (archiveParent != null) { content.addView(panelView); return; }
        convertPanel = new ConvertPanel(this, source, k, head);
        android.view.View card = convertPanel.build();
        if (card == null) {   // build() cannot return null for the kinds that get here; see tools/coverage-exceptions.json
            content.addView(panelView);
            return;
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(panelView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wrap.addView(card);
        content.addView(wrap);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (convertPanel != null) convertPanel.onDestination(requestCode, resultCode, data);
    }

    private void showMidi() {
        byte[] data;
        try {
            data = source.readAll(Source.MAX_BUFFERED_BYTES);
        } catch (IOException e) {
            showError("tengok couldn't read this MIDI file", "read", e);
            return;
        }
        MidiFile midi;
        try {
            midi = MidiFile.parse(data);
        } catch (MidiFile.ParseException e) {
            showError("tengok can't read this MIDI file", "parse", e);
            return;
        }
        buffered = data;
        midiPanel = new MidiPanel(this, source, midi);
        // the panel wraps its own viewer cards in a ScrollView; the root must
        // stay viewport-sized so game mode can fill exactly the screen
        content.addView(midiPanel.view());
    }

    private void showPdf() {
        // A PDF inside a ZIP never reaches here: openZipEntry maps a PDF entry
        // to the byte view, because PdfRenderer needs a seekable file and
        // tengok does not write temporary copies. The check that used to sit
        // here could not be reached, so it is gone rather than tested.
        pdfPanel = new PdfPanel();
        try {
            content.addView(pdfPanel.build(this, source));
        } catch (IOException | RuntimeException e) {
            pdfPanel.release();
            pdfPanel = null;
            showError("tengok can't show this PDF", "pdf", e);
        }
    }

    private void showOffice() {
        android.widget.ProgressBar loading = new android.widget.ProgressBar(this);
        content.addView(loading);
        final Source current = source;
        new Thread(() -> {
            try {
                byte[] data = current.readAll(Source.MAX_BUFFERED_BYTES);
                OfficeText.Result r = OfficeText.read(data);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || kind != Sniffer.Kind.OFFICE || source != current) return;
                    content.removeAllViews();
                    content.addView(OfficePanel.build(this, r,
                            archiveParent == null ? () -> showKind(Sniffer.Kind.ZIP) : null,
                            () -> showKind(Sniffer.Kind.HEX)));
                });
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && kind == Sniffer.Kind.OFFICE && source == current)
                        showError("tengok can't read this Office file", "office", e);
                });
            }
        }, "office-read").start();
    }

    private void showZip() {
        android.widget.ProgressBar loading = new android.widget.ProgressBar(this);
        content.addView(loading);
        new Thread(() -> {
            try {
                byte[] zipData = source.readAll(Source.MAX_BUFFERED_BYTES);
                java.util.List<ZipIndex.Entry> entries = ZipIndex.parse(zipData);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || kind != Sniffer.Kind.ZIP) return;
                    content.removeAllViews();
                    LinearLayout column = Ui.column(this);
                    LinearLayout card = Ui.card(this);
                    card.addView(Ui.line(this, "ZIP contents · " + entries.size() + (entries.size() == 1 ? " entry" : " entries")));
                    card.addView(Ui.muted(this, "Tap a file to view it in memory. Nothing is written to storage or executed. Entry size and checksum are checked before opening."));
                    if (entries.isEmpty()) card.addView(Ui.muted(this, "This ZIP is empty."));
                    for (int entryIndex = 0; entryIndex < entries.size(); entryIndex++) {
                        ZipIndex.Entry entry = entries.get(entryIndex);
                        final int selectedIndex = entryIndex;
                        TextView name = Ui.line(this, entry.name);
                        name.setTypeface(Typeface.MONOSPACE);
                        name.setTextIsSelectable(true);
                        name.setPadding(0, Ui.dp(this, 14), 0, 0);
                        if (!entry.directory) {
                            name.setText("Open: " + entry.name);
                            name.setTextColor(0xFF1F2A9C);
                            name.setMinHeight(Ui.dp(this, 48));
                            name.setTextIsSelectable(false);
                            name.setOnClickListener(v -> openZipEntry(zipData, selectedIndex, entry));
                        }
                        card.addView(name);
                        card.addView(Ui.muted(this, entry.directory ? "Folder" : entry.size + " bytes · packed " + entry.packed + " bytes" + (entry.encrypted ? " · encrypted" : "")));
                    }
                    card.addView(Ui.muted(this, "Limits: 32 MB ZIP, 2,000 entries. Open stored/deflated files up to 16 MB and 100:1 compression. No password opening, ZIP64, split archives or nested ZIP opening. Nothing is saved to storage."));
                    android.widget.Button raw = new android.widget.Button(this);
                    raw.setText("Show raw bytes");
                    raw.setOnClickListener(v -> showKind(Sniffer.Kind.HEX));
                    card.addView(raw);
                    column.addView(card);
                    ScrollView scroll = new ScrollView(this);
                    scroll.addView(column);
                    content.addView(scroll);
                });
            } catch (IOException e) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && kind == Sniffer.Kind.ZIP)
                        showError("tengok couldn't list this ZIP", "zip", e);
                });
            }
        }, "zip-list").start();
    }

    private void openZipEntry(byte[] data, int index, ZipIndex.Entry entry) {
        if (zipBusy) return;
        zipBusy = true;
        new Thread(() -> {
            try {
                byte[] bytes = ZipIndex.open(data, index);
                runOnUiThread(() -> {
                    zipBusy = false;
                    if (isFinishing() || isDestroyed() || kind != Sniffer.Kind.ZIP) return;
                    archiveParent = source;
                    archiveBytes = data;
                    source = new Source.BytesSource(entry.name, bytes);
                    buffered = bytes;
                    titleView.setText(entry.name);
                    try { head = source.head(8192); } catch (IOException impossible) { return; }
                    Sniffer.Kind target = Sniffer.sniff(entry.name, null, head);
                    // Keep at most one expanded file in memory. Nested ZIPs remain inspectable as bytes.
                    showKind(target == Sniffer.Kind.ZIP || target == Sniffer.Kind.VIDEO || target == Sniffer.Kind.PDF ? Sniffer.Kind.HEX : target);
                });
            } catch (IOException e) {
                runOnUiThread(() -> {
                    zipBusy = false;
                    if (!isFinishing() && !isDestroyed()) new AlertDialog.Builder(this)
                            .setTitle("Cannot open ZIP entry").setMessage(e.getMessage())
                            .setPositiveButton("Close", null).show();
                });
            }
        }, "zip-open").start();
    }

    @Override public void onBackPressed() {
        if (archiveParent != null) {
            releasePlayers();
            source = archiveParent; archiveParent = null; archiveBytes = null;
            buffered = null; titleView.setText(source.name);
            try { head = source.head(8192); } catch (IOException ignored) { }
            showKind(Sniffer.Kind.ZIP);
        } else super.onBackPressed();
    }

    private void showText() {
        try {
            TextPanel.Result r = TextPanel.decode(source);
            addWithConvert(TextPanel.build(this, r), Sniffer.Kind.TEXT);
        } catch (IOException e) {
            showError("tengok couldn't read this file", "read", e);
        }
    }

    private void showAccessLost(Exception e) {
        DiagLog.log(this, "ERR view op=open ex=" + e.getClass().getName());
        LinearLayout column = Ui.column(this);
        LinearLayout card = Ui.card(this);
        card.addView(Ui.line(this, "tengok no longer has access to this file"));
        card.addView(Ui.muted(this,
                "Android forgot the read access tengok was granted. "
                + "Pick the file again from the home screen to keep viewing it. "
                + "The file itself is exactly where it was."));
        column.addView(card);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        content.removeAllViews();
        content.addView(scroll);
    }

    private void showError(String headline, String op, Throwable cause) {
        // On-screen the user sees the real message (their own phone, their
        // own file); the shareable log records only the exception class.
        String detail = cause == null ? null : cause.getMessage();   // every caller passes its exception; see tools/coverage-exceptions.json
        DiagLog.log(this, "ERR view op=" + op + " ex="
                + (cause == null ? "unknown" : cause.getClass().getName()));
        LinearLayout column = Ui.column(this);
        LinearLayout card = Ui.card(this);
        card.addView(Ui.line(this, headline));
        card.addView(Ui.muted(this, detail == null ? "" : detail));
        TextView hex = new TextView(this);
        hex.setText("Show as hex instead");
        hex.setTextSize(15);
        hex.setTextColor(0xFF1F2A5C);
        hex.setTypeface(Typeface.DEFAULT_BOLD);
        hex.setPadding(0, Ui.dp(this, 12), 0, 0);
        hex.setOnClickListener(v -> showKind(Sniffer.Kind.HEX));
        card.addView(hex);
        column.addView(card);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        content.removeAllViews();
        content.addView(scroll);
    }

    private void showDetails() {
        StringBuilder sb = new StringBuilder();
        sb.append("Name: ").append(source.name).append('\n');
        sb.append("Size: ").append(Meta.humanSize(source.size)).append('\n');
        sb.append("Shown as: ").append(kind.name().toLowerCase(java.util.Locale.ROOT)).append('\n');
        String declared = archiveParent == null ? getIntent().getType() : null;
        sb.append("Declared type: ").append(declared == null ? "none" : declared).append('\n');
        // The dialog and the background hash both run far from the file parser;
        // any failure here must degrade to a readable note, never a crash.
        Log.i(TAG, "TENGOK-DETAILS-OPEN");
        final AlertDialog dialog;
        try {
            dialog = new AlertDialog.Builder(this)
                    .setTitle("File details")
                    .setMessage(sb + "\nSHA-256: computing…")
                    .setPositiveButton("Close", null)
                    .show();
        } catch (RuntimeException e) {
            Log.e(TAG, "TENGOK-DETAILS-ERR dialog: " + e.getClass().getSimpleName());
            android.widget.Toast.makeText(this, sb.toString(),
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        TextView msg = dialog.findViewById(android.R.id.message);
        if (msg != null) {
            try {
                msg.setTextIsSelectable(true);
            } catch (RuntimeException e) {
                Log.e(TAG, "TENGOK-DETAILS-ERR selectable: " + e.getClass().getSimpleName());
            }
        }
        new Thread(() -> {
            String hash;
            try {
                if (Flags.debug && getIntent().getBooleanExtra("fail_details_hash", false)) {
                    throw new SecurityException("simulated grant failure");
                }
                // Hash the bytes already loaded for viewing when we have them:
                // a second provider read can be refused while MediaPlayer
                // holds the same Uri for playback.
                byte[] b = buffered;
                hash = b != null ? Meta.sha256(b) : Meta.sha256(source);
            } catch (Throwable t) {
                // includes SecurityException from a lapsed content grant; an
                // uncaught throw on this thread would kill the app
                String detail = t.getMessage() == null ? ""
                        : ": " + DiagLog.scrub(t.getMessage());
                if (detail.length() > 140) detail = detail.substring(0, 140);
                hash = "couldn't compute (" + t.getClass().getSimpleName() + detail + ")";
                Log.e(TAG, "TENGOK-DETAILS-ERR hash: " + t.getClass().getSimpleName());
                DiagLog.log(this, "DETAILS-ERR op=hash ex=" + t.getClass().getName());
            }
            String h = hash;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try {
                    if (dialog.isShowing()) {
                        dialog.setMessage(sb + "\nSHA-256:\n" + h);
                        Log.i(TAG, "TENGOK-DETAILS-OK");
                        DiagLog.log(this, h.length() == 64
                                ? "DETAILS-OK"
                                : "DETAILS-OK fallback-shown");
                    }
                } catch (RuntimeException e) {
                    Log.e(TAG, "TENGOK-DETAILS-ERR update: " + e.getClass().getSimpleName());
                }
            });
        }).start();
    }

    private void releasePlayers() {
        if (pdfPanel != null) {
            pdfPanel.release();
            pdfPanel = null;
        }
        if (midiPanel != null) {
            midiPanel.release();
            midiPanel = null;
        }
        if (audioPanel != null) {
            audioPanel.release();
            audioPanel = null;
        }
        if (videoPanel != null) {
            videoPanel.release();
            videoPanel = null;
        }
    }

    @Override
    protected void onDestroy() {
        releasePlayers();
        if (convertPanel != null) {
            convertPanel.cancelRunning();
            convertPanel = null;
        }
        super.onDestroy();
    }
}
