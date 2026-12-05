package com.akler.screenremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URLEncoder;
import java.util.Enumeration;

public class MainActivity extends Activity {
    private static final int BG = 0xFF0F1720;
    private static final int KEY = 0xFF263445;
    private static final int ACCENT = 0xFF1565C0;

    private final Handler h = new Handler(Looper.getMainLooper());
    private float d;
    private TextView status, screenInfo;
    private View remotePanel, screenPanel;
    private EditText textBox;
    private Vibrator vib;

    private float accX, accY;
    private boolean moveInFlight;
    private boolean started;

    // ------------------------------------------------------------------ loops

    private final Runnable mover = new Runnable() {
        @Override public void run() {
            if (!moveInFlight && (Math.abs(accX) >= 1 || Math.abs(accY) >= 1)) {
                int x = Math.round(accX), y = Math.round(accY);
                accX -= x;
                accY -= y;
                moveInFlight = true;
                Net.call(MainActivity.this, "/move", "dx=" + x + "&dy=" + y, new Net.CB() {
                    @Override public void done(int code, String body) { moveInFlight = false; }
                });
            }
            if (started) h.postDelayed(this, 25);
        }
    };

    private final Runnable pinger = new Runnable() {
        @Override public void run() {
            Net.call(MainActivity.this, "/ping", "", new Net.CB() {
                @Override public void done(int code, String body) {
                    if (code == 200) setStatus("● מחובר", 0xFF4CAF50);
                    else if (code == 403) setStatus("● PIN שגוי", 0xFFFFA000);
                    else if (code == 429) setStatus("● נעול זמנית, נסה בעוד דקה", 0xFFFFA000);
                    else setStatus("● לא מחובר (המסך כבוי, או שירות הנגישות לא פעיל)", 0xFFE53935);
                }
            });
            if (started) h.postDelayed(this, 3000);
        }
    };

    private void setStatus(String s, int color) {
        status.setText(s + "   " + Cfg.ip(this));
        status.setTextColor(color);
    }

    // ------------------------------------------------------------------ ui

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setPadding(dp(10), dp(10), dp(10), dp(10));

        LinearLayout tabs = new LinearLayout(this);
        Button t1 = plain("שלט");
        Button t2 = plain("מסך (הגדרה)");
        tabs.addView(t1, new LinearLayout.LayoutParams(0, dp(46), 1));
        tabs.addView(t2, new LinearLayout.LayoutParams(0, dp(46), 1));
        root.addView(tabs);

