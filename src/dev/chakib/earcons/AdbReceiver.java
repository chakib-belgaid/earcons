package dev.chakib.earcons;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * adb hooks (shell-only, see the manifest):
 *   am broadcast -a dev.chakib.earcons.PLAY --es category messages -n dev.chakib.earcons/.AdbReceiver
 *   am broadcast -a dev.chakib.earcons.PLAY --es package com.whatsapp -n dev.chakib.earcons/.AdbReceiver
 *   (add --ez dry true to only log the category)
 *   am broadcast -a dev.chakib.earcons.RELOAD -n dev.chakib.earcons/.AdbReceiver
 *   am broadcast -a dev.chakib.earcons.EVENT_LOG --ez on true -n dev.chakib.earcons/.AdbReceiver
 *   am broadcast -a dev.chakib.earcons.EVENT_LOG --ez delete true -n dev.chakib.earcons/.AdbReceiver
 */
public class AdbReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Earcons earcons = Earcons.get(context);
        if ("dev.chakib.earcons.EVENT_LOG".equals(intent.getAction())) {
            EventLog log = EventLog.get(context);
            if (intent.getBooleanExtra("delete", false)) {
                log.delete();
                Log.i(Earcons.TAG, "event log deleted");
            } else if (intent.hasExtra("on")) {
                log.setEnabled(intent.getBooleanExtra("on", false));
            } else {
                Log.w(Earcons.TAG, "EVENT_LOG needs --ez on true|false or --ez delete true");
            }
            return;
        }
        if ("dev.chakib.earcons.RELOAD".equals(intent.getAction())) {
            earcons.reload();
            Log.i(Earcons.TAG, "reloaded: " + earcons.members().keySet());
            return;
        }
        String category = intent.getStringExtra("category");
        String pkg = intent.getStringExtra("package");
        if (category == null && pkg != null) category = earcons.categorize(pkg, intent.getStringExtra("channel"));
        if (category == null) category = "other";
        Log.i(Earcons.TAG, "adb preview " + (pkg == null ? "" : pkg + " ") + "-> " + category);
        if (intent.getBooleanExtra("dry", false)) return;  // --ez dry true: classify only, no sound
        PendingResult result = goAsync();  // keep the process alive while the tone loads and plays
        earcons.play(category);
        new Handler(Looper.getMainLooper()).postDelayed(result::finish, 2500);
    }
}
