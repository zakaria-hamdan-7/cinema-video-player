package com.cinemaplayer.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.audiofx.LoudnessEnhancer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.ArrayList;

/**
 * Foreground MediaPlayback Service that keeps playing video audio smoothly while the
 * phone screen is turned off or locked, with native Android lock-screen media controls.
 */
public class BackgroundAudioService extends Service {

    public static final String ACTION_START = "com.cinemaplayer.app.BG_START";
    public static final String ACTION_PLAY_PAUSE = "com.cinemaplayer.app.BG_PLAY_PAUSE";
    public static final String ACTION_NEXT = "com.cinemaplayer.app.BG_NEXT";
    public static final String ACTION_PREV = "com.cinemaplayer.app.BG_PREV";
    public static final String ACTION_STOP = "com.cinemaplayer.app.BG_STOP";

    public static final String EXTRA_URIS = "bg_uris";
    public static final String EXTRA_TITLES = "bg_titles";
    public static final String EXTRA_PATHS = "bg_paths";
    public static final String EXTRA_FOLDER_ID = "bg_folder_id";
    public static final String EXTRA_FOLDER_NAME = "bg_folder_name";
    public static final String EXTRA_INDEX = "bg_index";
    public static final String EXTRA_POSITION_MS = "bg_position_ms";
    public static final String EXTRA_SPEED = "bg_speed";
    public static final String EXTRA_BOOST_MB = "bg_boost_mb";

    private static final String CHANNEL_ID = "cinema_bg_audio_channel";
    private static final int NOTIF_ID = 4201;

    public static class LiveState {
        public final boolean running;
        public final int index;
        public final long positionMs;
        public final boolean playing;
        public final String uriString;

        LiveState(boolean running, int index, long positionMs, boolean playing, String uriString) {
            this.running = running;
            this.index = index;
            this.positionMs = positionMs;
            this.playing = playing;
            this.uriString = uriString;
        }
    }

    private static volatile BackgroundAudioService activeInstance;

    public static boolean isRunning() {
        return activeInstance != null;
    }

    public static LiveState getLiveState() {
        BackgroundAudioService s = activeInstance;
        if (s == null) return new LiveState(false, 0, 0, false, null);
        return s.snapshotState();
    }

    public static void stopServiceNow(Context context) {
        if (activeInstance != null) {
            activeInstance.saveCurrentPosition();
        }
        try {
            context.stopService(new Intent(context, BackgroundAudioService.class));
        } catch (Exception ignored) {
        }
    }

    private MediaPlayer mediaPlayer;
    private LoudnessEnhancer loudnessEnhancer;
    private MediaSession mediaSession;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private PlaybackPrefs prefs;

