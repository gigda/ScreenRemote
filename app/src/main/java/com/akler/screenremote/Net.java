package com.akler.screenremote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Net {
    interface CB { void done(int code, String body); }

    private static final ExecutorService EX = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    /** Sends one command to the screen. cb (optional) runs on the UI thread. code = -1 means no connection. */
    static void call(Context c, final String path, final String qs, final CB cb) {
        final String ip = Cfg.ip(c);
        final String pin = Cfg.pin(c);
        EX.execute(new Runnable() {
            @Override public void run() {
                int code = -1;
                String body = "";
                HttpURLConnection h = null;
                try {
                    String url = "http://" + ip + ":" + Cfg.PORT + path + "?pin=" + URLEncoder.encode(pin, "UTF-8")
                            + (qs == null || qs.isEmpty() ? "" : "&" + qs);
                    h = (HttpURLConnection) new URL(url).openConnection();
                    h.setConnectTimeout(800);
                    h.setReadTimeout(1500);
                    h.setUseCaches(false);
                    code = h.getResponseCode();
                    InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
                    if (in != null) {
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        byte[] b = new byte[512];
                        int n;
                        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                        body = bo.toString("UTF-8");
                        in.close();
                    }
                } catch (Exception e) {
                    code = -1;
                } finally {
                    if (h != null) h.disconnect();
                }
                if (cb != null) {
                    final int fc = code;
                    final String fb = body;
                    UI.post(new Runnable() { @Override public void run() { cb.done(fc, fb); } });
                }
            }
        });
    }
}
