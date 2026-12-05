package com.akler.screenremote;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;

/**
 * Runs on the screen (SC228). An accessibility service that listens on a small HTTP server
 * and performs what the phone asks: cursor, taps, scroll, back/home, volume, typing.
 */
public class RemoteService extends AccessibilityService {
    static volatile RemoteService inst;

    private static final float GAIN = 2.4f;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ServerSocket server;
    private volatile boolean running;
    private volatile int fails;
    private volatile long lockUntil;

    private WindowManager wm;
    private CursorView cursor;
    private WindowManager.LayoutParams lp;
    private float cx, cy;
    private float d = 2f;
    private WifiManager.WifiLock wifiLock;

    private final Runnable hideCursor = new Runnable() {
        @Override public void run() { if (cursor != null) cursor.setVisibility(View.INVISIBLE); }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        inst = this;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        d = getResources().getDisplayMetrics().density;
        int[] s = size();
        cx = s[0] / 2f;
        cy = s[1] / 2f;
        try {
            cursor = new CursorView(this, d);
            cursor.setVisibility(View.INVISIBLE);
            lp = new WindowManager.LayoutParams(
                    (int) (36 * d), (int) (48 * d),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = (int) cx;
            lp.y = (int) cy;
            wm.addView(cursor, lp);
        } catch (Exception ignored) { }
        try {
            WifiManager w = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            wifiLock = w.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "screenremote");
            wifiLock.acquire();
        } catch (Exception ignored) { }
        startServer();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    @Override public boolean onUnbind(android.content.Intent intent) {
        shutdown();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        running = false;
        inst = null;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        try { if (cursor != null) wm.removeView(cursor); } catch (Exception ignored) { }
        cursor = null;
        try { if (wifiLock != null && wifiLock.isHeld()) wifiLock.release(); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ http server

    private void startServer() {
        running = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    server = new ServerSocket();
                    server.setReuseAddress(true);
                    server.bind(new InetSocketAddress(Cfg.PORT));
                    while (running) {
                        final Socket s = server.accept();
                        new Thread(new Runnable() {
                            @Override public void run() { handle(s); }
                        }).start();
                    }
                } catch (Exception ignored) { }
            }
        }).start();
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(2000);
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "ISO-8859-1"));
            String line = r.readLine();
            if (line == null) return;
            String h;
            while ((h = r.readLine()) != null && !h.isEmpty()) { /* skip headers */ }
            String[] p = line.split(" ");
            if (p.length < 2) return;
            String target = p[1], path = target, qs = null;
            int qi = target.indexOf('?');
            if (qi >= 0) { path = target.substring(0, qi); qs = target.substring(qi + 1); }
            Map<String, String> q = parse(qs);

            int code = 200;
            String body;
            long now = System.currentTimeMillis();
            if (now < lockUntil) {
                code = 429;
                body = "locked";
            } else if (!Cfg.hostPin(this).equals(q.get("pin"))) {
                if (++fails >= 8) { lockUntil = now + 60000; fails = 0; }
                Thread.sleep(700);
                code = 403;
                body = "pin";
            } else {
                fails = 0;
                body = exec(path, q);
            }
            byte[] b = body.getBytes("UTF-8");
            OutputStream o = s.getOutputStream();
            o.write(("HTTP/1.1 " + code + " X\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: "
                    + b.length + "\r\nConnection: close\r\n\r\n").getBytes("ISO-8859-1"));
            o.write(b);
            o.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    private static Map<String, String> parse(String qs) {
        Map<String, String> m = new HashMap<String, String>();
        if (qs == null) return m;
        for (String kv : qs.split("&")) {
            int i = kv.indexOf('=');
            if (i < 0) continue;
            try {
                m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return m;
    }

    private static float f(String s) {
        try { return Float.parseFloat(s); } catch (Exception e) { return 0f; }
    }

    private String exec(String path, Map<String, String> q) {
        if ("/ping".equals(path)) {
            int[] s = size();
            return "ok " + s[0] + "x" + s[1];
        }
        if ("/move".equals(path)) {
            final float dx = f(q.get("dx")) * GAIN, dy = f(q.get("dy")) * GAIN;
            ui.post(new Runnable() { @Override public void run() { move(dx, dy); } });
            return "ok";
        }
        if ("/do".equals(path)) {
            final String a = q.get("a") == null ? "" : q.get("a");
            ui.post(new Runnable() { @Override public void run() { act(a); } });
            return "ok";
        }
        if ("/text".equals(path)) {
            final String t = q.get("t");
            final boolean del = "1".equals(q.get("del"));
            final boolean enter = "1".equals(q.get("enter"));
            ui.post(new Runnable() { @Override public void run() { type(t, del, enter); } });
            return "ok";
        }
        return "unknown";
    }

    // ------------------------------------------------------------------ actions (main thread)

    private int[] size() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    private void move(float dx, float dy) {
        int[] s = size();
        cx = Math.max(0, Math.min(s[0] - 1, cx + dx));
        cy = Math.max(0, Math.min(s[1] - 1, cy + dy));
        showCursor();
    }

    private void showCursor() {
        if (cursor == null) return;
        lp.x = (int) cx;
        lp.y = (int) cy;
        cursor.setVisibility(View.VISIBLE);
        try { wm.updateViewLayout(cursor, lp); } catch (Exception ignored) { }
        ui.removeCallbacks(hideCursor);
        ui.postDelayed(hideCursor, 6000);
    }

    private void act(String a) {
        float step = 36 * d;
        int[] s = size();
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        switch (a) {
            case "back": performGlobalAction(GLOBAL_ACTION_BACK); break;
            case "home": performGlobalAction(GLOBAL_ACTION_HOME); break;
            case "recents": performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case "notif": performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); break;
            case "quick": performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); break;
            case "lock":
                if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
                break;
            case "volup":
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                break;
            case "voldown":
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                break;
            case "mute":
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
                break;
            case "up": move(0, -step); break;
            case "down": move(0, step); break;
            case "left": move(-step, 0); break;
            case "right": move(step, 0); break;
            case "center": cx = s[0] / 2f; cy = s[1] / 2f; showCursor(); break;
            case "click": showCursor(); tap(cx + 2 * d, cy + 2 * d, 50); break;
            case "long": showCursor(); tap(cx + 2 * d, cy + 2 * d, 700); break;
            case "scrolldown": swipe(0, -s[1] * 0.3f, s); break;
            case "scrollup": swipe(0, s[1] * 0.3f, s); break;
            case "scrollright": swipe(-s[0] * 0.3f, 0, s); break;
            case "scrollleft": swipe(s[0] * 0.3f, 0, s); break;
            default: break;
        }
    }

    private void tap(float x, float y, long dur) {
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x, y + 0.5f);
        gesture(p, dur);
    }

    /** Finger swipe centred on the cursor, moving by (dx, dy). */
    private void swipe(float dx, float dy, int[] s) {
        float x1 = Math.max(20, Math.min(s[0] - 20, cx - dx / 2));
        float y1 = Math.max(20, Math.min(s[1] - 20, cy - dy / 2));
        float x2 = Math.max(20, Math.min(s[0] - 20, x1 + dx));
        float y2 = Math.max(20, Math.min(s[1] - 20, y1 + dy));
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        gesture(p, 280);
    }

    private void gesture(Path p, long dur) {
        try {
            GestureDescription.StrokeDescription sd = new GestureDescription.StrokeDescription(p, 0, dur);
            dispatchGesture(new GestureDescription.Builder().addStroke(sd).build(), null, null);
        } catch (Exception ignored) { }
    }

    private void type(String t, boolean del, boolean enter) {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return;
            AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (f == null) return;
            if (enter) {
                if (Build.VERSION.SDK_INT >= 30) {
                    f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
                }
                return;
            }
            CharSequence cur = f.isShowingHintText() ? "" : f.getText();
            String s = cur == null ? "" : cur.toString();
            if (del) {
                if (s.length() > 0) s = s.substring(0, s.length() - 1);
            } else if (t != null) {
                s = s + t;
            }
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s);
            f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ cursor view

    private static class CursorView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();
        private final float d;

        CursorView(Context c, float d) {
            super(c);
            this.d = d;
            fill.setColor(0xFFFFFFFF);
            fill.setStyle(Paint.Style.FILL);
            line.setColor(0xFF000000);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.5f);
            arrow.moveTo(1, 1);
            arrow.lineTo(1, 36);
            arrow.lineTo(10, 28);
            arrow.lineTo(18, 44);
            arrow.lineTo(24, 41);
            arrow.lineTo(16, 25);
            arrow.lineTo(28, 25);
            arrow.close();
        }

        @Override protected void onDraw(Canvas c) {
            c.scale(d, d);
            c.drawPath(arrow, fill);
            c.drawPath(arrow, line);
        }
    }
}
