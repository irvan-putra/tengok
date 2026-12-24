package com.vanipy.tengok.midi;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/**
 * The falling-notes game view. Notes of the player's track drop toward an
 * on-screen keyboard; the player taps the matching key as each note lands
 * (or plays it on a connected MIDI keyboard - same strike path). Velocity
 * shades the notes, timings stay exactly as written, and nothing is
 * quantized: a gently rolled chord arrives rolled.
 *
 * Keys keep a finger-sized default width (KeyWindow.MIN_WHITE_DP). The
 * camera is a CameraPlan computed when the song loads: it zooms out only
 * when every key a passage needs must be visible at once, and it only ever
 * moves sideways inside gaps where no key is pressed or held. A sideways
 * drag on the keys still looks around without striking; the plan blends
 * back afterwards. A press strikes as soon as it is clearly not a drag (a
 * short grace, or release - whichever comes first) and the press time is
 * carried through either way, so judgment and sparks land during a hold,
 * and panning never costs timing. While any finger is down the board is
 * frozen: a held key never moves under its finger.
 */
public final class GameView extends View {
    private static final String TAG = "tengok";
    private static final int[] CHANNEL_COLORS = {
            0xFF3F6FD8, 0xFF3DA35D, 0xFFD8913F, 0xFF9B59D0,
            0xFFD84848, 0xFF3FA8A0, 0xFFC45BA8, 0xFF8A8F3D,
            0xFF6E7FD8, 0xFF4D9E4D, 0xFFB87333, 0xFF7A5CD0,
            0xFFD05858, 0xFF2F9E8E, 0xFFB84FA0, 0xFF999933};
    /** The camera the board is frozen on, as {x, white width}: for tests. */
    float[] frozenCamera() {
        return new float[]{viewportX, planWhiteW};
    }

    /**
     * Brings a frozen camera back onto the plan: snaps when it is already
     * there, glides back when it is not. Split out from updateCamera so both
     * sides can be driven from a test, which is the only way either side gets
     * proved - in a real run the camera lands on one side or the other by
     * timing. Returns true when it snapped.
     */
    boolean settleDivergedCamera(float pvx, float pw, long nowWall) {
        float dvx = Math.abs(pvx - viewportX);
        float dw = Math.abs(pw - planWhiteW);
        if (dvx < 1f && dw < 0.5f) {
            viewportX = pvx;
            planWhiteW = pw;
            camDiverged = false;
            return true;
        }
        camResync = true;
        rsFromVx = viewportX;
        rsFromW = planWhiteW;
        rsStartWallMs = nowWall;
        rsDurMs = Math.max(CameraPlan.GLIDE_MIN_MS, 1.5 * dvx
                / (getWidth() * CameraPlan.GLIDE_PEAK_SCREENS_PER_SEC) * 1000.0);
        return false;
    }

    /** A manual drag holds the board still for this long before the plan resumes. */
    private static final long MANUAL_HOLD_MS = 2500;
    /** A press held this long without turning into a pan strikes in place, so
     *  the judgment and sparks land while the finger is still down. A drag
     *  that passes the pan slop first cancels the pending strike, so a real
     *  look-around drag still never strikes. */
    private static final long STRIKE_GRACE_MS = 90;
    /** While a judged hit's key stays held, fresh sparks re-emit at this pace. */
    private static final long HELD_SPARK_MS = 110;

    public interface StrikeListener {
        /** delayMs is how long ago the finger landed (0 for a MIDI key). */
        void onStrike(int pitch, long delayMs);
    }

    public interface SkipListener {
        void onSkip();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final List<MidiFile.Note> notes = new ArrayList<>();
    private GameScoring scoring;
    private StrikeListener listener;

    private int loPitch = 48;
    private int hiPitch = 72;
    private double nowMs;
    private double gapHintSec = -1;
    private SkipListener skipListener;

