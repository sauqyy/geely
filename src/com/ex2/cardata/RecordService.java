package com.ex2.cardata;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Writes a CSV row 10 times a second. A foreground service, so it goes on while you use another app. */
public final class RecordService extends Service {
    static volatile File file;      // non-null while recording
    static volatile String lastResult = "";
    private BufferedWriter writer;
    private int rows;
    private final Runnable onTick = this::write;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "rec").setSmallIcon(android.R.drawable.ic_menu_save)
                .setContentTitle("EX2 Data is recording").build());
        if (writer != null) return START_NOT_STICKY; // every start must call startForeground, even a repeated one
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) throw new IOException("storage is not available");
            File f = new File(dir, "drive-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".csv");
            writer = new BufferedWriter(new FileWriter(f));
            writer.write(Csv.header());
            file = f;
            Hub.get(this).add(onTick);
        } catch (IOException e) { fail(e); }
        return START_NOT_STICKY;
    }

    private void write() {
        try {
            writer.write(Csv.row(System.currentTimeMillis(), Hub.get(this).state));
            if (++rows % 20 == 0) writer.flush(); // lose at most 2 s if the car cuts power
        } catch (IOException e) { fail(e); }
    }

    private void fail(IOException e) {
        Log.w("EX2Data", "record", e);
        lastResult = "Recording failed: " + e.getMessage();
        stopSelf();
    }

    @Override public void onDestroy() {
        Hub.get(this).remove(onTick);
        if (writer != null) {
            try {
                writer.close();
                if (file != null) lastResult = "Saved " + file.getPath();
            } catch (IOException e) { lastResult = "Recording failed: " + e.getMessage(); }
        }
        file = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
