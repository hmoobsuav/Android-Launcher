package com.hv.desktop;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class DrawerUsage {
    private static final long HISTORY_WINDOW = TimeUnit.DAYS.toMillis(1);
    private final SharedPreferences preferences;
    private final Map<String, Long> lastUsed = new HashMap<>();
    private final Map<String, Long> installs = new HashMap<>();
    private final long baseline;
    private long syncedThrough;

    DrawerUsage(SharedPreferences preferences, long now) {
        this.preferences = preferences;
        baseline = preferences.getLong("baseline", now);
        if (!preferences.contains("baseline")) preferences.edit().putLong("baseline", baseline).apply();
        syncedThrough = preferences.getLong("windowSyncedThrough", 0);
        SharedPreferences.Editor migration = preferences.edit();
        for (Map.Entry<String, ?> item : preferences.getAll().entrySet()) {
            String key = item.getKey();
            if (key.startsWith("lastUsed:")) lastUsed.merge(key.substring(9), (Long) item.getValue(), Math::max);
            if (key.startsWith("install:")) installs.put(key.substring(8), (Long) item.getValue());
            if (key.startsWith("visits:")) {
                String pkg = key.substring(7);
                long latest = 0;
                for (String value : ((String) item.getValue()).split(",")) {
                    try {
                        latest = Math.max(latest, Long.parseLong(value));
                    } catch (NumberFormatException ignored) { }
                }
                if (latest > 0) migration.putLong("lastUsed:" + pkg, lastUsed.merge(pkg, latest, Math::max));
                migration.remove(key);
            }
        }
        migration.apply();
    }

    long begin(long now) {
        return syncedThrough > now ? now - HISTORY_WINDOW : Math.max(now - HISTORY_WINDOW, syncedThrough);
    }

    Map<String, Long> installTimes() {
        return new HashMap<>(installs);
    }

    void updateCatalog(Map<String, Long> catalog) {
        SharedPreferences.Editor edit = preferences.edit();
        for (String pkg : installs.keySet()) {
            if (!catalog.containsKey(pkg)) {
                lastUsed.remove(pkg);
                edit.remove("lastUsed:" + pkg).remove("install:" + pkg);
            }
        }
        for (Map.Entry<String, Long> item : catalog.entrySet()) {
            String pkg = item.getKey();
            long installed = item.getValue();
            Long previous = installs.get(pkg);
            if (previous != null && installed > 0 && previous != installed) {
                lastUsed.remove(pkg);
                edit.remove("lastUsed:" + pkg);
            }
            edit.putLong("install:" + pkg, installed);
        }
        installs.clear();
        installs.putAll(catalog);
        edit.apply();
    }

    boolean recordLaunch(String pkg) {
        if (!installs.containsKey(pkg)) return false;
        SharedPreferences.Editor edit = preferences.edit();
        if (!record(pkg, System.currentTimeMillis(), edit)) return false;
        edit.apply();
        return true;
    }

    boolean recordEvents(Map<String, Long> latest, long end) {
        syncedThrough = end;
        SharedPreferences.Editor edit = preferences.edit().putLong("windowSyncedThrough", end);
        boolean changed = false;
        for (Map.Entry<String, Long> item : latest.entrySet()) {
            changed |= record(item.getKey(), item.getValue(), edit);
        }
        edit.apply();
        return changed;
    }

    private boolean record(String pkg, long time, SharedPreferences.Editor edit) {
        if (time <= lastUsed.getOrDefault(pkg, 0L)) return false;
        lastUsed.put(pkg, time);
        edit.putLong("lastUsed:" + pkg, time);
        return true;
    }

    int compare(String left, String right) {
        int recency = Long.compare(lastUsed.getOrDefault(right, 0L), lastUsed.getOrDefault(left, 0L));
        return recency != 0 ? recency : Long.compare(newInstallTime(left), newInstallTime(right));
    }

    private long newInstallTime(String pkg) {
        long installed = installs.getOrDefault(pkg, 0L);
        return installed >= baseline ? installed : 0;
    }
}
