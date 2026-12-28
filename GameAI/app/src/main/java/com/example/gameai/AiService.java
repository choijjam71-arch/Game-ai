package com.example.gameai;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.*;
import android.hardware.HardwareBuffer;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;

/** 화면(48x48 흑백)과 터치를 저장하고, 가장 비슷한 화면의 행동을 따라 한다. */
public class AiService extends AccessibilityService {
    static final int N = 48, MAX = 3000, INTERVAL = 400, THRESHOLD = 30;
    static final int IDLE = 0, RECORD = 1, PLAY = 2;

    static class Sample {
        byte[] img; boolean touch; float x1, y1, x2, y2; long dur;
    }

    final ArrayList<Sample> data = new ArrayList<>();
    final Handler h = new Handler(Looper.getMainLooper());
    WindowManager wm;
    LinearLayout panel;
    TextView status;
    View capture;
    WindowManager.LayoutParams captureLp;
    int mode = IDLE;
    byte[] frame, pending;
    boolean busy;
    float downX, downY;
    long downTime;
    byte[] downFrame;

    final Runnable loop = new Runnable() {
        @Override public void run() {
            if (mode == IDLE) return;
            shoot();
            h.postDelayed(this, INTERVAL);
        }
    };

    @Override protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        load();
        panel = new LinearLayout(this);
        panel.setBackgroundColor(0xCC222222);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setPadding(12, 0, 12, 0);
        panel.addView(status);
        button("녹화", () -> start(RECORD));
        button("AI", () -> start(PLAY));
        button("정지", this::stop);
        button("삭제", () -> { stop(); data.clear(); save(); show(); });
        addPanel();
        show();
    }

    void button(String s, Runnable r) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(v -> r.run());
        panel.addView(b, new LinearLayout.LayoutParams(150, -2));
    }

    void addPanel() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(-2, -2,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        wm.addView(panel, p);
    }

    void show() {
        String m = mode == RECORD ? "녹화중" : mode == PLAY ? "AI" : "대기";
        status.setText(m + " " + data.size());
    }

    void start(int m) {
        stop();
        mode = m;
        frame = pending = null;
        if (m == RECORD) {
            addCapture();
            wm.removeView(panel);
            addPanel();
        }
        show();
        h.post(loop);
    }

    void stop() {
        if (mode == RECORD) save();
        mode = IDLE;
        h.removeCallbacks(loop);
        if (capture != null) { wm.removeView(capture); capture = null; }
        busy = false;
        show();
    }

    void addCapture() {
        capture = new View(this);
        captureLp = new WindowManager.LayoutParams(-1, -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        captureLp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        captureLp.setFitInsetsTypes(0);
        capture.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = e.getRawX(); downY = e.getRawY();
                downTime = e.getEventTime(); downFrame = frame;
                pending = null;
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                Sample s = new Sample();
                s.img = downFrame; s.touch = true;
                s.x1 = Math.max(0, downX); s.y1 = Math.max(0, downY);
                s.x2 = Math.max(0, e.getRawX()); s.y2 = Math.max(0, e.getRawY());
                s.dur = Math.max(30, Math.min(2000, e.getEventTime() - downTime));
                if (s.img != null) add(s);
                forward(s);
            }
            return true;
        });
        wm.addView(capture, captureLp);
    }

    void touchable(boolean on) {
        if (capture == null) return;
        int f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        captureLp.flags = on ? captureLp.flags & ~f : captureLp.flags | f;
        wm.updateViewLayout(capture, captureLp);
    }

    /** 녹화 중에는 받은 터치를 게임에 다시 전달한다. */
    void forward(Sample s) {
        busy = true;
        touchable(false);
        h.postDelayed(() -> gesture(s), 60);
    }

    void gesture(Sample s) {
        if (mode == IDLE) return;
        Path p = new Path();
        p.moveTo(s.x1, s.y1);
        if (s.x1 != s.x2 || s.y1 != s.y2) p.lineTo(s.x2, s.y2);
        GestureDescription g = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, s.dur)).build();
        boolean ok = dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) { done(); }
            @Override public void onCancelled(GestureDescription d) { done(); }
        }, h);
        if (!ok) done();
    }

    void done() { busy = false; touchable(true); }

    void add(Sample s) {
        if (data.size() >= MAX) data.remove(0);
        data.add(s);
        show();
    }

    void shoot() {
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult r) {
                HardwareBuffer hb = r.getHardwareBuffer();
                Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                Bitmap sw = hw.copy(Bitmap.Config.ARGB_8888, false);
                Bitmap small = Bitmap.createScaledBitmap(sw, N, N, true);
                int[] px = new int[N * N];
                small.getPixels(px, 0, N, 0, 0, N, N);
                hb.close();
                byte[] g = new byte[N * N];
                for (int i = 0; i < px.length; i++)
                    g[i] = (byte) ((Color.red(px[i]) * 3 + Color.green(px[i]) * 6 + Color.blue(px[i])) / 10);
                onFrame(g);
            }
            @Override public void onFailure(int code) { }
        });
    }

    void onFrame(byte[] g) {
        frame = g;
        if (mode == RECORD && !busy) {
            // 한 주기 동안 터치가 없었던 화면은 '기다리기'로 학습
            if (pending != null) { Sample s = new Sample(); s.img = pending; add(s); }
            pending = g;
        } else if (mode == PLAY && !busy) {
            Sample best = null;
            int bestD = THRESHOLD * N * N;
            for (Sample s : data) {
                int d = 0;
                for (int i = 0; i < g.length && d < bestD; i++)
                    d += Math.abs((g[i] & 255) - (s.img[i] & 255));
                if (d < bestD) { bestD = d; best = s; }
            }
            if (best != null && best.touch) { busy = true; gesture(best); }
        }
    }

    void save() {
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(openFileOutput("data", MODE_PRIVATE)))) {
            o.writeInt(data.size());
            for (Sample s : data) {
                o.write(s.img); o.writeBoolean(s.touch);
                o.writeFloat(s.x1); o.writeFloat(s.y1); o.writeFloat(s.x2); o.writeFloat(s.y2);
                o.writeLong(s.dur);
            }
        } catch (IOException e) {
            Toast.makeText(this, "저장 실패", Toast.LENGTH_LONG).show();
        }
    }

    void load() {
        data.clear();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(openFileInput("data")))) {
            for (int n = in.readInt(); n > 0; n--) {
                Sample s = new Sample();
                s.img = new byte[N * N]; in.readFully(s.img); s.touch = in.readBoolean();
                s.x1 = in.readFloat(); s.y1 = in.readFloat(); s.x2 = in.readFloat(); s.y2 = in.readFloat();
                s.dur = in.readLong();
                data.add(s);
            }
        } catch (IOException e) { /* 처음 실행 */ }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
}