        status = new TextView(this);
        status.setTextSize(14);
        status.setTextColor(0xFF9AA7B4);
        status.setText("● לא מחובר");
        status.setPadding(dp(6), dp(10), dp(6), dp(6));
        status.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTargetDialog(); }
        });
        root.addView(status);

        remotePanel = buildRemote();
        screenPanel = buildScreen();
        screenPanel.setVisibility(View.GONE);
        root.addView(remotePanel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(screenPanel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        t1.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                remotePanel.setVisibility(View.VISIBLE);
                screenPanel.setVisibility(View.GONE);
            }
        });
        t2.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                remotePanel.setVisibility(View.GONE);
                screenPanel.setVisibility(View.VISIBLE);
                refreshScreenInfo();
            }
        });

        setContentView(root);
        if (Cfg.pin(this).isEmpty()) showTargetDialog();
    }

    @Override protected void onResume() {
        super.onResume();
        started = true;
        h.post(mover);
        h.post(pinger);
        refreshScreenInfo();
    }

    @Override protected void onPause() {
        super.onPause();
        started = false;
        h.removeCallbacksAndMessages(null);
    }

    private View buildRemote() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        sv.addView(col);

        // touchpad
        TouchPad pad = new TouchPad(this, new TouchPad.Listener() {
            @Override public void onMove(float dx, float dy) { accX += dx; accY += dy; }
            @Override public void onTap() { buzz(); send("click"); }
            @Override public void onLong() { buzz(); send("long"); }
            @Override public void onScroll(int dir) { send(dir > 0 ? "scrolldown" : "scrollup"); }
            @Override public void onTwoTap() { buzz(); send("back"); }
        });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(230));
        pl.setMargins(dp(4), dp(4), dp(4), dp(8));
        col.addView(pad, pl);

        col.addView(row(key("חזרה", "back", false, false), key("בית", "home", false, false), key("אחרונים", "recents", false, false)));

        // d-pad (moves the cursor, OK = click)
        col.addView(row(spacer(), key("▲", "up", true, false), spacer()));
        col.addView(row(key("◀", "left", true, false), key("OK", "click", false, true), key("▶", "right", true, false)));
        col.addView(row(spacer(), key("▼", "down", true, false), spacer()));

        col.addView(row(key("🔉 −", "voldown", true, false), key("🔇", "mute", false, false), key("🔊 +", "volup", true, false)));
        col.addView(row(key("גלילה ▲", "scrollup", false, false), key("גלילה ▼", "scrolldown", false, false)));
        col.addView(row(key("התראות", "notif", false, false), key("הגדרות מהירות", "quick", false, false), key("נעילת מסך", "lock", false, false)));

        // typing
        textBox = new EditText(this);
        textBox.setHint("הקלד כאן ושלח למסך");
        textBox.setHintTextColor(0xFF7F93A8);
        textBox.setTextColor(0xFFFFFFFF);
        textBox.setInputType(InputType.TYPE_CLASS_TEXT);
        textBox.setSingleLine(true);
        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, dp(52), 3);
        tl.setMargins(dp(4), dp(4), dp(4), dp(4));
        tr.addView(textBox, tl);
        Button sendBtn = plain("שלח");
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String t = textBox.getText().toString();
                if (t.isEmpty()) return;
                try {
                    Net.call(MainActivity.this, "/text", "t=" + URLEncoder.encode(t, "UTF-8"), null);
                } catch (Exception ignored) { }
                textBox.setText("");
            }
        });
        tr.addView(sendBtn, kp());
        tr.addView(key("⌫", "text:del", true, false), kp());
        tr.addView(key("↵", "text:enter", false, false), kp());
        col.addView(tr);

        return sv;
    }

    private View buildScreen() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(6), dp(6), dp(6), dp(6));
        sv.addView(col);

        TextView help = new TextView(this);
        help.setTextColor(0xFFDDE6EE);
        help.setTextSize(15);
        help.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        help.setText("הגדרה חד-פעמית של המסך (SC228):\n\n"
                + "1. התקן את האפליקציה הזו גם על המסך ופתח אותה שם.\n"
                + "2. לחץ \"הפעל שירות נגישות\" ובחר \"שלט מסך\" ← הפעל.\n"
                + "3. אם אנדרואיד חוסם (\"הגדרה מוגבלת\"): הגדרות ← אפליקציות ← שלט מסך ← ⋮ ← \"אפשר הגדרות מוגבלות\", ואז חזור לשלב 2.\n"
                + "4. בטלפון: לחץ על שורת הסטטוס למעלה והזן את כתובת ה-IP של המסך ואת ה-PIN שמופיע כאן.\n");
        col.addView(help);

        screenInfo = new TextView(this);
        screenInfo.setTextColor(0xFFFFFFFF);
        screenInfo.setTextSize(17);
        screenInfo.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        screenInfo.setPadding(0, dp(14), 0, dp(14));
        col.addView(screenInfo);

        Button open = plain("הפעל שירות נגישות");
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        });
        col.addView(open, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));

        Button reset = plain("צור PIN חדש");
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Cfg.resetHostPin(MainActivity.this); refreshScreenInfo(); }
        });
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        rl.topMargin = dp(8);
        col.addView(reset, rl);
        return sv;
    }

    private void refreshScreenInfo() {
        if (screenInfo == null) return;
        boolean on = false;
        try {
            String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            on = s != null && s.contains(getPackageName() + "/");
        } catch (Exception ignored) { }
        screenInfo.setText("שירות נגישות: " + (on ? "פעיל ✓" : "כבוי ✗")
                + "\nכתובת המכשיר הזה: " + localIp()
                + "\nPIN: " + Cfg.hostPin(this));
    }

    private String localIp() {
        try {
            for (Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces(); e.hasMoreElements(); ) {
                NetworkInterface n = e.nextElement();
                for (Enumeration<InetAddress> a = n.getInetAddresses(); a.hasMoreElements(); ) {
                    InetAddress ia = a.nextElement();
                    if (!ia.isLoopbackAddress() && ia instanceof Inet4Address) return ia.getHostAddress();
                }
            }
        } catch (Exception ignored) { }
        return "?";
    }

    private void showTargetDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        final EditText ip = new EditText(this);
        ip.setHint("כתובת IP של המסך");
        ip.setText(Cfg.ip(this));
        ip.setInputType(InputType.TYPE_CLASS_TEXT);
        final EditText pin = new EditText(this);
        pin.setHint("PIN (מוצג במסך, בלשונית \"מסך\")");
        pin.setText(Cfg.pin(this));
        pin.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(ip);
        box.addView(pin);
        new AlertDialog.Builder(this)
                .setTitle("חיבור למסך")
                .setView(box)
                .setPositiveButton("שמור", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        Cfg.setTarget(MainActivity.this, ip.getText().toString(), pin.getText().toString());
                        h.post(pinger);
                    }
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    // ------------------------------------------------------------------ helpers

    private void send(String action) {
        if (action.equals("text:del")) {
            Net.call(this, "/text", "del=1", null);
        } else if (action.equals("text:enter")) {
            Net.call(this, "/text", "enter=1", null);
        } else {
            Net.call(this, "/do", "a=" + action, null);
        }
    }

    private void buzz() {
        try {
            if (vib != null) vib.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) { }
    }

    private int dp(int v) { return Math.round(v * d); }

    private LinearLayout.LayoutParams kp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(52), 1);
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        return p;
    }

    private View spacer() { return new View(this); }

    private LinearLayout row(View... views) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : views) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(60), 1);
            p.setMargins(dp(4), dp(4), dp(4), dp(4));
            r.addView(v, p);
        }
        return r;
    }

    private Button plain(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(0xFFFFFFFF);
        b.setStateListAnimator(null);
        b.setBackground(round(KEY));
        return b;
    }

    private GradientDrawable round(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(14));
        return g;
    }

    /** A button that buzzes and fires on touch-down; optionally repeats while held. */
    private Button key(String label, final String action, final boolean repeat, boolean accent) {
        final Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setTextColor(0xFFFFFFFF);
        b.setStateListAnimator(null);
        b.setBackground(round(accent ? ACCENT : KEY));
        b.setOnTouchListener(new View.OnTouchListener() {
            private final Runnable rep = new Runnable() {
                @Override public void run() {
                    send(action);
                    h.postDelayed(this, 110);
                }
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setAlpha(0.6f);
                        buzz();
                        send(action);
                        if (repeat) h.postDelayed(rep, 400);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setAlpha(1f);
                        h.removeCallbacks(rep);
                        return true;
                }
                return true;
            }
        });
        return b;
    }
}
