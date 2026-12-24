package com.ex2.cardata;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

/** Plays the sound through the cabin speakers, also while another app is on screen. Mixes with music. */
public final class SoundService extends Service {
    static volatile Synth synth; // non-null while running
    private final SoundInput input = new SoundInput();
    private final Runnable onTick = this::update;
    private volatile boolean running;
    private Synth mine;
    private AudioManager audio;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("sound", "Engine sound", NotificationManager.IMPORTANCE_LOW));
        startForeground(2, new Notification.Builder(this, "sound").setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle("EX2 Data engine sound is on").build());
        if (mine != null) return START_NOT_STICKY; // every start must call startForeground, even a repeated one
        running = true;
        audio = getSystemService(AudioManager.class);
        synth = mine = new Synth(Hub.get(this).sound);
        Hub.get(this).add(onTick);
        new Thread(this::play, "sound").start();
        return START_NOT_STICKY;
    }

    private void update() {
        Hub hub = Hub.get(this);
        if (!running || !hub.sound.enabled && mine.isSilent()) { stopSelf(); return; } // faded out first, so no click
        int mode = audio.getMode();
        input.update(hub.state, hub.sound, mine, mode != AudioManager.MODE_NORMAL, SystemClock.elapsedRealtime());
    }

    private void play() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioTrack track = null;
        try {
            int n = 512, min = AudioTrack.getMinBufferSize(Synth.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(Synth.RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(min, n * 2 * 6)).build();
            float[] f = new float[n];
            short[] pcm = new short[n];
            int quiet = 0;
            while (running) {
                mine.render(f, n);
                quiet = mine.isSilent() ? quiet + 1 : 0;
                if (quiet > 250) { // about 3 s: release the speakers
                    if (track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) track.pause();
                    Thread.sleep(20);
                    continue;
                }
                if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) track.play();
                for (int i = 0; i < n; i++) pcm[i] = (short) (f[i] * 32767);
                int wrote = track.write(pcm, 0, n);
                if (wrote < 0) throw new IllegalStateException("audio error " + wrote);
            }
        } catch (Exception e) {
            Log.w("EX2Data", "sound", e);
            Hub.get(this).sound.enabled = false;
            Hub.get(this).soundError = "Sound stopped: " + e.getMessage();
            running = false;
        } finally {
            if (track != null) track.release();
        }
    }

    @Override public void onDestroy() {
        running = false;
        synth = null;
        Hub.get(this).remove(onTick);
        super.onDestroy();
        // Turned on again during the fade-out.
        if (Hub.get(this).sound.enabled) startForegroundService(new Intent(this, SoundService.class));
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