    private float viewportX;
    private boolean viewportInit;
    private long manualHoldUntil;
    /** The precomputed camera; built lazily once the view has a width. */
    private CameraPlan cameraPlan;
    /** White-key width currently applied, px; <= 0 until the plan exists. */
    private float planWhiteW = -1f;
    private final float[] camOut = new float[2];
    /** True while the board sits away from the plan (manual drag or a held
     *  finger froze it); the next free tick blends back instead of jumping. */
    private boolean camDiverged;
    private boolean camResync;
    private float rsFromVx, rsFromW;
    // wall-clock: the resync after a manual drag must also progress while
    // wait mode has the song clock frozen, or the camera never comes back
    private long rsStartWallMs;
    private double rsDurMs;
    /** One tracked finger. Every gesture rule (grace strike, wobble
     *  forgiveness, drags pan but never strike) applies per finger, exactly
     *  as it did to the single finger before chords were supported. */
    private final class Finger {
        float downX, downY, lastX, maxDx;
        boolean panning;
        int candidatePitch = -1;
        int pressedPitch = -1;
        boolean struck;
        long downEventMs;
        final Runnable grace = () -> strikeGraceNow(this);
    }
    private final HashMap<Integer, Finger> fingers = new HashMap<>();
    /** Keys under fingers right now: the visible "your tap registered". */
    private final HashSet<Integer> pressedPitches = new HashSet<>();
    /** Judged hit whose key is still held: sparks keep coming until release. */
    private int heldSparkPitch = -1;
    private int heldSparkColor;
    private long lastHeldSparkMs;
    /** Last judged strike, flashed briefly on its key in the grade's color. */
    private int flashPitch = -1;
    private int flashGrade = 0;
    private long flashUntilMs = 0;
    private static final long FLASH_MS = 350;
    /** Judged-hit celebration: a short spark burst just above the hit line,
     *  where the striking finger does not cover it. Only judged hits spark;
     *  a plain registered tap keeps the quiet dim/grey flash, so sparks
     *  always mean "that one scored". */
    private static final long SPARK_MS = 480;
    private static final int SPARK_MAX = 72;
    private static final int SPARKS_PER_HIT = 12;
    /** x, y, vx (px/ms), vy (px/ms), born uptimeMs, color. */
    private final ArrayList<float[]> sparks = new ArrayList<>();
    private final Random sparkRng = new Random();
    private final int touchSlop;
    /** Wall clock for the camera's manual hold and blend back. Package-private
     *  so a test can drive both without waiting in real time; negative means
     *  the real clock. */
    long wallMsOverride = -1;

    private int keysLoggedW = -1;
    private int keysLoggedH = -1;
    private int keysLoggedX = -1;
    private int keysLoggedY = -1;
    private int keysLoggedVx = -1;

    public GameView(Context ctx) {
        super(ctx);
        touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
    }

    public void setSong(MidiFile midi, GameScoring scoring, int track) {
        this.scoring = scoring;
        notes.clear();
        int lo = 127, hi = 0;
        for (int i = 0; i < scoring.total(); i++) {
            MidiFile.Note n = scoring.judgedNote(i);
            notes.add(n);
            if (n.pitch < lo) lo = n.pitch;
            if (n.pitch > hi) hi = n.pitch;
        }
        if (lo > hi) { lo = 60; hi = 72; }
        // pad to whole octaves so the keyboard starts and ends on C
        loPitch = Math.max(0, (lo / 12) * 12 - 12);
        hiPitch = Math.min(127, ((hi / 12) + 2) * 12 - 1);
        viewportInit = false;
        viewportX = 0;
        manualHoldUntil = 0;
        cameraPlan = null;
        planWhiteW = -1f;
        camDiverged = false;
        camResync = false;
        keysLoggedW = -1;
        invalidate();
    }

    /**
     * Forces the next draw to re-emit the key-geometry line even when nothing
     * moved. Debug-log contract: a round's wait can engage with the viewport
     * already centered, and a harness that cleared its logs between rounds
     * would otherwise have no fresh geometry to read.
     */
    public void relogKeys() {
        keysLoggedW = -1;
        invalidate();
    }

    public void setStrikeListener(StrikeListener l) {
        listener = l;
    }

    public void setSkipListener(SkipListener l) {
        skipListener = l;
    }

    /** Seconds until the next note during a long empty stretch; negative hides the hint. */
    public void setGapHint(double sec) {
        gapHintSec = sec;
    }

    public void setNow(double ms) {
        nowMs = ms;
        updateCamera();
        invalidate();
    }