    private ArrayList<String> uris = new ArrayList<>();
    private ArrayList<String> titles = new ArrayList<>();
    private ArrayList<String> paths = new ArrayList<>();
    private String folderId = "";
    private String folderName = "";
    private int currentIndex = 0;
    private long startSeekMs = 0L;
    private float playbackSpeed = 1.0f;
    private int boostGainMb = 0;
    private boolean isPrepared = false;
    private boolean noisyRegistered = false;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable checkpointRunnable = new Runnable() {
        @Override
        public void run() {
            if (isPrepared && mediaPlayer != null) {
                saveCurrentPosition();
                updateMediaSessionState();
            }
            handler.postDelayed(this, 2000L);
        }
    };

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pausePlayback();
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (mediaPlayer != null) {
                try { mediaPlayer.setVolume(0.25f, 0.25f); } catch (Exception ignored) {}
            }
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            if (mediaPlayer != null) {
                try { mediaPlayer.setVolume(1.0f, 1.0f); } catch (Exception ignored) {}
            }
        }
    };

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pausePlayback();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        activeInstance = this;
        prefs = new PlaybackPrefs(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        createNotificationChannel();
        setupMediaSession();
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(noisyReceiver, f);
        }
        noisyRegistered = true;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        if (ACTION_START.equals(action)) {
            ArrayList<String> u = intent.getStringArrayListExtra(EXTRA_URIS);
            ArrayList<String> t = intent.getStringArrayListExtra(EXTRA_TITLES);
            ArrayList<String> p = intent.getStringArrayListExtra(EXTRA_PATHS);
            if (u == null || u.isEmpty()) {
                stopSelf();
                return START_NOT_STICKY;
            }
            uris = u;
            titles = (t != null && t.size() == u.size()) ? t : new ArrayList<>();
            paths = (p != null && p.size() == u.size()) ? p : new ArrayList<>();
            folderId = intent.getStringExtra(EXTRA_FOLDER_ID);
            folderName = intent.getStringExtra(EXTRA_FOLDER_NAME);
            if (folderId == null) folderId = "";
            if (folderName == null) folderName = "";
            currentIndex = Math.max(0, Math.min(intent.getIntExtra(EXTRA_INDEX, 0), uris.size() - 1));
            startSeekMs = Math.max(0L, intent.getLongExtra(EXTRA_POSITION_MS, 0L));
            playbackSpeed = intent.getFloatExtra(EXTRA_SPEED, 1.0f);
            boostGainMb = intent.getIntExtra(EXTRA_BOOST_MB, 0);

            // Start foreground immediately so Android never throws foreground start timeout
            startForegroundCompat(buildNotification(true));
            playTrackAt(currentIndex, startSeekMs);
        } else if (ACTION_PLAY_PAUSE.equals(action)) {
            togglePlayPause();
        } else if (ACTION_NEXT.equals(action)) {
            playNext();
        } else if (ACTION_PREV.equals(action)) {
            playPrevious();
        } else if (ACTION_STOP.equals(action)) {
            saveCurrentPosition();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startForegroundCompat(Notification notif) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ID, notif);
        }
    }

    private void playTrackAt(int index, long seekMs) {
        if (uris.isEmpty()) {
            stopSelf();
            return;
        }
        saveCurrentPosition();
        releasePlayer();

        currentIndex = Math.max(0, Math.min(index, uris.size() - 1));
        String uriStr = uris.get(currentIndex);
        updateNotification(true);

        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            mediaPlayer.setDataSource(this, Uri.parse(uriStr));
            mediaPlayer.setOnPreparedListener(mp -> {
                isPrepared = true;
                int dur = mp.getDuration();
                if (seekMs > 400 && dur > 0 && seekMs < dur - 800) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        mp.seekTo(seekMs, MediaPlayer.SEEK_CLOSEST);
                    } else {
                        mp.seekTo((int) seekMs);
                    }
                }
                if (boostGainMb > 0) {
                    try {
                        loudnessEnhancer = new LoudnessEnhancer(mp.getAudioSessionId());
                        loudnessEnhancer.setTargetGain(boostGainMb);
                        loudnessEnhancer.setEnabled(true);
                    } catch (Exception ignored) {
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && playbackSpeed != 1.0f) {
                    try {
                        PlaybackParams pp = mp.getPlaybackParams();
                        pp.setSpeed(playbackSpeed);
                        mp.setPlaybackParams(pp);
                    } catch (Exception ignored) {
                    }
                }
                requestAudioFocus();
                mp.start();
                updateMediaSessionMetadata(dur);
                updateMediaSessionState();
                updateNotification(true);
                handler.removeCallbacks(checkpointRunnable);
                handler.postDelayed(checkpointRunnable, 2000L);
            });

            mediaPlayer.setOnCompletionListener(mp -> {
                prefs.savePosition(uriStr, 0, mp.getDuration());
                int repeatMode = prefs.getRepeatMode();
                if (repeatMode == PlaybackPrefs.REPEAT_ONE) {
                    playTrackAt(currentIndex, 0L);
                } else if (repeatMode == PlaybackPrefs.REPEAT_NEXT_IN_FOLDER && currentIndex + 1 < uris.size()) {
                    playTrackAt(currentIndex + 1, 0L);
                } else {
                    updateMediaSessionState();
                    updateNotification(false);
                }
            });

            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                stopSelf();
                return true;
            });

            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            stopSelf();
        }
    }

    private void togglePlayPause() {
        if (!isPrepared || mediaPlayer == null) return;
        try {
            if (mediaPlayer.isPlaying()) {
                pausePlayback();
            } else {
                requestAudioFocus();
                mediaPlayer.start();
                updateMediaSessionState();
                updateNotification(true);
            }
        } catch (Exception ignored) {
        }
    }

    private void pausePlayback() {
        if (!isPrepared || mediaPlayer == null) return;
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
                saveCurrentPosition();
            }
        } catch (Exception ignored) {
        }
        updateMediaSessionState();
        updateNotification(false);
    }

    private void playNext() {
        if (uris.size() > 1) {
            playTrackAt((currentIndex + 1) % uris.size(), 0L);
        } else if (isPrepared && mediaPlayer != null) {
            try { mediaPlayer.seekTo(0); } catch (Exception ignored) {}
        }
    }

    private void playPrevious() {
        if (uris.size() > 1) {
            playTrackAt((currentIndex - 1 + uris.size()) % uris.size(), 0L);
        } else if (isPrepared && mediaPlayer != null) {
            try { mediaPlayer.seekTo(0); } catch (Exception ignored) {}
        }
    }

    private LiveState snapshotState() {
        long pos = startSeekMs;
        boolean playing = false;
        if (isPrepared && mediaPlayer != null) {
            try {
                pos = mediaPlayer.getCurrentPosition();
                playing = mediaPlayer.isPlaying();
            } catch (Exception ignored) {
            }
        }
        String uri = (currentIndex >= 0 && currentIndex < uris.size()) ? uris.get(currentIndex) : null;
        return new LiveState(true, currentIndex, pos, playing, uri);
    }

    private String getCurrentTitle() {
        if (currentIndex >= 0 && currentIndex < titles.size()) return titles.get(currentIndex);
        return getString(R.string.app_name);
    }

    private void setupMediaSession() {
        mediaSession = new MediaSession(this, "CinemaBackgroundSession");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (!isPlayingSafe()) togglePlayPause(); }
            @Override public void onPause() { pausePlayback(); }
            @Override public void onSkipToNext() { playNext(); }
            @Override public void onSkipToPrevious() { playPrevious(); }
            @Override public void onStop() { saveCurrentPosition(); stopSelf(); }
            @Override
            public void onSeekTo(long pos) {
                if (isPrepared && mediaPlayer != null) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            mediaPlayer.seekTo(pos, MediaPlayer.SEEK_CLOSEST);
                        } else {
                            mediaPlayer.seekTo((int) pos);
                        }
                        updateMediaSessionState();
                    } catch (Exception ignored) {
                    }
                }
            }
        });
        mediaSession.setActive(true);
    }

    private void updateMediaSessionMetadata(long durationMs) {
        if (mediaSession == null) return;
        try {
            MediaMetadata.Builder b = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, getCurrentTitle())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, folderName.isEmpty() ? getString(R.string.app_name) : folderName);
            if (durationMs > 0) {
                b.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs);
            }
            mediaSession.setMetadata(b.build());
        } catch (Exception ignored) {
        }
    }

    private void updateMediaSessionState() {
        if (mediaSession == null) return;
        try {
            boolean playing = isPlayingSafe();
            long pos = (isPrepared && mediaPlayer != null) ? mediaPlayer.getCurrentPosition() : startSeekMs;
            PlaybackState state = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO
                            | PlaybackState.ACTION_STOP)
                    .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, playbackSpeed)
                    .build();
            mediaSession.setPlaybackState(state);
        } catch (Exception ignored) {
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.bg_audio_channel),
                    NotificationManager.IMPORTANCE_LOW
            );
            ch.setShowBadge(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private void updateNotification(boolean playing) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(playing));
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification(boolean playing) {
        Intent openPlayer = new Intent(this, PlayerActivity.class);
        openPlayer.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_URIS, uris);
        openPlayer.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_TITLES, titles);
        openPlayer.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_PATHS, paths);
        openPlayer.putExtra(PlayerActivity.EXTRA_FOLDER_ID, folderId);
        openPlayer.putExtra(PlayerActivity.EXTRA_FOLDER_NAME, folderName);
        openPlayer.putExtra(PlayerActivity.EXTRA_CURRENT_INDEX, currentIndex);
        openPlayer.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentPi = PendingIntent.getActivity(this, 100, openPlayer, piFlags);

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        Notification.MediaStyle style = new Notification.MediaStyle()
                .setShowActionsInCompactView(0, 1, 2);
        if (mediaSession != null) {
            style.setMediaSession(mediaSession.getSessionToken());
        }

        builder.setSmallIcon(R.drawable.ic_headphones)
                .setContentTitle(getCurrentTitle())
                .setContentText(folderName.isEmpty() ? getString(R.string.bg_audio_channel) : folderName)
                .setContentIntent(contentPi)
                .setOngoing(playing)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setStyle(style)
                .addAction(buildAction(R.drawable.ic_prev, "Previous", ACTION_PREV, 1))
                .addAction(buildAction(playing ? R.drawable.ic_pause : R.drawable.ic_play,
                        playing ? "Pause" : "Play", ACTION_PLAY_PAUSE, 2))
                .addAction(buildAction(R.drawable.ic_next, "Next", ACTION_NEXT, 3))
                .addAction(buildAction(R.drawable.ic_close, "Stop", ACTION_STOP, 4));

        return builder.build();
    }

    private Notification.Action buildAction(int iconRes, String title, String action, int reqCode) {
        Intent i = new Intent(this, BackgroundAudioService.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getService(this, reqCode, i, flags);
        return new Notification.Action.Builder(Icon.createWithResource(this, iconRes), title, pi).build();
    }

    private boolean isPlayingSafe() {
        try {
            return isPrepared && mediaPlayer != null && mediaPlayer.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    private void saveCurrentPosition() {
        if (isPrepared && mediaPlayer != null && !uris.isEmpty() && currentIndex < uris.size()) {
            try {
                String uriStr = uris.get(currentIndex);
                String title = getCurrentTitle();
                String path = (currentIndex < paths.size()) ? paths.get(currentIndex) : "";
                int pos = mediaPlayer.getCurrentPosition();
                int dur = mediaPlayer.getDuration();
                prefs.savePosition(uriStr, pos, dur);
                prefs.saveContinueWatching(uriStr, title, folderId, folderName, path, pos, dur);
            } catch (Exception ignored) {
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void requestAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                .build())
                        .setOnAudioFocusChangeListener(focusListener)
                        .build();
                audioManager.requestAudioFocus(audioFocusRequest);
            } else {
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void abandonAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest);
            } else {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignored) {
        }
    }

    private void releasePlayer() {
        isPrepared = false;
        if (loudnessEnhancer != null) {
            try { loudnessEnhancer.release(); } catch (Exception ignored) {}
            loudnessEnhancer = null;
        }
        if (mediaPlayer != null) {
            try { mediaPlayer.stop(); } catch (Exception ignored) {}
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        saveCurrentPosition();
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        abandonAudioFocus();
        if (noisyRegistered) {
            try { unregisterReceiver(noisyReceiver); } catch (Exception ignored) {}
            noisyRegistered = false;
        }
        if (mediaSession != null) {
            try {
                mediaSession.setActive(false);
                mediaSession.release();
            } catch (Exception ignored) {
            }
            mediaSession = null;
        }
        if (activeInstance == this) {
            activeInstance = null;
        }
    }
}
