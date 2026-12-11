package dev.chakib.earcons;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Category map + tone player, shared by the listener, the activity and the adb receiver.
 *
 * Config and tones ship in the APK assets. A file at
 * /sdcard/Android/data/dev.chakib.earcons/files/categories.json (and tones/<category>.wav|.ogg
 * next to it) overrides them without a rebuild; it is re-read when its mtime changes.
 */
final class Earcons {
    static final String TAG = "Earcons";
    private static final String[] TONE_EXTS = {".wav", ".ogg"};
    private static Earcons instance;

    static synchronized Earcons get(Context context) {
        if (instance == null) instance = new Earcons(context.getApplicationContext());
        return instance;
    }

    static AudioAttributes attributes() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
    }

    private final Context context;
    private final AudioManager audio;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SoundPool pool;
    private final Map<String, Integer> soundIds = new HashMap<>();
    private final Map<Integer, Boolean> loaded = new HashMap<>();
    private final Map<String, Long> durationsMs = new HashMap<>();
    private final Map<String, String> exact = new HashMap<>();
    private final List<String[]> prefixes = new ArrayList<>();
    private final Map<String, String> androidCategory = new HashMap<>();
    private final Map<String, List<String>> members = new LinkedHashMap<>();
    private final Map<String, String> descriptions = new HashMap<>();
    private String fallback = "other";
    private long overrideStamp = Long.MIN_VALUE;
    private String pending;
    private AudioFocusRequest focus;

    private Earcons(Context context) {
        this.context = context;
        this.audio = context.getSystemService(AudioManager.class);
        this.pool = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attributes()).build();
        pool.setOnLoadCompleteListener((p, sampleId, status) -> {
            String play = null;
            synchronized (this) {
                loaded.put(sampleId, status == 0);
                if (status != 0) Log.w(TAG, "tone failed to load, sample " + sampleId);
                if (pending != null && Integer.valueOf(sampleId).equals(soundIds.get(pending))) {
                    play = pending;
                    pending = null;
                }
            }
            if (play != null) play(play);
        });
        reload();
    }

    // ---- config ----------------------------------------------------------------------------

    private File overrideDir() {
        return context.getExternalFilesDir(null);
    }

    private long overrideStamp() {
        File dir = overrideDir();
        if (dir == null) return 0;
        long stamp = 0;
        File cfg = new File(dir, "categories.json");
        if (cfg.exists()) stamp ^= cfg.lastModified() * 31 + cfg.length();
        File[] tones = new File(dir, "tones").listFiles();
        if (tones != null) for (File f : tones) stamp ^= f.lastModified() * 17 + f.length() + f.getName().hashCode();
        return stamp;
    }

    synchronized void reloadIfChanged() {
        if (overrideStamp() != overrideStamp) reload();
    }

    synchronized void reload() {
        overrideStamp = overrideStamp();
        JSONObject cfg = null;
        File dir = overrideDir();
        File override = dir == null ? null : new File(dir, "categories.json");
        if (override != null && override.exists()) {
            try (InputStream in = new FileInputStream(override)) {
                cfg = new JSONObject(readAll(in));
                Log.i(TAG, "config: " + override);
            } catch (Exception e) {
                Log.e(TAG, "bad override config, using bundled one: " + e);
            }
        }
        if (cfg == null) {
            try (InputStream in = context.getAssets().open("categories.json")) {
                cfg = new JSONObject(readAll(in));
            } catch (Exception e) {
                throw new IllegalStateException("bundled categories.json unreadable", e);
            }
        }
        parse(cfg);
        loadTones();
    }

    private void parse(JSONObject cfg) {
        exact.clear();
        prefixes.clear();
        androidCategory.clear();
        members.clear();
        descriptions.clear();
        fallback = cfg.optString("fallback", "other");
        JSONObject desc = cfg.optJSONObject("descriptions");
        if (desc != null) {
            for (Iterator<String> it = desc.keys(); it.hasNext(); ) {
                String k = it.next();
                descriptions.put(k, desc.optString(k));
            }
        }
        JSONObject ac = cfg.optJSONObject("android_category");
        if (ac != null) {
            for (Iterator<String> it = ac.keys(); it.hasNext(); ) {
                String k = it.next();
                androidCategory.put(k, ac.optString(k));
            }
        }
        JSONObject apps = cfg.optJSONObject("apps");
        if (apps != null) {
            for (Iterator<String> it = apps.keys(); it.hasNext(); ) {
                String category = it.next();
                List<String> list = new ArrayList<>();
                members.put(category, list);
                JSONArray arr = apps.optJSONArray(category);
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    String entry = arr.optString(i).trim();
                    if (entry.isEmpty()) continue;
                    list.add(entry);
                    if (entry.endsWith("*")) {
                        prefixes.add(new String[] {entry.substring(0, entry.length() - 1), category});
                    } else {
                        String previous = exact.put(entry, category);
                        if (previous != null && !previous.equals(category)) {
                            Log.w(TAG, entry + " listed in both " + previous + " and " + category);
                        }
                    }
                }
            }
        }
        if (!members.containsKey(fallback)) members.put(fallback, new ArrayList<>());
        for (String c : androidCategory.values()) if (!members.containsKey(c)) members.put(c, new ArrayList<>());
    }

    /** Category for a notification: package/channel entry, package, prefix, Play category, fallback. */
    synchronized String categorize(String pkg, String channelId) {
        String c = channelId == null ? null : exact.get(pkg + "/" + channelId);
        if (c == null) c = exact.get(pkg);
        if (c == null) {
            for (String[] p : prefixes) {
                if (pkg.startsWith(p[0])) {
                    c = p[1];
                    break;
                }
            }
        }
        if (c == null) c = androidCategory.get(playCategory(pkg));
        return c == null ? fallback : c;
    }

    private String playCategory(String pkg) {
        try {
            ApplicationInfo ai = context.getPackageManager().getApplicationInfo(pkg, 0);
            switch (ai.category) {
                case ApplicationInfo.CATEGORY_GAME: return "game";
                case ApplicationInfo.CATEGORY_AUDIO: return "audio";
                case ApplicationInfo.CATEGORY_VIDEO: return "video";
                case ApplicationInfo.CATEGORY_IMAGE: return "image";
                case ApplicationInfo.CATEGORY_SOCIAL: return "social";
                case ApplicationInfo.CATEGORY_NEWS: return "news";
                case ApplicationInfo.CATEGORY_MAPS: return "maps";
                case ApplicationInfo.CATEGORY_PRODUCTIVITY: return "productivity";
                default: return "undefined";
            }
        } catch (PackageManager.NameNotFoundException e) {
            return "unknown";
        }
    }

    /** How the category's tone sounds, from the config's optional "descriptions"; null if absent. */
    synchronized String description(String category) {
        String d = descriptions.get(category);
        return d == null || d.isEmpty() ? null : d;
    }

    /** The category unlisted games go to, or null. */
    synchronized String gamesCategory() {
        return androidCategory.get("game");
    }

    synchronized String fallback() {
        return fallback;
    }

    /** Length of the category's tone in ms (the fallback's when it has none). */
    synchronized long durationMs(String category) {
        Long d = durationsMs.get(durationsMs.containsKey(category) ? category : fallback);
        return d == null ? 1000 : d;
    }

    synchronized Map<String, List<String>> members() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : members.entrySet()) copy.put(e.getKey(), new ArrayList<>(e.getValue()));
        return copy;
    }

    // ---- tones -----------------------------------------------------------------------------

    private void loadTones() {
        for (int id : soundIds.values()) pool.unload(id);
        soundIds.clear();
        loaded.clear();
        durationsMs.clear();
        File dir = overrideDir();
        for (String category : members.keySet()) {
            int id = -1;
            long duration = 1000;
            for (String ext : TONE_EXTS) {  // an override file beats the bundled tone
                File f = dir == null ? null : new File(new File(dir, "tones"), category + ext);
                if (f != null && f.exists()) {
                    id = pool.load(f.getAbsolutePath(), 1);
                    duration = durationOf(f.getAbsolutePath(), null);
                    break;
                }
            }
            for (int i = 0; id <= 0 && i < TONE_EXTS.length; i++) {
                try (AssetFileDescriptor afd = context.getAssets().openFd("tones/" + category + TONE_EXTS[i])) {
                    id = pool.load(afd, 1);
                    duration = durationOf(null, afd);
                } catch (IOException ignored) {
                    // not bundled with this extension
                }
            }
            if (id > 0) {
                soundIds.put(category, id);
                durationsMs.put(category, duration);
            } else {
                Log.w(TAG, "no tone for category " + category + "; it will use " + fallback);
            }
        }
    }

    private static long durationOf(String path, AssetFileDescriptor afd) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            if (path != null) r.setDataSource(path);
            else r.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 1000 : Long.parseLong(d);
        } catch (Exception e) {
            return 1000;
        } finally {
            try {
                r.release();
            } catch (IOException ignored) {
                // nothing to do
            }
        }
    }

    /** Plays the tone for a category (or the fallback's). Safe to call from any thread. */
    void play(String category) {
        int id;
        long duration;
        synchronized (this) {
            String key = soundIds.containsKey(category) ? category : fallback;
            Integer sid = soundIds.get(key);
            if (sid == null) {
                Log.w(TAG, "nothing to play for " + category);
                return;
            }
            Boolean ok = loaded.get(sid);
            if (ok == null) {  // still loading: play when the load completes
                pending = key;
                return;
            }
            if (!ok) {  // unreadable tone: use the fallback category's tone instead
                Integer fb = soundIds.get(fallback);
                if (key.equals(fallback) || fb == null || !Boolean.TRUE.equals(loaded.get(fb))) {
                    Log.w(TAG, "tone for " + key + " failed to load and no fallback is ready");
                    return;
                }
                key = fallback;
                sid = fb;
            }
            id = sid;
            Long d = durationsMs.get(key);
            duration = d == null ? 1000 : d;
        }
        duckOthers(duration);
        if (pool.play(id, 1f, 1f, 1, 0, 1f) == 0) Log.w(TAG, "SoundPool refused to play " + category);
    }

    /**
     * Ducks music like a stock notification sound does. Best effort: Android may refuse focus to
     * background apps. One request is kept and its release pushed back while tones overlap, since
     * every request from this AudioManager shares one client id.
     */
    private final Runnable releaseFocus = this::releaseFocusNow;

    private synchronized void releaseFocusNow() {
        if (focus != null) {
            audio.abandonAudioFocusRequest(focus);
            focus = null;
        }
    }

    private void duckOthers(long durationMs) {
        synchronized (this) {
            main.removeCallbacks(releaseFocus);
            if (focus == null) {
                AudioFocusRequest request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attributes())
                        .build();
                if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
                focus = request;
            }
            main.postDelayed(releaseFocus, durationMs + 150);
        }
    }

    private static String readAll(InputStream in) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