    private KeyWindow keyWindow() {
        float density = getResources().getDisplayMetrics().density;
        if (planWhiteW > 0f) {
            return new KeyWindow(loPitch, hiPitch, getWidth(), density, planWhiteW);
        }
        return new KeyWindow(loPitch, hiPitch, getWidth(), density);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw && cameraPlan != null) {
            // the plan's fit math depends on the viewport width: rebuild
            cameraPlan = null;
            viewportInit = false;
        }
    }

    /** Builds the camera plan once the width is known and snaps onto it. */
    private void ensurePlan() {
        if (cameraPlan != null || scoring == null) return;
        float density = getResources().getDisplayMetrics().density;
        float def = new KeyWindow(loPitch, hiPitch, getWidth(), density).whiteW;
        cameraPlan = new CameraPlan(notes, loPitch, hiPitch, getWidth(), def);
        String stats = "segments=" + cameraPlan.segmentCount()
                + " groups=" + cameraPlan.groupCount()
                + " glides=" + cameraPlan.glideCount()
                + " minWhiteDp=" + (int) (cameraPlan.minWhiteW() / density)
                + " below44dp=" + cameraPlan.framesBelow(KeyWindow.MIN_WHITE_DP * density)
                + " below32dp=" + cameraPlan.framesBelow(32f * density);
        Log.i(TAG, "TENGOK-GAME-CAMERA " + stats);
        com.vanipy.tengok.DiagLog.log(getContext(), "GAME-CAMERA " + stats);
        cameraPlan.valueAt(nowMs, camOut);
        viewportX = camOut[0];
        planWhiteW = camOut[1];
        camDiverged = false;
        camResync = false;
        viewportInit = true;
    }

    /**
     * Applies the precomputed camera. The plan is a pure function of song
     * time, so playing, pausing, scrubbing and wait-mode freezes all just
     * read it. Two things override it: a recent manual drag, and any finger
     * on the board - while a finger is down the board is frozen, so a held
     * key never moves under it. When the board is free again it blends back
     * onto the plan with the same smoothstep a planned glide uses instead
     * of jumping.
     */
    private void updateCamera() {
        if (getWidth() == 0 || scoring == null) return;
        ensurePlan();
        if (wallMs() < manualHoldUntil || !fingers.isEmpty()) {
            camDiverged = true;
            camResync = false;
            return;
        }
        cameraPlan.valueAt(nowMs, camOut);
        float pvx = camOut[0];
        float pw = camOut[1];
        if (camResync) {
            // rsDurMs is a glide length, never below GLIDE_MIN_MS
            double u = Math.min(1.0, (wallMs() - rsStartWallMs) / rsDurMs);
            float e = (float) (u * u * (3.0 - 2.0 * u));
            viewportX = rsFromVx + (pvx - rsFromVx) * e;
            planWhiteW = rsFromW + (pw - rsFromW) * e;
            if (u >= 1.0) {
                camResync = false;
                camDiverged = false;
            }
            return;
        }
        if (camDiverged) {
            settleDivergedCamera(pvx, pw, wallMs());
            return;
        }
        viewportX = pvx;
        planWhiteW = pw;
    }

    private long wallMs() {
        return wallMsOverride >= 0 ? wallMsOverride : SystemClock.uptimeMillis();
    }

    /** Keyboard strip height, always derived from the current laid-out height. */
    private int keyboardH() {
        return (int) (getHeight() * 0.18f);
    }

    /** Horizontal rect of a key, in view coordinates (viewport applied). */
    RectF keyRect(int pitch) {
        KeyWindow kw = keyWindow();
        float top = getHeight() - keyboardH();
        float bottom = KeyWindow.isBlack(pitch) ? top + keyboardH() * 0.6f : getHeight();
        return new RectF(kw.leftPx(pitch) - viewportX, top,
                kw.rightPx(pitch) - viewportX, bottom);
    }

