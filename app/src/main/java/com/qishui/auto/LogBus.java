package com.qishui.auto;

import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

public class LogBus {
    private static final String TAG = "QishuiAuto";
    private static final int MAX = 120;
    private static final List<String> lines = new ArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

    public static void add(String msg) {
        String line;
        synchronized (LogBus.class) {
            String time;
            synchronized (FMT) {
                time = FMT.format(new Date());
            }
            line = time + " " + msg;
            lines.add(line);
            if (lines.size() > MAX) lines.remove(0);
        }
        Log.i(TAG, msg);
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (Throwable ignored) {
            }
        }
    }

    public static synchronized String snapshot() {
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, lines.size() - 60);
        for (int i = start; i < lines.size(); i++) {
            if (i > start) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }
}
