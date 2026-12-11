package dev.chakib.earcons;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Status, plus one button per category to learn the tones. */
public class MainActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        scroll.addView(list);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        list.removeAllViews();
        Earcons earcons = Earcons.get(this);
        earcons.reloadIfChanged();

        NotificationManager nm = getSystemService(NotificationManager.class);
        boolean granted = nm.isNotificationListenerAccessGranted(new ComponentName(this, EarconListener.class));
        String defaultSound = Settings.System.getString(getContentResolver(), Settings.System.NOTIFICATION_SOUND);
        // Earcons_silent, not None: on Nothing OS a None default plays generated tones instead.
        boolean silentDefault = defaultSound != null && defaultSound.contains("title=Earcons_silent");

        text((granted ? "✓" : "✗") + " Notification access " + (granted ? "granted" : "missing — earcons cannot hear notifications"), 15, false);
        text((silentDefault ? "✓" : "✗") + " Default notification sound "
                + (silentDefault ? "is Earcons_silent" : "is not Earcons_silent — the system sound plays on top (run ./device.sh enable)"), 15, false);
        if (!granted) {
            Button open = new Button(this);
            open.setText("Open notification access settings");
            open.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
            list.addView(open);
        }

        PackageManager pm = getPackageManager();
        for (Map.Entry<String, List<String>> e : earcons.members().entrySet()) {
            String category = e.getKey();
            Button play = new Button(this);
            play.setText("▶  " + category);
            play.setAllCaps(false);
            play.setOnClickListener(v -> earcons.play(category));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(14);
            list.addView(play, lp);
            List<String> names = new ArrayList<>();
            for (String entry : e.getValue()) names.add(label(pm, entry));
            text(names.isEmpty() ? "everything not listed elsewhere" : String.join(", ", names), 13, true);
        }
    }

    private static String label(PackageManager pm, String entry) {
        if (entry.endsWith("*")) return entry;
        String pkg = entry, channel = null;
        int slash = entry.indexOf('/');
        if (slash > 0) {
            pkg = entry.substring(0, slash);
            channel = entry.substring(slash + 1);
        }
        String name;
        try {
            name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException ex) {
            name = pkg + " (not installed)";
        }
        return channel == null ? name : name + " [" + channel + "]";
    }

    private void text(String s, int sp, boolean dim) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (dim) t.setAlpha(0.7f);
        else t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        list.addView(t);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
