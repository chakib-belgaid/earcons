package dev.chakib.earcons;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.media.AudioManager;
import android.net.Uri;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Plays the category tone for every notification the system would have made a sound for.
 *
 * Works together with the phone's default notification sound set to a silent file (Earcons_silent): channels that use
 * the default sound then stay silent, and this service supplies the sound instead. It copies the
 * main system alerting rules (see skipReason); known gaps: hidden FLAG_SILENT, exclusive audio
 * focus, insistent notifications, unsnooze reposts, pre-O apps' per-notification sounds.
 */
public class EarconListener extends NotificationListenerService {
    private static final String TAG = Earcons.TAG;
    private static final long PER_APP_GAP_MS = 1000;  // the system's own per-app alert rate limit

    /** Skips worth showing on the app screen: the notification would otherwise have made a sound. */
    private static final Map<String, String> AUDIBLE_SKIPS = Map.of(
            "dnd", "Silenced by Do Not Disturb",
            "ringer-silent", "Phone on silent",
            "ringer-vibrate", "Phone on vibrate",
            "call", "Quiet during a call",
            "host-disabled", "Muted by a connected car or watch",
            "own-sound", "Played the app's own sound");

    /** True while the system has this listener bound; read by the app screen (same process). */
    static volatile boolean connected;

    private final Set<String> active = new HashSet<>();
    private final Map<String, Long> lastAlert = new HashMap<>();
    private Earcons earcons;
    private AudioManager audio;

    @Override
    public void onListenerConnected() {
        earcons = Earcons.get(this);
        audio = getSystemService(AudioManager.class);
        active.clear();
        try {
            StatusBarNotification[] current = getActiveNotifications();
            if (current != null) for (StatusBarNotification sbn : current) active.add(sbn.getKey());
        } catch (RuntimeException e) {
            Log.w(TAG, "could not read active notifications: " + e);
        }
        connected = true;
        History.changed();
        Log.i(TAG, "listener connected, " + active.size() + " active notifications");
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        History.changed();
        Log.w(TAG, "listener disconnected, asking for a rebind");
        requestRebind(new ComponentName(this, EarconListener.class));
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        active.remove(sbn.getKey());
        Notification n = sbn.getNotification();
        boolean ongoing = (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0;
        if (!ongoing && !sbn.getPackageName().equals(getPackageName())) {
            EventLog.get(this).remove(System.currentTimeMillis(), sbn.getKey(), sbn.getPackageName(), n.getChannelId(), reason);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn, RankingMap rankingMap) {
        if (earcons == null) earcons = Earcons.get(this);
        if (audio == null) audio = getSystemService(AudioManager.class);
        earcons.reloadIfChanged();

        boolean isUpdate = !active.add(sbn.getKey());
        Ranking ranking = new Ranking();
        boolean ranked = rankingMap != null && rankingMap.getRanking(sbn.getKey(), ranking);
        String pkg = sbn.getPackageName();
        String channelId = sbn.getNotification().getChannelId();
        String category = earcons.categorize(pkg, channelId);

        String skip = skipReason(sbn, ranked ? ranking : null, isUpdate);
        long now = System.currentTimeMillis();
        boolean record = skip == null || (!isUpdate && AUDIBLE_SKIPS.containsKey(skip));
        if (skip == null) {
            lastAlert.put(pkg, SystemClock.elapsedRealtime());
            earcons.play(category);
        }
        if (record) {
            boolean screenOn = getSystemService(PowerManager.class).isInteractive();
            EventLog.get(this).post(now, sbn.getKey(), pkg, channelId, category, skip == null ? "play" : skip, screenOn);
            History.add(new History.Entry(now, pkg, category, skip == null ? null : AUDIBLE_SKIPS.get(skip)));  // re-renders
        }
        Log.i(TAG, pkg + " ch=" + channelId + " cat=" + category + (isUpdate ? " update" : "")
                + " -> " + (skip == null ? "PLAY" : "skip:" + skip));
    }

    /**
     * Null when the system would have played the default notification sound for this post. Any
     * non-null result means silence; the order only decides which reason is reported, so the
     * reasons for posts that are silent anyway come before those that silence an audible post.
     */
    private String skipReason(StatusBarNotification sbn, Ranking r, boolean isUpdate) {
        Notification n = sbn.getNotification();
        if (sbn.getPackageName().equals(getPackageName())) return "self";
        if (!sbn.getUser().equals(Process.myUserHandle())) return "other-user";
        if (isUpdate && (n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0) return "alert-once-update";
        if (r == null) return "no-ranking";
        if (r.isSuspended()) return "suspended";
        if (r.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) return "importance-" + r.getImportance();

        NotificationChannel channel = r.getChannel();
        Uri sound = channel == null ? null : channel.getSound();
        if (sound == null || Uri.EMPTY.equals(sound) || sound.toString().isEmpty()) return "silent-channel";

        if (n.getGroup() != null) {
            boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
            int behavior = n.getGroupAlertBehavior();
            if (summary && behavior == Notification.GROUP_ALERT_CHILDREN) return "group-alerts-children";
            if (!summary && behavior == Notification.GROUP_ALERT_SUMMARY) return "group-alerts-summary";
        }

        if (!r.matchesInterruptionFilter()) return "dnd";
        int ringer = audio.getRingerMode();
        if (ringer == AudioManager.RINGER_MODE_SILENT) return "ringer-silent";
        if (ringer == AudioManager.RINGER_MODE_VIBRATE) return "ringer-vibrate";
        // The system mutes notification sounds whenever a call is ringing, active, screened or redirected.
        switch (audio.getMode()) {
            case AudioManager.MODE_RINGTONE:
            case AudioManager.MODE_IN_CALL:
            case AudioManager.MODE_IN_COMMUNICATION:
            case AudioManager.MODE_CALL_SCREENING:
            case AudioManager.MODE_CALL_REDIRECT:
            case AudioManager.MODE_COMMUNICATION_REDIRECT:
                return "call";
            default:
                break;
        }
        // ...and when a host such as a car or watch asks listeners to disable effects.
        int hints = getCurrentListenerHints();
        if ((hints & (HINT_HOST_DISABLE_EFFECTS | HINT_HOST_DISABLE_NOTIFICATION_EFFECTS)) != 0) return "host-disabled";
        // The app picked its own sound for this channel: the system plays it, Earcons stays out of the way.
        if (!Settings.System.DEFAULT_NOTIFICATION_URI.equals(sound)) return "own-sound";

        Long last = lastAlert.get(sbn.getPackageName());
        if (last != null && SystemClock.elapsedRealtime() - last < PER_APP_GAP_MS) return "rate-limit";
        return null;
    }
}
