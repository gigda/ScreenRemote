package com.akler.screenremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

/** Touchpad: one finger moves the cursor, tap = click, hold = long click, two fingers = scroll, two-finger tap = back. */
class TouchPad extends View {
    interface Listener {
        void onMove(float dx, float dy);
        void onTap();
        void onLong();
        void onScroll(int dir);   // +1 = scroll down, -1 = scroll up
        void onTwoTap();
    }

    private final Listener l;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private final float slop;

    private float lastX, lastY, startX, startY, scrollAcc;
    private long downT;
    private boolean moved, longFired, scrolled;
    private int maxPointers;

    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            if (!moved && maxPointers == 1) {
                longFired = true;
                l.onLong();
            }
        }
    };

    TouchPad(Context c, Listener l) {
        super(c);
        this.l = l;
        d = c.getResources().getDisplayMetrics().density;
        slop = 8 * d;
        bg.setColor(0xFF1E2A38);
        txt.setColor(0xFF7F93A8);
        txt.setTextSize(14 * d);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    @Override protected void onDraw(Canvas c) {
        c.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), 18 * d, 18 * d, bg);
        String[] lines = {"משטח מגע", "הקשה = לחיצה  •  החזקה = לחיצה ארוכה", "שתי אצבעות: גלילה  •  הקשה בשתיים = חזרה"};
        float y = getHeight() / 2f - 20 * d;
        for (String s : lines) {
            c.drawText(s, getWidth() / 2f, y, txt);
            y += 26 * d;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                lastX = startX = e.getX();
                lastY = startY = e.getY();
                downT = System.currentTimeMillis();
                moved = longFired = scrolled = false;
                scrollAcc = 0;
                maxPointers = 1;
                h.postDelayed(longPress, 600);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                maxPointers = Math.max(maxPointers, e.getPointerCount());
                h.removeCallbacks(longPress);
                lastY = avgY(e);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                lastX = e.getX(); lastY = e.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() >= 2) {
                    float y = avgY(e);
                    scrollAcc += y - lastY;
                    lastY = y;
                    while (scrollAcc <= -70) { scrollAcc += 70; scrolled = true; l.onScroll(+1); }
                    while (scrollAcc >= 70) { scrollAcc -= 70; scrolled = true; l.onScroll(-1); }
                } else {
                    float x = e.getX(), y = e.getY();
                    if (Math.abs(x - startX) > slop || Math.abs(y - startY) > slop) {
                        moved = true;
                        h.removeCallbacks(longPress);
                    }
                    if (moved) l.onMove(x - lastX, y - lastY);
                    lastX = x;
                    lastY = y;
                }
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(longPress);
                long dt = System.currentTimeMillis() - downT;
                if (!moved && !longFired && !scrolled && dt < 400) {
                    if (maxPointers == 1) l.onTap();
                    else if (maxPointers == 2) l.onTwoTap();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(longPress);
                return true;
        }
        return super.onTouchEvent(e);
    }

    private float avgY(MotionEvent e) {
        float s = 0;
        for (int i = 0; i < e.getPointerCount(); i++) s += e.getY(i);
        return s / e.getPointerCount();
    }
}
