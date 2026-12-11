package dev.chakib.earcons;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What happened to recent notifications, for the app screen. In memory only: it starts empty
 * whenever the process restarts, and it never holds notification content, only the package.
 */
final class History {
    static final class Entry {
        final long time;
        final String pkg;
        final String category;
        /** Null when Earcons played the category sound; otherwise why it stayed quiet. */
        final String quietReason;

        Entry(long time, String pkg, String category, String quietReason) {
            this.time = time;
            this.pkg = pkg;
            this.category = category;
            this.quietReason = quietReason;
        }
    }

    /** How many entries are kept, all of them shown on the app screen. */
    static final int MAX = 6;
    private static final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private History() {}

    static void add(Entry e) {
        synchronized (entries) {
            entries.addFirst(e);
            while (entries.size() > MAX) entries.removeLast();
        }
        changed();
    }

    static List<Entry> recent() {
        synchronized (entries) {
            return new ArrayList<>(entries);
        }
    }

    /** Tells the open screen to refresh (on the main thread). */
    static void changed() {
        for (Runnable r : listeners) main.post(r);
    }

    static void listen(Runnable r) {
        listeners.add(r);
    }

    static void unlisten(Runnable r) {
        listeners.remove(r);
        main.removeCallbacks(r);
    }
}
