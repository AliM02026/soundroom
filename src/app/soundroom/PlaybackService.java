package app.soundroom;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.lang.reflect.Constructor;

/**
 * Foreground media service that keeps Soundroom alive with the screen off: it holds a partial wake
 * lock and audio focus while sound plays, and shows a media notification with Play/Pause and Stop
 * that also appears on the lock screen. The sound itself is made by the WebView in MainActivity.
 */
public class PlaybackService extends Service {
    static final String ACTION_STATE = "app.soundroom.STATE";
    static final String ACTION_BTN_TOGGLE = "app.soundroom.BTN_TOGGLE";
    static final String ACTION_BTN_STOP = "app.soundroom.BTN_STOP";
    private static final String CHANNEL = "playback";
    private static final int NOTE_ID = 7;

    static boolean running;

    private PowerManager.WakeLock wake;
    private MediaSession session;
    private AudioManager audio;
    private boolean playing;
    private String title = "Soundroom", sub = "";

    private final AudioManager.OnAudioFocusChangeListener focus = new AudioManager.OnAudioFocusChangeListener() {
        public void onAudioFocusChange(int change) {
            // A call or another app took the sound: pause. Ducking (short notification sounds) is ignored.
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                tellPage(MainActivity.ACTION_PAUSE);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "soundroom:play");
        wake.setReferenceCounted(false);
        session = new MediaSession(this, "Soundroom");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (!playing) tellPage(MainActivity.ACTION_TOGGLE); }
            @Override public void onPause() { if (playing) tellPage(MainActivity.ACTION_TOGGLE); }
            @Override public void onStop() { tellPage(MainActivity.ACTION_PAUSE); }
        });
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        session.setSessionActivity(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT));
        createChannel();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        if (ACTION_BTN_TOGGLE.equals(a)) {
            tellPage(MainActivity.ACTION_TOGGLE);
            show(); // must stay in the foreground while the page answers
        } else if (ACTION_BTN_STOP.equals(a)) {
            tellPage(MainActivity.ACTION_PAUSE);
            playing = false;
            release();
            stopForeground(true);
            stopSelf();
        } else if (ACTION_STATE.equals(a)) {
            boolean was = playing;
            playing = i.getBooleanExtra("playing", false);
            String t = i.getStringExtra("title");
            if (t != null && t.length() > 0) title = t;
            String s = i.getStringExtra("sub");
            sub = s == null ? "" : s;
            if (playing) {
                if (!wake.isHeld()) wake.acquire();
                // Only when playback starts: asking again on every title change can interrupt the sound.
                if (!was) audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
                session.setActive(true);
            } else {
                release();
            }
            show();
            if (!playing) stopForeground(false); // keep the notification so Play works from the lock screen
        } else {
            show();
        }
        return START_NOT_STICKY;
    }

    private void release() {
        if (wake.isHeld()) wake.release();
        audio.abandonAudioFocus(focus);
    }

    private void tellPage(String action) {
        sendBroadcast(new Intent(action).setPackage(getPackageName()));
    }

    private PendingIntent btn(String action, int code) {
        Intent i = new Intent(this, PlaybackService.class).setAction(action);
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void show() {
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
                .build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build());

        Notification.Builder nb = builder();
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        nb.setSmallIcon(R.drawable.ic_stat)
          .setContentTitle(title)
          .setContentText(playing ? sub : "Paused")
          .setContentIntent(PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_UPDATE_CURRENT))
          .setDeleteIntent(btn(ACTION_BTN_STOP, 4))
          .setVisibility(Notification.VISIBILITY_PUBLIC)
          .setShowWhen(false)
          .setOngoing(playing)
          .setColor(0xFFFB966E)
          .addAction(new Notification.Action.Builder(
                  playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                  playing ? "Pause" : "Play", btn(ACTION_BTN_TOGGLE, 2)).build())
          .addAction(new Notification.Action.Builder(
                  android.R.drawable.ic_menu_close_clear_cancel, "Stop", btn(ACTION_BTN_STOP, 3)).build())
          .setStyle(new Notification.MediaStyle()
                  .setMediaSession(session.getSessionToken())
                  .setShowActionsInCompactView(0, 1));
        startForeground(NOTE_ID, nb.build());
    }

    /** Notification.Builder(context, channelId) on API 26+, found by reflection (compiled against API 23). */
    private Notification.Builder builder() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Constructor<Notification.Builder> c =
                        Notification.Builder.class.getConstructor(Context.class, String.class);
                return c.newInstance(this, CHANNEL);
            } catch (Exception ignored) {
            }
        }
        return new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            Class<?> ch = Class.forName("android.app.NotificationChannel");
            Object channel = ch.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(CHANNEL, "Playback", 2 /* IMPORTANCE_LOW: no sound or pop-up */);
            ch.getMethod("setShowBadge", boolean.class).invoke(channel, false);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationManager.class.getMethod("createNotificationChannel", ch).invoke(nm, channel);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        release();
        session.setActive(false);
        session.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
