package com.ex2.cardata;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.UnknownHostException;
import java.security.MessageDigest;

/**
 * Fetches a newer version from the GitHub repository and hands it to Android's installer, which asks before installing.
 * Android itself refuses a file that was not signed with the same key as this app. Main thread only, except where noted.
 */
final class Updater {
    private static final String ACTION = "com.ex2.cardata.INSTALL_RESULT";
    private static final int MAX_BYTES = 80 << 20;
    private static Updater instance;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int code;
    final String name;
    private Release found;
    private boolean busy, listening;
    /** One short line for the screen, or empty. */
    String message = "";

    static Updater get(Context c) {
        if (instance == null) instance = new Updater(c.getApplicationContext());
        return instance;
    }

    private Updater(Context c) {
        context = c;
        int v = 0;
        String n = "?";
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            v = i.versionCode;
            n = i.versionName;
        } catch (PackageManager.NameNotFoundException ignored) { }
        code = v;
        name = n;
    }

    boolean busy() { return busy; }

    /** The newer version that was found, or null. */
    String newer() { return found == null ? null : found.name; }

    /** Looks for a newer version. Quiet: says nothing unless there is one. Otherwise it is installed straight away. */
    void check(boolean quiet) {
        if (busy) return;
        busy = true;
        if (!quiet) message = "Checking…";
        new Thread(() -> {
            Release r = null;
            String problem = null;
            try {
                ByteArrayOutputStream text = new ByteArrayOutputStream();
                fetch("update.txt?t=" + System.currentTimeMillis(), text, 10000, null);
                r = Release.parse(text.toString("UTF-8"));
            } catch (Exception e) { problem = explain(e); }
            Release got = r;
            String why = problem;
            main.post(() -> {
                busy = false;
                if (got == null) { if (!quiet) message = why; return; }
                found = got.code > code ? got : null;
                message = found != null ? found.name + " is ready" : quiet ? "" : "Up to date";
                if (found != null && !quiet) install();
            });
        }, "update check").start();
    }

    void install() {
        Release r = found;
        if (busy || r == null) return;
        if (!context.getPackageManager().canRequestPackageInstalls()) {
            try {
                context.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                message = "Allow installs, tap again";
                return;
            } catch (Exception noSuchScreen) { Log.w("EX2Data", "no screen to allow installs: " + noSuchScreen); } // try anyway
        }
        busy = true;
        message = "Downloading";
        File apk = new File(context.getCacheDir(), "update.apk");
        new Thread(() -> {
            String problem = null;
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                try (OutputStream out = new FileOutputStream(apk)) { fetch("EX2-Data.apk?v=" + r.sha256, out, MAX_BYTES, sha); }
                StringBuilder hex = new StringBuilder();
                for (byte b : sha.digest()) hex.append(String.format("%02x", b));
                if (!hex.toString().equals(r.sha256)) throw new IOException("checksum");
                PackageInfo i = context.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
                if (i == null || !i.packageName.equals(context.getPackageName()) || i.versionCode <= code) throw new IOException("wrong file");
                main.post(() -> message = "Confirm on the screen");
                hand(apk);
            } catch (Exception e) { problem = explain(e); }
            apk.delete();
            String why = problem;
            main.post(() -> { busy = false; if (why != null) message = why; });
        }, "update").start();
    }

    /** Any thread. */
    private void hand(File apk) throws IOException {
        main.post(this::listen);
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(context.getPackageName());
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("app", 0, apk.length())) {
                byte[] part = new byte[1 << 16];
                for (int n; (n = in.read(part)) > 0; ) out.write(part, 0, n);
                s.fsync(out);
            }
            Intent result = new Intent(ACTION).setPackage(context.getPackageName());
            s.commit(PendingIntent.getBroadcast(context, id, result, PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
        } catch (IOException | RuntimeException e) {
            try { installer.abandonSession(id); } catch (RuntimeException ignored) { }
            throw e;
        }
    }

    private void listen() {
        if (listening) return;
        listening = true;
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                Log.i("EX2Data", "install: " + status + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    try { context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch (Exception e) { message = "Installer is blocked"; }
                } else if (status == PackageInstaller.STATUS_SUCCESS) message = "Installed";
                else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) message = "Cancelled";
                else if (status == PackageInstaller.STATUS_FAILURE_CONFLICT) message = "Signed with another key";
                else if (status == PackageInstaller.STATUS_FAILURE_STORAGE) message = "Not enough space";
                else message = "Refused by the car (" + status + ")";
            }
        }, new IntentFilter(ACTION));
    }

    /** Any thread. Reads a file of the repository, at most max bytes. */
    private void fetch(String path, OutputStream out, int max, MessageDigest sha) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(Release.BASE + path).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("GitHub says " + c.getResponseCode());
            long size = c.getContentLength(), shown = 0;
            int got = 0;
            byte[] part = new byte[1 << 14];
            try (InputStream in = c.getInputStream()) {
                for (int n; (n = in.read(part)) > 0; ) {
                    if ((got += n) > max) throw new IOException("too large");
                    out.write(part, 0, n);
                    if (sha == null) continue;
                    sha.update(part, 0, n);
                    if (size > 0 && got * 100L / size != shown) {
                        shown = got * 100L / size;
                        String text = "Downloading " + shown + "%";
                        main.post(() -> message = text);
                    }
                }
            }
        } finally { c.disconnect(); }
    }

    private static String explain(Exception e) {
        Log.w("EX2Data", "update", e);
        String m = String.valueOf(e.getMessage());
        return e instanceof UnknownHostException || e instanceof java.net.ConnectException || e instanceof java.net.SocketTimeoutException ? "No internet"
                : m.equals("checksum") ? "Incomplete, try again later" : m.startsWith("GitHub says") ? m : "Failed: " + e.getClass().getSimpleName();
    }
}
