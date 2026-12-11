package dev.chakib.earcons;

import android.animation.LayoutTransition;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Setup status with one-tap fixes, a player for every category sound, and recent notifications. */
public class MainActivity extends Activity {
    private static final String README_URL = "https://github.com/chakib-belgaid/earcons#readme";
    private static final int SUMMARY_APPS = 3;
    private static final Map<String, Integer> CATEGORY_COLORS = Map.of(
            "messages", 0xFF4CC38A,
            "work", 0xFF5B9DF5,
            "ai", 0xFFA68BFA,
            "money", 0xFFF2B84B,
            "travel", 0xFF3CC6D6,
            "life", 0xFFF2857A,
            "fun", 0xFFEE7BC6,
            "other", 0xFFA9ADBA);
    private static final int[] SPARE_COLORS = {0xFF8FD16A, 0xFFE0A16B, 0xFF7FB8E8, 0xFFD69BE0};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> expanded = new HashSet<>();
    private final Runnable liveRefresh = this::renderLive;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            renderRecent();  // keeps "2 min ago" honest
            main.postDelayed(this, 30_000);
        }
    };
    private final BroadcastReceiver modeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            renderStatus();
        }
    };

    private Earcons earcons;
    private LinearLayout content;
    private LinearLayout statusBox;
    private LinearLayout recentBox;
    private TextView logStatus;
    private View logDelete;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        earcons = Earcons.get(this);
        // The frame keeps the status bar area clear (it clips to its padding), while the list may
        // still scroll behind the gesture bar at the bottom.
        FrameLayout frame = new FrameLayout(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        content = vertical();
        scroll.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        frame.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int side = dp(20);
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, 0);
            scroll.setPadding(side, dp(28), side, dp(32) + bars.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(frame);
    }

    @Override
    protected void onResume() {
        super.onResume();
        earcons.reloadIfChanged();
        renderAll();
        History.listen(liveRefresh);
        IntentFilter filter = new IntentFilter();
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        filter.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        filter.addAction("android.media.VOLUME_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(modeReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(modeReceiver, filter);
        main.postDelayed(tick, 30_000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        History.unlisten(liveRefresh);
        unregisterReceiver(modeReceiver);
        main.removeCallbacksAndMessages(null);
    }

    // ---- sections ------------------------------------------------------------------------

    private void renderAll() {
        content.removeAllViews();
        content.addView(header());
        statusBox = vertical();
        content.addView(statusBox, marginTop(dp(24)));
        renderStatus();
        content.addView(sectionTitle("Sounds", "Tap one to hear it."), marginTop(dp(32)));
        content.addView(soundsCard(), marginTop(dp(12)));
        content.addView(sectionTitle("Recent", "Notifications that made a sound, or would have, since Earcons started. "
                + "Tap one to hear its sound."),
                marginTop(dp(32)));
        recentBox = vertical();
        content.addView(recentBox, marginTop(dp(12)));
        renderRecent();
        content.addView(logSection(), marginTop(dp(32)));
        content.addView(footer(), marginTop(dp(32)));
    }

    private void renderLive() {
        renderStatus();
        renderRecent();
        renderLog();
    }

    private View header() {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getPackageManager().getApplicationIcon(getApplicationInfo()));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = text("Earcons", 30, R.color.text, 700);
        title.setAccessibilityHeading(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(12));
        row.addView(title, lp);

        LinearLayout box = vertical();
        box.addView(row);
        box.addView(text("A different notification sound for each kind of app.", 16, R.color.text_secondary, 400),
                marginTop(dp(10)));
        return box;
    }

    private void renderStatus() {
        if (statusBox == null) return;
        statusBox.removeAllViews();
        NotificationManager nm = getSystemService(NotificationManager.class);
        AudioManager am = getSystemService(AudioManager.class);
        ComponentName listener = new ComponentName(this, EarconListener.class);
        boolean granted = nm.isNotificationListenerAccessGranted(listener);
        boolean running = granted && EarconListener.connected;
        String sound = Settings.System.getString(getContentResolver(), Settings.System.NOTIFICATION_SOUND);
        // Earcons_silent, not None: on Nothing OS a None default plays generated tones instead.
        boolean muted = sound != null && sound.contains("title=Earcons_silent");
        int problems = (running ? 0 : 1) + (muted ? 0 : 1);

        LinearLayout card = card();
        int pad = dp(20);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout head = statusLine(problems == 0, problems == 0 ? "Earcons is on" : problems + (problems == 1 ? " step left" : " steps left"),
                problems == 0 ? "Notifications that would beep now play the sound of their kind of app."
                        : "Until then, Earcons can't replace your phone's notification sound.",
                20, null, null);
        card.addView(head);
        View rule = divider(dp(40));
        ((LinearLayout.LayoutParams) rule.getLayoutParams()).topMargin = dp(16);
        card.addView(rule);

        if (!granted) {
            card.addView(statusLine(false, "Notification access is off",
                    "Earcons needs it to see which app sent a notification. It never looks at what the notification says.",
                    16, "Allow access", v -> openListenerSettings(listener)), marginTop(dp(16)));
        } else if (!running) {
            card.addView(statusLine(false, "Earcons isn't running",
                    "Android stopped it in the background. Reconnecting takes a second.",
                    16, "Reconnect", v -> {
                        NotificationListenerService.requestRebind(listener);
                        main.postDelayed(this::renderStatus, 1500);
                    }), marginTop(dp(16)));
        } else {
            card.addView(statusLine(true, "Hears your notifications", null, 16, null, null), marginTop(dp(16)));
        }
        if (!muted) {
            card.addView(statusLine(false, "Your phone's own sound still plays",
                    "You would hear both sounds. From a computer, run ./device.sh enable, or pick Earcons_silent "
                            + "as the default notification sound in Settings.",
                    16, "Open sound settings", v -> open(new Intent(Settings.ACTION_SOUND_SETTINGS))), marginTop(dp(16)));
        } else {
            card.addView(statusLine(true, "Your phone's own sound is muted", null, 16, null, null), marginTop(dp(12)));
        }

        String quiet = quietReason(nm, am);
        if (quiet != null) {
            LinearLayout note = horizontal();
            note.addView(glyph(R.drawable.ic_info, getColor(R.color.text_secondary), 20), new LinearLayout.LayoutParams(dp(20), dp(20)));
            TextView t = text(quiet, 14, R.color.text_secondary, 400);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMarginStart(dp(12));
            note.addView(t, lp);
            card.addView(note, marginTop(dp(16)));
        }
        statusBox.addView(card);
    }

    /** Why nothing would be heard right now even though Earcons works, or null. */
    private static String quietReason(NotificationManager nm, AudioManager am) {
        int filter = nm.getCurrentInterruptionFilter();
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
            return "Do Not Disturb is on, so most notifications stay quiet, Earcons included.";
        }
        switch (am.getRingerMode()) {
            case AudioManager.RINGER_MODE_SILENT:
                return "Your phone is on silent, so Earcons stays quiet too.";
            case AudioManager.RINGER_MODE_VIBRATE:
                return "Your phone is on vibrate, so Earcons stays quiet too.";
            default:
                break;
        }
        if (am.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0) {
            return "Notification volume is at zero, so you won't hear Earcons.";
        }
        return null;
    }

    private LinearLayout statusLine(boolean ok, String title, String body, int titleSp, String action, View.OnClickListener onAction) {
        LinearLayout row = horizontal();
        // Every status line puts its icon in the same 28 dp column, so all titles start at one x.
        int size = titleSp >= 20 ? 28 : 22;
        ImageView icon = glyph(ok ? R.drawable.ic_check : R.drawable.ic_alert, getColor(ok ? R.color.ok : R.color.warn), size);
        FrameLayout column = new FrameLayout(this);
        column.addView(icon, new FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(titleSp >= 20 ? 1 : 0);
        row.addView(column, ilp);

        LinearLayout col = vertical();
        TextView t = text(title, titleSp, R.color.text, titleSp >= 20 ? 600 : 500);
        if (titleSp >= 20) t.setAccessibilityHeading(true);
        col.addView(t);
        if (body != null) col.addView(text(body, 14, R.color.text_secondary, 400), marginTop(dp(4)));
        if (action != null) {
            Button b = pillButton(action, true);
            b.setOnClickListener(onAction);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
            blp.topMargin = dp(12);
            col.addView(b, blp);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        clp.setMarginStart(dp(12));
        row.addView(col, clp);
        return row;
    }

    private View soundsCard() {
        LinearLayout card = card();
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> installed = null;
        int i = 0;
        for (Map.Entry<String, List<String>> e : earcons.members().entrySet()) {
            boolean hasPrefix = false;
            for (String entry : e.getValue()) hasPrefix |= entry.endsWith("*");
            if (hasPrefix && installed == null) installed = pm.getInstalledApplications(0);
            if (i++ > 0) card.addView(divider(dp(76)));
            card.addView(soundRow(e.getKey(), e.getValue(), pm, installed));
        }
        return card;
    }

    private View soundRow(String category, List<String> entries, PackageManager pm, List<ApplicationInfo> installed) {
        Set<String> labels = new LinkedHashSet<>();
        int missing = 0;
        for (String entry : entries) {
            if (entry.endsWith("*")) {
                String prefix = entry.substring(0, entry.length() - 1);
                boolean any = false;
                if (installed != null) {
                    for (ApplicationInfo ai : installed) {
                        if (ai.packageName.startsWith(prefix)) {
                            labels.add(pm.getApplicationLabel(ai).toString());
                            any = true;
                        }
                    }
                }
                if (!any) missing++;
                continue;
            }
            int slash = entry.indexOf('/');
            String pkg = slash > 0 ? entry.substring(0, slash) : entry;
            try {
                String label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                labels.add(slash > 0 ? label + " (some notifications)" : label);
            } catch (PackageManager.NameNotFoundException ex) {
                missing++;
            }
        }
        boolean isFallback = category.equals(earcons.fallback());
        boolean getsGames = category.equals(earcons.gamesCategory());
        List<String> names = new ArrayList<>(labels);

        String summary;
        if (names.isEmpty()) {
            summary = isFallback ? "Every app not listed above" : getsGames ? "Games" : "None of its apps are installed";
        } else {
            summary = TextUtils.join(", ", names.subList(0, Math.min(SUMMARY_APPS, names.size())));
            if (names.size() > SUMMARY_APPS) summary += " and " + (names.size() - SUMMARY_APPS) + " more";
            if (getsGames) summary += ", plus games";
            if (isFallback) summary += ", plus every app not listed above";
        }
        StringBuilder details = new StringBuilder();
        if (names.size() > SUMMARY_APPS) details.append(TextUtils.join(", ", names)).append('.');
        if (missing > 0) {
            if (details.length() > 0) details.append('\n');
            details.append(missing).append(missing == 1 ? " more app in its list isn't installed." : " more apps in its list aren't installed.");
        }
        if (getsGames) details.append(details.length() > 0 ? "\n" : "").append("Games not listed under another sound play this one.");

        LinearLayout wrap = vertical();
        LayoutTransition transition = new LayoutTransition();
        transition.setDuration(200);
        wrap.setLayoutTransition(transition);

        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(76));
        row.setPadding(dp(16), dp(14), dp(4), dp(14));
        row.setBackground(ripple(null));
        String name = displayName(category);
        row.setContentDescription("Play the " + name + " sound. " + summary);

        FrameLayout disc = disc(colorFor(category), 44);
        ImageView play = glyph(R.drawable.ic_play, getColor(R.color.ink), 22);
        disc.addView(play, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        row.addView(disc, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout texts = vertical();
        texts.addView(text(name, 17, R.color.text, 500));
        String description = earcons.description(category);
        if (description != null) texts.addView(text(description, 14, R.color.text_secondary, 400), marginTop(dp(2)));
        TextView apps = text(summary, 14, R.color.text_secondary, 400);
        apps.setMaxLines(2);
        apps.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(apps, marginTop(dp(2)));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tlp.setMarginStart(dp(16));
        row.addView(texts, tlp);

        ImageButton chevron = new ImageButton(this);
        chevron.setImageResource(R.drawable.ic_chevron);
        chevron.setImageTintList(ColorStateList.valueOf(getColor(R.color.text_secondary)));
        chevron.setBackground(new RippleDrawable(rippleColor(), null, null));
        row.addView(chevron, new LinearLayout.LayoutParams(dp(48), dp(48)));
        wrap.addView(row);

        TextView more = text(details.toString(), 14, R.color.text_secondary, 400);
        more.setPadding(dp(76), 0, dp(20), dp(16));
        wrap.addView(more);

        boolean open = expanded.contains(category);
        more.setVisibility(open ? View.VISIBLE : View.GONE);
        chevron.setRotation(open ? 180 : 0);
        if (details.length() == 0) {
            chevron.setVisibility(View.INVISIBLE);
        } else {
            chevron.setContentDescription((open ? "Hide" : "Show") + " the apps that play the " + name + " sound");
            chevron.setOnClickListener(v -> {
                boolean nowOpen = expanded.add(category);
                if (!nowOpen) expanded.remove(category);
                more.setVisibility(nowOpen ? View.VISIBLE : View.GONE);
                chevron.animate().rotation(nowOpen ? 180 : 0).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
                chevron.setContentDescription((nowOpen ? "Hide" : "Show") + " the apps that play the " + name + " sound");
            });
        }
        row.setOnClickListener(v -> playWithFeedback(category, disc, play));
        return wrap;
    }

    private void playWithFeedback(String category, View disc, ImageView glyph) {
        earcons.play(category);
        disc.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> disc.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start())
                .start();
        glyph.setImageResource(R.drawable.ic_wave);
        Object previous = glyph.getTag();
        if (previous instanceof Runnable) glyph.removeCallbacks((Runnable) previous);
        Runnable back = () -> glyph.setImageResource(R.drawable.ic_play);
        glyph.setTag(back);
        glyph.postDelayed(back, Math.max(400, earcons.durationMs(category)));
    }

    private void renderRecent() {
        if (recentBox == null) return;
        recentBox.removeAllViews();
        List<History.Entry> entries = History.recent();
        LinearLayout card = card();
        if (entries.isEmpty()) {
            TextView t = text("Nothing yet. The next notification that would beep shows up here with the sound it got.",
                    15, R.color.text_secondary, 400);
            t.setPadding(dp(20), dp(18), dp(20), dp(18));
            card.addView(t);
        } else {
            PackageManager pm = getPackageManager();
            long now = System.currentTimeMillis();
            for (int i = 0; i < entries.size(); i++) {
                if (i > 0) card.addView(divider(dp(48)));
                card.addView(recentRow(entries.get(i), pm, now));
            }
        }
        recentBox.addView(card);
    }

    private View recentRow(History.Entry e, PackageManager pm, long now) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(20), dp(12), dp(20), dp(12));
        row.setBackground(ripple(null));

        // Filled dot: Earcons played the sound. Ring: it stayed quiet.
        View dot = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        int color = colorFor(e.category);
        if (e.quietReason == null) shape.setColor(color);
        else shape.setStroke(dp(2), color);
        dot.setBackground(shape);
        row.addView(dot, new LinearLayout.LayoutParams(dp(12), dp(12)));

        String app;
        try {
            app = pm.getApplicationLabel(pm.getApplicationInfo(e.pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException ex) {
            app = e.pkg;
        }
        String when = now - e.time < 60_000 ? "just now"
                : DateUtils.getRelativeTimeSpanString(e.time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString();
        String what = e.quietReason == null ? displayName(e.category) + " sound" : e.quietReason;

        LinearLayout col = vertical();
        TextView title = text(app, 16, R.color.text, 500);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);
        col.addView(text(what + " · " + when, 14, R.color.text_secondary, 400), marginTop(dp(2)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMarginStart(dp(16));
        row.addView(col, lp);

        row.setContentDescription(app + ", " + what + ", " + when + ". Play the " + displayName(e.category) + " sound.");
        row.setOnClickListener(v -> earcons.play(e.category));
        return row;
    }

    private View logSection() {
        EventLog log = EventLog.get(this);
        LinearLayout box = vertical();
        box.addView(sectionTitle("Learning log", "A private record of when notifications arrive and how you deal with "
                + "them (tap, swipe, snooze), never what they say. It stays on this phone and is for tuning sounds "
                + "to what matters to you later."));

        LinearLayout card = card();
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(20), dp(8), dp(16), dp(8));
        row.setBackground(ripple(null));
        TextView label = text("Keep the log", 16, R.color.text, 500);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch toggle = new Switch(this);
        toggle.setChecked(log.enabled());
        toggle.setContentDescription("Keep the learning log");
        toggle.setOnCheckedChangeListener((v, on) -> {
            log.setEnabled(on);
            renderLog();
        });
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.toggle());
        card.addView(row);
        card.addView(divider(dp(20)));
        logStatus = text("", 14, R.color.text_secondary, 400);
        logStatus.setPadding(dp(20), dp(12), dp(20), dp(16));
        card.addView(logStatus);
        box.addView(card, marginTop(dp(12)));

        Button delete = pillButton("Delete the log", false);
        delete.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Delete the log?")
                .setMessage(log.posts() + (log.posts() == 1 ? " recorded notification" : " recorded notifications")
                        + " will be removed from this phone. This can't be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    log.delete();
                    renderLog();
                })
                .show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.topMargin = dp(12);
        box.addView(delete, lp);
        logDelete = delete;
        renderLog();
        return box;
    }

    private void renderLog() {
        if (logStatus == null) return;
        EventLog log = EventLog.get(this);
        logStatus.setText(logStatusText(log));
        logDelete.setVisibility(log.posts() > 0 ? View.VISIBLE : View.GONE);
    }

    private String logStatusText(EventLog log) {
        long posts = log.posts();
        if (posts == 0) {
            return log.enabled() ? "On. Nothing recorded yet." : "Off. Nothing recorded.";
        }
        String since = DateUtils.formatDateTime(this, log.since(), DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
        return posts + (posts == 1 ? " notification" : " notifications") + " recorded since " + since
                + (log.enabled() ? "" : " (paused)") + ". Copy it to a computer with ./device.sh pull-log.";
    }

    private View footer() {
        LinearLayout box = vertical();
        box.addView(sectionTitle("Make it yours", null));
        box.addView(text("Move an app to another sound, add a category or use your own tones by editing one file "
                + "on a computer. The README shows how.", 15, R.color.text_secondary, 400), marginTop(dp(8)));
        Button readme = pillButton("Open the README", false);
        readme.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(README_URL))));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.topMargin = dp(16);
        box.addView(readme, lp);
        String version;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ex) {
            version = "?";
        }
        box.addView(text("Earcons " + version, 13, R.color.text_secondary, 400), marginTop(dp(28)));
        return box;
    }

    // ---- actions -----------------------------------------------------------------------------

    private void openListenerSettings(ComponentName listener) {
        Intent detail = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString());
        if (!open(detail)) open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    private boolean open(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    // ---- building blocks -------------------------------------------------------------------

    private static String displayName(String category) {
        if (category.length() <= 2) return category.toUpperCase();
        return Character.toUpperCase(category.charAt(0)) + category.substring(1);
    }

    private static int colorFor(String category) {
        Integer c = CATEGORY_COLORS.get(category);
        return c != null ? c : SPARE_COLORS[Math.floorMod(category.hashCode(), SPARE_COLORS.length)];
    }

    private View sectionTitle(String title, String hint) {
        LinearLayout box = vertical();
        TextView t = text(title, 20, R.color.text, 600);
        t.setAccessibilityHeading(true);
        box.addView(t);
        if (hint != null) box.addView(text(hint, 14, R.color.text_secondary, 400), marginTop(dp(4)));
        return box;
    }

    private LinearLayout card() {
        LinearLayout card = vertical();
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(getColor(R.color.surface));
        bg.setCornerRadius(dp(20));
        bg.setStroke(Math.max(1, dp(1) / 2), getColor(R.color.line));
        card.setBackground(bg);
        card.setClipToOutline(true);  // row ripples stay inside the rounded corners
        return card;
    }

    private View divider(int insetStart) {
        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.line));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
        lp.setMarginStart(insetStart);
        line.setLayoutParams(lp);
        return line;
    }

    private FrameLayout disc(int color, int sizeDp) {
        FrameLayout disc = new FrameLayout(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(color);
        disc.setBackground(shape);
        disc.setMinimumWidth(dp(sizeDp));
        disc.setMinimumHeight(dp(sizeDp));
        return disc;
    }

    private ImageView glyph(int res, int color, int sizeDp) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(color));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setMinimumWidth(dp(sizeDp));
        v.setMinimumHeight(dp(sizeDp));
        return v;
    }

    private Button pillButton(String label, boolean filled) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, 500, false));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(44));
        b.setPadding(dp(20), 0, dp(20), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(22));
        if (filled) {
            shape.setColor(getColor(R.color.accent));
            b.setTextColor(getColor(R.color.on_accent));
        } else {
            shape.setColor(0);
            shape.setStroke(dp(1), getColor(R.color.line));
            b.setTextColor(getColor(R.color.accent));
        }
        b.setBackground(new RippleDrawable(rippleColor(), shape, null));
        return b;
    }

    private Drawable ripple(Drawable content) {
        return new RippleDrawable(rippleColor(), content, new ColorDrawable(0xFFFFFFFF));
    }

    private ColorStateList rippleColor() {
        return ColorStateList.valueOf((getColor(R.color.text) & 0x00FFFFFF) | 0x1F000000);
    }

    private TextView text(String s, int sp, int colorRes, int weight) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(getColor(colorRes));
        t.setTypeface(Typeface.create(Typeface.DEFAULT, weight, false));
        t.setLineSpacing(0, sp >= 20 ? 1.1f : 1.25f);
        return t;
    }

    private LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private static LinearLayout.LayoutParams marginTop(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px;
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
