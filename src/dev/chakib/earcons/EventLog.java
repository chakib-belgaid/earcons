package dev.chakib.earcons;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Private record of how notifications are dealt with, to learn later which ones matter. Off
 * until switched on (app screen or adb). One CSV line per event, never any notification text:
 *
 *   time_ms,event,id,package,channel,category,decision,screen_on,reason
 *
 * "post" lines: a notification that would make a sound arrived (decision: play or the reason
 * it stayed quiet). "remove" lines: a notification left the shade (reason: click, cancel,
 * cancel_all, app_cancel, snoozed, timeout, ...). id is a salted hash of the notification key
 * (keys can hold contact ids), so a remove joins the latest post with the same id.
 *
 * File: /sdcard/Android/data/dev.chakib.earcons/files/events.csv (events.1.csv after 10 MB).
 */
final class EventLog {
    static final String HEADER = "time_ms,event,id,package,channel,category,decision,screen_on,reason";
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final String PREFS = "event_log";
    private static final String ON = "on";
    private static final String SALT = "salt";
    private static final String POSTS = "posts";
    private static final String SINCE = "since";
    private static EventLog instance;

    static synchronized EventLog get(Context context) {
        if (instance == null) instance = new EventLog(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private EventLog(Context context) {
        this.context = context;
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    boolean enabled() {
        return prefs.getBoolean(ON, false);
    }

    void setEnabled(boolean on) {
        SharedPreferences.Editor e = prefs.edit().putBoolean(ON, on);
        if (on && prefs.getLong(SINCE, 0) == 0) e.putLong(SINCE, System.currentTimeMillis());
        e.apply();
        Log.i(Earcons.TAG, "event log " + (on ? "on" : "off"));
    }

    /** Notifications recorded since the log was started or last deleted. */
    long posts() {
        return prefs.getLong(POSTS, 0);
    }

    /** When recording started (epoch ms), or 0. */
    long since() {
        return prefs.getLong(SINCE, 0);
    }

    /** Counts the post at once (so a screen refresh right after sees it); the write happens on the io thread. */
    synchronized void post(long time, String key, String pkg, String channel, String category, String decision,
            boolean screenOn) {
        if (!enabled()) return;
        String line = time + ",post," + id(key) + "," + csv(pkg) + "," + csv(channel) + "," + csv(category) + ","
                + csv(decision) + "," + (screenOn ? 1 : 0) + ",";
        prefs.edit().putLong(POSTS, prefs.getLong(POSTS, 0) + 1).apply();
        io.execute(() -> {
            if (!append(line)) {
                synchronized (this) {
                    prefs.edit().putLong(POSTS, Math.max(0, prefs.getLong(POSTS, 0) - 1)).apply();
                }
            }
        });
    }

    void remove(long time, String key, String pkg, String channel, int reason) {
        if (!enabled()) return;
        String line = time + ",remove," + id(key) + "," + csv(pkg) + "," + csv(channel) + ",,,," + reasonName(reason);
        io.execute(() -> append(line));
    }

    /** Deletes the files and starts over with a new salt, so old and new ids cannot be linked. */
    synchronized void delete() {
        // Counter and salt reset now; the files go on the io thread, after any line already queued.
        prefs.edit().remove(SALT).putLong(POSTS, 0).putLong(SINCE, enabled() ? System.currentTimeMillis() : 0).apply();
        io.execute(() -> {
            File dir = context.getExternalFilesDir(null);
            if (dir == null) return;
            for (String name : new String[] {"events.csv", "events.1.csv"}) {
                File f = new File(dir, name);
                if (f.exists() && !f.delete()) Log.w(Earcons.TAG, "could not delete " + f);
            }
        });
    }

    // Runs on the io thread only.
    private boolean append(String line) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) return false;
        File file = new File(dir, "events.csv");
        if (file.length() > MAX_BYTES) {
            File old = new File(dir, "events.1.csv");
            if (old.exists() && !old.delete()) Log.w(Earcons.TAG, "could not delete " + old);
            if (!file.renameTo(old)) Log.w(Earcons.TAG, "could not rotate " + file);
        }
        boolean fresh = !file.exists() || file.length() == 0;
        // FileWriter(File, Charset, boolean) needs API 33; this works from API 1.
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            if (fresh) w.write(HEADER + "\n");
            w.write(line + "\n");
            return true;
        } catch (IOException e) {
            Log.w(Earcons.TAG, "event log write failed: " + e);
            return false;
        }
    }

    private synchronized String id(String key) {
        String salt = prefs.getString(SALT, null);
        if (salt == null) {
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            salt = hex(b, b.length);
            prefs.edit().putString(SALT, salt).apply();
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((salt + key).getBytes(StandardCharsets.UTF_8));
            return hex(d, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);  // SHA-256 is always present on Android
        }
    }

    static String reasonName(int reason) {
        switch (reason) {
            case 1: return "click";
            case 2: return "cancel";  // swiped away
            case 3: return "cancel_all";
            case 8: return "app_cancel";  // often: the app was opened another way
            case 9: return "app_cancel_all";
            case 10: return "listener_cancel";
            case 12: return "group_summary_canceled";
            case 18: return "snoozed";
            case 19: return "timeout";
            default: return "other_" + reason;
        }
    }

    static String csv(String s) {
        if (s == null) return "";
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0 && s.indexOf('\r') < 0) return s;
        return '"' + s.replace("\"", "\"\"") + '"';
    }

    private static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder(n * 2);
        for (int i = 0; i < n; i++) {  // not String.format: its digits follow the locale
            sb.append(Character.forDigit((b[i] >> 4) & 0xF, 16)).append(Character.forDigit(b[i] & 0xF, 16));
        }
        return sb.toString();
    }
}