    /** The key at a keyboard-strip point, blacks winning over whites, or -1.
     *  Blacks only own the top part of the strip where they are drawn. */
    private int pitchAt(float x, float y) {
        float blackBottom = getHeight() - keyboardH() + keyboardH() * 0.6f;
        return keyWindow().pitchAt(x + viewportX, y < blackBottom);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec),
                MeasureSpec.getSize(heightMeasureSpec));
    }

    private static int rankColor(String rank) {
        switch (rank) {
            case "SSS":
            case "SS":
            case "S":
                return 0xFFFFB300;
            case "A":
                return 0xFF3F6FD8;
            case "B":
                return 0xFF3DA35D;
            case "C":
                return 0xFF8A90A2;
            default:
                return 0xFFB0B4C0;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        int kb = keyboardH();
        float hitY = h - kb;
        double pxPerSec = (h - kb) / 3.0; // ~3 seconds of lookahead
        if (!viewportInit && w > 0) {
            ensurePlan();
        }

        paint.setColor(0xFFFBFBFE);
        canvas.drawRect(0, 0, w, h, paint);

        // falling notes of the player's track, velocity-shaded like the viewer.
        // Judged state stays visible: struck notes keep sinking into the piano
        // behind the keys, misses fall gray, so scrubbing back along the
        // timeline shows the round as it stands.
        for (int i = 0; i < notes.size(); i++) {
            MidiFile.Note n = notes.get(i);
            // notes only exist once a song with its scoring was set
            int state = scoring.stateOf(i);
            double y1 = hitY - (n.startSec * 1000.0 - nowMs) / 1000.0 * pxPerSec;
            double y0 = hitY - (n.endSec * 1000.0 - nowMs) / 1000.0 * pxPerSec;
            if (y1 < 0 || y0 > hitY) continue;
            RectF kr = keyRect(n.pitch);
            if (kr.right < 0 || kr.left > w) continue;
            if (state == GameScoring.MISS) {
                paint.setColor(0xFF9AA0B0);
                paint.setAlpha(90);
            } else {
                paint.setColor(CHANNEL_COLORS[n.channel & 15]);
                paint.setAlpha(80 + (n.velocity * 175 / 127));
            }
            rect.set(kr.left + 1, (float) Math.max(0, y0), kr.right - 1, (float) Math.min(hitY, y1));
            canvas.drawRoundRect(rect, 6, 6, paint);
        }
        paint.setAlpha(255);

        // hit line
        paint.setColor(0xFF1F2A5C);
        canvas.drawRect(0, hitY - 2, w, hitY, paint);

        // long empty stretch: say what is coming instead of looking broken
        if (gapHintSec > 0) {
            String hint = "next note in " + (long) Math.ceil(gapHintSec) + " s - tap to jump";
            paint.setColor(0xFF8A90A2);
            paint.setTextSize(getResources().getDisplayMetrics().density * 15);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(hint, w / 2.0f, hitY * 0.4f, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        // the live rank, big and quiet, top right of the lane
        if (scoring != null && scoring.judged() > 0) {
            String rank = scoring.rankLive();
            float density = getResources().getDisplayMetrics().density;
            paint.setColor(rankColor(rank));
            paint.setAlpha(70);
            paint.setFakeBoldText(true);
            paint.setTextSize((h - kb) * 0.24f);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(rank, w - 16 * density, (h - kb) * 0.3f, paint);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setFakeBoldText(false);
            paint.setAlpha(255);
        }

        // keyboard: whites, then blacks on top
        KeyWindow kw = keyWindow();
        for (int p = loPitch; p <= hiPitch; p++) {
            if (KeyWindow.isBlack(p)) continue;
            RectF kr = keyRect(p);
            if (kr.right < 0 || kr.left > w) continue;
            paint.setColor(0xFFFFFFFF);
            canvas.drawRect(kr, paint);
            paint.setColor(0xFFB9BECB);
            canvas.drawRect(kr.left, kr.top, kr.left + 1, kr.bottom, paint);
        }
        for (int p = loPitch; p <= hiPitch; p++) {
            if (!KeyWindow.isBlack(p)) continue;
            RectF kr = keyRect(p);
            if (kr.right < 0 || kr.left > w) continue;
            paint.setColor(0xFF22242E);
            canvas.drawRect(kr, paint);
        }

        // input feedback: the key under the finger dims while held; a judged
        // strike flashes its key green (Perfect), amber (Good) or grey
        // (registered, but no pending note there), fading over FLASH_MS.
        long nowUp = SystemClock.uptimeMillis();
        for (int p = loPitch; p <= hiPitch; p++) {
            RectF kr = keyRect(p);
            if (kr.right < 0 || kr.left > w) continue;
            boolean black = KeyWindow.isBlack(p);
            if (pressedPitches.contains(p)) {
                paint.setColor(black ? 0x66FFFFFF : 0x33000000);
                canvas.drawRect(kr, paint);
            }
            if (p == flashPitch && nowUp < flashUntilMs) {
                int base;
                if (flashGrade == GameScoring.PERFECT) base = 0xFF3DA35D;
                else if (flashGrade == GameScoring.GOOD) base = 0xFFFFB300;
                else base = 0xFF8A90A2;
                int a = (int) (110 * (flashUntilMs - nowUp) / (float) FLASH_MS);
                paint.setColor((a << 24) | (base & 0x00FFFFFF));
                canvas.drawRect(kr, paint);
                postInvalidateDelayed(30); // keep the fade animating
            }
        }

        // judged-hit sparks above the hit line; physics integrate on the
        // wall clock so frame rate changes smoothness, never positions.
        if (!sparks.isEmpty()) {
            float d = getResources().getDisplayMetrics().density;
            for (int i = sparks.size() - 1; i >= 0; i--) {
                float[] s = sparks.get(i);
                float age = nowUp - s[4];
                if (age > SPARK_MS) { sparks.remove(i); continue; }
                float t = age / (float) SPARK_MS;
                float x = s[0] + s[2] * age;
                float y = s[1] + s[3] * age + 0.0005f * d * age * age;
                paint.setColor(((int) ((1 - t) * 255) << 24) | ((int) s[5] & 0x00FFFFFF));
                canvas.drawCircle(x, y, (3.4f - 1.4f * t) * d, paint);
            }
            if (!sparks.isEmpty()) postInvalidateDelayed(30);
        }
        // a held judged key keeps a gentle sparkle going until release
        if (heldSparkPitch >= 0) {
            if (!pressedPitches.contains(heldSparkPitch)) {
                heldSparkPitch = -1;
            } else {
                if (nowUp - lastHeldSparkMs >= HELD_SPARK_MS) {
                    lastHeldSparkMs = nowUp;
                    spawnSparks(heldSparkPitch, heldSparkColor, 3);
                }
                postInvalidateDelayed(30);
            }
        }
        // scoring readout lives in the panel text under this view.

        int[] loc = new int[2];
        getLocationOnScreen(loc);
        if (keysDigestChanged(w, h, loc[0], loc[1])) {
            logKeys(w, h, loc[0], loc[1], kw.whiteW);
        }
    }

    /**
     * Whether the key log is stale for this size, screen position and pan.
     * The screen position is passed in rather than read here so the check can
     * be driven from a test, where a view never moves on screen.
     */
    boolean keysDigestChanged(int w, int h, int locX, int locY) {
        return w > 0 && (w != keysLoggedW || h != keysLoggedH
                || locX != keysLoggedX || locY != keysLoggedY
                || (int) viewportX != keysLoggedVx);
    }

    /** Writes the key log for this size, screen position, pan and key width. */
    void logKeys(int w, int h, int locX, int locY, float whiteW) {
        keysLoggedW = w;
        keysLoggedH = h;
        keysLoggedX = locX;
        keysLoggedY = locY;
        keysLoggedVx = (int) viewportX;
        StringBuilder sb = new StringBuilder("TENGOK-GAME-KEYS");
        for (int p = loPitch; p <= hiPitch; p++) {
            RectF kr = keyRect(p);
            sb.append(' ').append(p).append(':')
                    .append((int) (locX + kr.left)).append(',')
                    .append((int) (locX + kr.right)).append(',')
                    .append((int) (locY + (kr.top + kr.bottom) / 2));
        }
        sb.append(" | w=").append(w).append(" h=").append(h)
                .append(" loc=").append(locX).append(',').append(locY)
                .append(" kb=").append(keyboardH())
                .append(" lo=").append(loPitch).append(" hi=").append(hiPitch)
                .append(" vx=").append((int) viewportX)
                .append(" kwd=").append((int) (whiteW
                        / getResources().getDisplayMetrics().density));
        Log.i(TAG, sb.toString());
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                float x = e.getX(idx);
                float y = e.getY(idx);
                Finger f = new Finger();
                f.downX = f.lastX = x;
                f.downY = y;
                f.downEventMs = e.getEventTime();
                fingers.put(e.getPointerId(idx), f);
                if (y < getHeight() - keyboardH()) {
                    // the lane itself: only meaningful while a skip is on offer
                    // this block only runs for ACTION_DOWN
                    if (gapHintSec > 0 && skipListener != null) {
                        skipListener.onSkip();
                    }
                } else {
                    f.candidatePitch = pitchAt(x, y);
                    if (f.candidatePitch >= 0) {
                        f.pressedPitch = f.candidatePitch; // immediate "registered"
                        pressedPitches.add(f.pressedPitch);
                        postDelayed(f.grace, STRIKE_GRACE_MS);
                        invalidate();
                    }
                    // A real finger rolls a little vertically during a tap. Do
                    // not let a scrolling parent steal the stream mid-tap and
                    // turn it into a CANCEL - the keyboard owns this touch.
                    android.view.ViewParent parent = getParent();
                    if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < e.getPointerCount(); i++) {
                    Finger f = fingers.get(e.getPointerId(i));
                    if (f == null) continue;
                    float x = e.getX(i);
                    float y = e.getY(i);
                    if (Math.abs(y - f.downY) > touchSlop * 3) {
                        f.candidatePitch = -1; // a deliberate vertical drag is not a tap
                        if (f.pressedPitch >= 0) { releasePressed(f); invalidate(); }
                    }
                    KeyWindow kw = keyWindow();
                    if (kw.maxViewport() <= 0) continue;
                    f.maxDx = Math.max(f.maxDx, Math.abs(x - f.downX));
                    if (!f.panning && f.maxDx > touchSlop) {
                        f.panning = true; // a drag pans; the candidate survives small wobble
                        removeCallbacks(f.grace); // but a real drag never strikes
                    }
                    if (f.panning) {
                        viewportX = kw.clampViewport(viewportX - (x - f.lastX));
                        f.lastX = x;
                        manualHoldUntil = wallMs() + MANUAL_HOLD_MS;
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                // one finger of several lifts: judge only that finger's tap
                Finger f = fingers.remove(e.getPointerId(e.getActionIndex()));
                if (f != null) finishFinger(f, e.getEventTime());
                return true;
            }
            case MotionEvent.ACTION_UP: {
                // A real tap wobbles. Forgive a quick gesture whose finger
                // never strayed far: still the strike the user meant. A true
                // look-around drag (sustained displacement) never strikes.
                Finger f = fingers.remove(e.getPointerId(e.getActionIndex()));
                if (f != null) finishFinger(f, e.getEventTime());
                // the stream is over; nothing may linger
                for (Finger rest : fingers.values()) {
                    removeCallbacks(rest.grace);
                    releasePressed(rest);
                }
                fingers.clear();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                for (Finger rest : fingers.values()) removeCallbacks(rest.grace);
                fingers.clear();
                pressedPitches.clear();
                heldSparkPitch = -1;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    /** Stop showing a finger's key as held, unless another finger holds it. */
    private void releasePressed(Finger f) {
        if (f.pressedPitch < 0) return;
        int p = f.pressedPitch;
        f.pressedPitch = -1;
        for (Finger g : fingers.values()) if (g.pressedPitch == p) return;
        pressedPitches.remove(p);
    }

    /** A finger lifted: the same forgiving tap judgment as ever, per finger. */
    private void finishFinger(Finger f, long eventMs) {
        removeCallbacks(f.grace);
        if (!f.struck && f.candidatePitch >= 0
                && (!f.panning || (f.maxDx < touchSlop * 2.5f
                        && eventMs - f.downEventMs < 300))) {
            strike(f.candidatePitch, eventMs - f.downEventMs);
        }
        releasePressed(f);
        invalidate();
    }

    /** The controller judged    /** The controller judged a strike: flash the key in the grade's color.
     *  grade PENDING means the tap registered but matched no pending note. */
    public void showStrikeGrade(int pitch, int grade) {
        flashPitch = pitch;
        flashGrade = grade;
        flashUntilMs = SystemClock.uptimeMillis() + FLASH_MS;
        if (grade == GameScoring.PERFECT || grade == GameScoring.GOOD) {
            int color = grade == GameScoring.PERFECT ? 0xFFFFD84D : 0xFF9BE15D;
            spawnSparks(pitch, color, SPARKS_PER_HIT);
            if (pressedPitches.contains(pitch)) {
                // still held: keep sparkling until the finger lifts
                heldSparkPitch = pitch;
                heldSparkColor = color;
                lastHeldSparkMs = SystemClock.uptimeMillis();
                postInvalidateDelayed(30);
            }
        }
        invalidate();
    }

    private void spawnSparks(int pitch, int color, int count) {
        RectF kr = keyRect(pitch);
        float d = getResources().getDisplayMetrics().density;
        long born = SystemClock.uptimeMillis();
        for (int i = 0; i < count; i++) {
            // a tight column at the border between the falling notes and the
            // piano: inside the struck key's width, just above its top
            float x = kr.left + kr.width() * (0.25f + sparkRng.nextFloat() * 0.5f);
            float y = kr.top - 2 * d;
            float vx = (sparkRng.nextFloat() - 0.5f) * 0.04f * d;
            float vy = -(0.06f + sparkRng.nextFloat() * 0.10f) * d;
            sparks.add(new float[]{x, y, vx, vy, born, color});
        }
        while (sparks.size() > SPARK_MAX) sparks.remove(0);
        postInvalidateDelayed(30);
    }

    /** Grace elapsed with the finger still down and no pan: strike now, so a
     *  held key judges and sparks during the hold, not only at release. */
    private void strikeGraceNow(Finger f) {
        // the grace is cancelled when a pan starts, so a finger that pans never
        // gets here; a finger whose tap a vertical drag cancelled does
        if (f.candidatePitch < 0) return;
        f.struck = true;
        strike(f.candidatePitch, SystemClock.uptimeMillis() - f.downEventMs);
    }

    private void strike(int pitch, long delayMs) {
        Log.i(TAG, "TENGOK-GAME-TAP pitch=" + pitch);
        if (listener != null) listener.onStrike(pitch, delayMs);
    }

    /** DEBUG-ONLY test seam: synthesize a two-finger chord as MotionEvents
     *  through dispatchTouchEvent - both keys down together, the second
     *  finger lifting first. This is a synthetic dispatch, not real
     *  hardware input; it exists because the CI emulator image accepts no
     *  kernel-level multitouch injection. No-op in release builds. */
    public void debugInjectChord(int pitchA, int pitchB) {
        if (!com.vanipy.tengok.Flags.debug) return;
        if (pitchA < 0 || pitchB < 0 || pitchA == pitchB) return;
        RectF ra = keyRect(pitchA), rb = keyRect(pitchB);
        if (ra.right < 0 || ra.left > getWidth() || rb.right < 0 || rb.left > getWidth()) {
            Log.w(TAG, "TENGOK-GAME-CHORD-INJECT skipped, key offscreen a=" + pitchA + " b=" + pitchB);
            return;
        }
        final float ax = ra.centerX(), ay = ra.centerY();
        final float bx = rb.centerX(), by = rb.centerY();
        final long t0 = SystemClock.uptimeMillis();
        debugChordEvent(MotionEvent.ACTION_DOWN, t0, 1, ax, ay, 0, 0);
        postDelayed(new Runnable() { public void run() { debugChordEvent(
                MotionEvent.ACTION_POINTER_DOWN
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                t0, 2, ax, ay, bx, by); } }, 150);
        postDelayed(new Runnable() { public void run() { debugChordEvent(
                MotionEvent.ACTION_POINTER_UP
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                t0, 2, ax, ay, bx, by); } }, 650);
        postDelayed(new Runnable() { public void run() { debugChordEvent(
                MotionEvent.ACTION_UP, t0, 1, ax, ay, 0, 0); } }, 1850);
        Log.i(TAG, "TENGOK-GAME-CHORD-INJECT a=" + pitchA + " b=" + pitchB
                + " (synthetic dispatch, not real hardware)");
    }

    private void debugChordEvent(int action, long downTime, int count,
                                 float x1, float y1, float x2, float y2) {
        MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] pc = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            pp[i] = new MotionEvent.PointerProperties();
            pp[i].id = i;
            pp[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            pc[i] = new MotionEvent.PointerCoords();
            pc[i].x = i == 0 ? x1 : x2;
            pc[i].y = i == 0 ? y1 : y2;
            pc[i].pressure = 1f;
            pc[i].size = 1f;
        }
        MotionEvent ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(),
                action, count, pp, pc, 0, 0, 1f, 1f, 0, 0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
        dispatchTouchEvent(ev);
        ev.recycle();
    }
}
