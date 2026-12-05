package com.akler.screenremote;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;

final class Cfg {
    static final int PORT = 8765;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    // ---- remote side: where to connect ----
    static String ip(Context c) { return sp(c).getString("ip", "192.168.1.203"); }
    static String pin(Context c) { return sp(c).getString("pin", ""); }
    static void setTarget(Context c, String ip, String pin) {
        sp(c).edit().putString("ip", ip.trim()).putString("pin", pin.trim()).apply();
    }

    // ---- screen side: the PIN that this device demands ----
    static String hostPin(Context c) {
        String p = sp(c).getString("hostpin", null);
        if (p == null) {
            p = String.format("%04d", new SecureRandom().nextInt(10000));
            sp(c).edit().putString("hostpin", p).apply();
        }
        return p;
    }
    static void resetHostPin(Context c) {
        sp(c).edit().remove("hostpin").apply();
        hostPin(c);
    }
}
