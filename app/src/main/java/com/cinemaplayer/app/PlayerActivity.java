package com.cinemaplayer.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.audiofx.LoudnessEnhancer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Rational;
import android.view.DisplayCutout;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerActivity extends Activity implements TextureView.SurfaceTextureListener {

    public static final String EXTRA_VIDEO_URIS = "extra_video_uris";
    public static final String EXTRA_VIDEO_TITLES = "extra_video_titles";
    public static final String EXTRA_VIDEO_PATHS = "extra_video_paths";
    public static final String EXTRA_CURRENT_INDEX = "extra_current_index";
    public static final String EXTRA_FOLDER_ID = "extra_folder_id";
    public static final String EXTRA_FOLDER_NAME = "extra_folder_name";
    public static final String EXTRA_FORCE_START_ZERO = "extra_force_start_zero";
    public static final String RESULT_LAST_PLAYED_URI = "result_last_played_uri";

    private static final String ACTION_PIP_CONTROL = "com.cinemaplayer.app.PIP_CONTROL";
    private static final String EXTRA_PIP_CMD = "pip_cmd";
    private static final int PIP_CMD_PREV = 1;
    private static final int PIP_CMD_PLAY_PAUSE = 2;
    private static final int PIP_CMD_NEXT = 3;

    private static final int REQ_PICK_SUBTITLE = 2001;
    private static final int REQ_POST_NOTIF = 2002;
    private static final long AUTO_HIDE_DELAY_MS = 3500;
    private static final long LIVE_SEEK_THROTTLE_MS = 70;

    private static final float[] SPEED_STEPS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
    private static final float[] SUBTITLE_SIZES = {14f, 17f, 21f, 25f};
    private static final int[] BOOST_GAIN_MB = {0, 600, 1200, 1800}; // 100%, 135%, 170%, 200%

    private static final int GESTURE_NONE = 0;
    private static final int GESTURE_SEEK = 1;
    private static final int GESTURE_BRIGHTNESS = 2;
    private static final int GESTURE_VOLUME = 3;
    private static final int GESTURE_PINCH = 4;

    // Views
    private View playerRoot;
    private TextureView videoSurface;
    private View doubleTapLeft;
    private View doubleTapRight;
    private TextView tvDoubleTapLeft;
    private TextView tvDoubleTapRight;
    private TextView tvSubtitles;
    private View gestureHud;
    private View framePreviewBox;
    private ImageView ivSeekPreview;
    private ImageView ivHudIcon;
    private TextView tvHudPrimary;
    private TextView tvHudSecondary;
    private ProgressBar pbHudLevel;
    private TextView tvHold2xBadge;
    private TextView tvStatusPill;
    private TextView tvActiveModeBadge;
    private ProgressBar pbLoading;
    private View controlsOverlay;
    private View topBar;
    private View bottomBar;
    private ImageButton btnBack;
    private TextView tvVideoTitle;
    private ImageButton btnBgAudio;
    private ImageButton btnRepeat;
    private TextView btnCC;
    private ImageButton btnMore;
    private ImageButton btnPrev;
    private ImageButton btnPlayPause;
    private ImageButton btnNext;
    private TextView tvCurrentTime;
    private SeekBar seekBar;
    private TextView tvTotalTime;
    private ImageButton btnScreenshot;
    private ImageButton btnGif;
    private ImageButton btnAspect;
    private ImageButton btnPip;
    private TextView btnSpeed;
    private ImageButton btnRotate;
    private ImageButton btnLock;
    private ImageButton btnUnlock;

    // Playlist (videos inside the exact same folder)
    private ArrayList<String> playlistUris = new ArrayList<>();
    private ArrayList<String> playlistTitles = new ArrayList<>();
    private ArrayList<String> playlistPaths = new ArrayList<>();
    private String folderId = "";
    private String folderName = "";
    private int currentIndex = 0;
    private boolean forceStartZeroFirstLoad = false;

    // Player & Audio Engine
    private MediaPlayer mediaPlayer;
    private LoudnessEnhancer loudnessEnhancer;
    private MediaSession mediaSession;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private Surface surface;
    private FramePreviewExtractor framePreviewExtractor;

    private boolean isPrepared = false;
    private boolean isSeekingBar = false;
    private boolean controlsVisible = true;
    private boolean isLocked = false;
    private boolean wasPlayingBeforePause = false;
    private boolean isCreatingGif = false;
    private boolean isHolding2x = false;
    private boolean userManuallyRotated = false;

    private int videoWidth = 0;
    private int videoHeight = 0;
    private int aspectMode = SeekCalculator.ASPECT_FIT;
    private float pinchZoom = 1.0f;
    private int speedIndex = 2; // 1.0x
    private int repeatMode = PlaybackPrefs.REPEAT_NEXT_IN_FOLDER;
    private int boostLevelIdx = 0;

    // Subtitles
    private List<SubtitleParser.Cue> subtitleCues = new ArrayList<>();
    private boolean subtitlesEnabled = true;
    private int subtitleSizeIdx = 1;
    private boolean subtitleBoxBg = false;
    private long subtitleSyncOffsetMs = 0L;

    // Sleep timer & A-B Repeat
    private long sleepTimerEndRealtimeMs = 0L;
    private boolean sleepAtEndOfVideo = false;
    private long abPointAMs = -1L;
    private long abPointBMs = -1L;

    // Gestures
    private PlaybackPrefs prefs;
    private GestureDetector gestureDetector;
    private ScaleGestureDetector scaleGestureDetector;
    private int touchSlop;
    private int activeGesture = GESTURE_NONE;
    private float downX, downY;
    private long seekStartMs = 0;
    private long seekTargetMs = 0;
    private long lastLiveSeekTime = 0;
    private float startBrightness = 0.5f;
    private int startVolume = 0;
    private int maxVolume = 15;
    private int accumulatedDoubleTapSec = 0;
    private int lastDoubleTapDir = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private OnBackInvokedCallback backInvokedCallback;
    private boolean receiversRegistered = false;

    private final AudioManager.OnAudioFocusChangeListener audioFocusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (isPlayingSafe()) {
                try {
                    mediaPlayer.pause();
                    updatePlayPauseIcon(false);
                } catch (Exception ignored) {
                }
            }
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

    private final BroadcastReceiver noisyAndPipReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(action)) {
                if (isPlayingSafe()) {
                    try {
                        mediaPlayer.pause();
                        updatePlayPauseIcon(false);
                    } catch (Exception ignored) {
                    }
                }
            } else if (ACTION_PIP_CONTROL.equals(action)) {
                int cmd = intent.getIntExtra(EXTRA_PIP_CMD, 0);
                if (cmd == PIP_CMD_PLAY_PAUSE) togglePlayPause();
                else if (cmd == PIP_CMD_PREV) playPrevious();
                else if (cmd == PIP_CMD_NEXT) playNext();
            }
        }
    };

    private final Runnable hideControlsRunnable = () -> {
        if (controlsVisible && !isSeekingBar && activeGesture == GESTURE_NONE && isPlayingSafe()) {
            setControlsVisible(false);
        }
    };

    private final Runnable hideUnlockBtnRunnable = () -> {
        if (isLocked) btnUnlock.setVisibility(View.GONE);
    };

    private final Runnable hideStatusPillRunnable = () -> tvStatusPill.setVisibility(View.GONE);

    private final Runnable hideHudRunnable = () -> {
        gestureHud.setVisibility(View.GONE);
        framePreviewBox.setVisibility(View.GONE);
    };

    private final Runnable hideDoubleTapRunnable = () -> {
        doubleTapLeft.setVisibility(View.GONE);
        doubleTapRight.setVisibility(View.GONE);
        accumulatedDoubleTapSec = 0;
        lastDoubleTapDir = 0;
    };

    private long lastAutoSaveMs = 0L;

    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            if (isPrepared && mediaPlayer != null && !isSeekingBar && activeGesture != GESTURE_SEEK) {
                try {
                    int pos = mediaPlayer.getCurrentPosition();
                    int dur = mediaPlayer.getDuration();
                    if (dur > 0) {
                        seekBar.setMax(dur);
                        seekBar.setProgress(pos);
                        tvCurrentTime.setText(VideoItem.formatDuration(pos));
                        tvTotalTime.setText(VideoItem.formatDuration(dur));
                        long now = System.currentTimeMillis();
                        if (now - lastAutoSaveMs >= 2000L) {
                            lastAutoSaveMs = now;
                            saveCurrentPosition();
                        }
                    }
                    updateSubtitleForPosition(pos);

                    // A-B Loop enforcement
                    if (abPointAMs >= 0 && abPointBMs > abPointAMs && pos >= abPointBMs) {
                        seekMediaExact(abPointAMs);
                    }
                } catch (Exception ignored) {
                }
            }

            // Sleep timer check
            if (sleepTimerEndRealtimeMs > 0) {
                long remainingMs = sleepTimerEndRealtimeMs - System.currentTimeMillis();
                if (remainingMs <= 0) {
                    sleepTimerEndRealtimeMs = 0;
                    if (isPlayingSafe()) {
                        try {
                            mediaPlayer.pause();
                            updatePlayPauseIcon(false);
                        } catch (Exception ignored) {
                        }
                    }
                    showStatusPill(getString(R.string.opt_sleep_timer));
                    updateActiveModeBadge();
                } else {
                    updateActiveModeBadge();
                }
            }

            handler.postDelayed(this, 220);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);

        prefs = new PlaybackPrefs(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        maxVolume = audioManager != null ? Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) : 15;
        repeatMode = prefs.getRepeatMode();
        subtitleSizeIdx = Math.max(0, Math.min(prefs.getSubtitleSizeIndex(), SUBTITLE_SIZES.length - 1));
        subtitleBoxBg = prefs.isSubtitleBoxBackground();
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        framePreviewExtractor = new FramePreviewExtractor(this);

        if (prefs.isRememberBrightness()) {
            float savedB = prefs.getSavedBrightness();
            if (savedB >= 0.02f && savedB <= 1.0f) {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.screenBrightness = savedB;
                getWindow().setAttributes(lp);
            }
        }

        bindViews();
        applyCutoutSafeInsets();
        BackgroundAudioService.stopServiceNow(this);
        parseIntent(getIntent());
        setupControls();
        setupGestureHandling();
        setupMediaSession();
        registerReceivers();
        registerPredictiveBack();
        applyImmersiveMode();
        updateRepeatUi();
        updateBgAudioUi();
        applySubtitleStyle();
        updateSubtitleMargin();
        ensureNotificationPermissionIfNeeded();

        videoSurface.setSurfaceTextureListener(this);
        if (videoSurface.isAvailable()) {
            onSurfaceTextureAvailable(videoSurface.getSurfaceTexture(), videoSurface.getWidth(), videoSurface.getHeight());
        }
    }

    private void bindViews() {
        playerRoot = findViewById(R.id.playerRoot);
        videoSurface = findViewById(R.id.videoSurface);
        doubleTapLeft = findViewById(R.id.doubleTapLeft);
        doubleTapRight = findViewById(R.id.doubleTapRight);
        tvDoubleTapLeft = findViewById(R.id.tvDoubleTapLeft);
        tvDoubleTapRight = findViewById(R.id.tvDoubleTapRight);
        tvSubtitles = findViewById(R.id.tvSubtitles);

        gestureHud = findViewById(R.id.gestureHud);
        framePreviewBox = findViewById(R.id.framePreviewBox);
        ivSeekPreview = findViewById(R.id.ivSeekPreview);
        ThumbnailLoader.clipRoundedCorners(framePreviewBox, 9f);
        ivHudIcon = findViewById(R.id.ivHudIcon);
        tvHudPrimary = findViewById(R.id.tvHudPrimary);
        tvHudSecondary = findViewById(R.id.tvHudSecondary);
        pbHudLevel = findViewById(R.id.pbHudLevel);

        tvHold2xBadge = findViewById(R.id.tvHold2xBadge);
        tvStatusPill = findViewById(R.id.tvStatusPill);
        tvActiveModeBadge = findViewById(R.id.tvActiveModeBadge);
        pbLoading = findViewById(R.id.pbLoading);
        controlsOverlay = findViewById(R.id.controlsOverlay);
        topBar = findViewById(R.id.topBar);
        bottomBar = findViewById(R.id.bottomBar);

        btnBack = findViewById(R.id.btnBack);
        tvVideoTitle = findViewById(R.id.tvVideoTitle);
        btnBgAudio = findViewById(R.id.btnBgAudio);
        btnRepeat = findViewById(R.id.btnRepeat);
        btnCC = findViewById(R.id.btnCC);
        btnMore = findViewById(R.id.btnMore);

        btnPrev = findViewById(R.id.btnPrev);
        btnPlayPause = findViewById(R.id.btnPlayPause);
        btnNext = findViewById(R.id.btnNext);

        tvCurrentTime = findViewById(R.id.tvCurrentTime);
        seekBar = findViewById(R.id.seekBar);
        tvTotalTime = findViewById(R.id.tvTotalTime);

        btnScreenshot = findViewById(R.id.btnScreenshot);
        btnGif = findViewById(R.id.btnGif);
        btnAspect = findViewById(R.id.btnAspect);
        btnPip = findViewById(R.id.btnPip);
        btnSpeed = findViewById(R.id.btnSpeed);
        btnRotate = findViewById(R.id.btnRotate);
        btnLock = findViewById(R.id.btnLock);
        btnUnlock = findViewById(R.id.btnUnlock);
    }

    private void applyCutoutSafeInsets() {
        final float density = getResources().getDisplayMetrics().density;
        final int baseTopSide = (int) (16 * density);
        final int baseTopPad = (int) (14 * density);
        final int baseTopBottom = (int) (22 * density);
        final int baseBottomSide = (int) (14 * density);
        final int baseBottomPad = (int) (16 * density);

        playerRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            int safeLeft = 0, safeRight = 0, safeTop = 0, safeBottom = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                DisplayCutout cutout = insets.getDisplayCutout();
                if (cutout != null) {
                    safeLeft = cutout.getSafeInsetLeft();
                    safeRight = cutout.getSafeInsetRight();
                    safeTop = cutout.getSafeInsetTop();
                    safeBottom = cutout.getSafeInsetBottom();
                }
            }
            topBar.setPadding(
                    baseTopSide + safeLeft,
                    baseTopPad + Math.min(safeTop, (int) (28 * density)),
                    baseTopSide + safeRight,
                    baseTopBottom
            );
            bottomBar.setPadding(
                    baseBottomSide + safeLeft,
                    baseBottomPad,
                    baseBottomSide + safeRight,
                    baseBottomPad + Math.min(safeBottom, (int) (24 * density))
            );
            return insets;
        });
    }

    private void parseIntent(Intent intent) {
        if (intent == null) {
            finish();
            return;
        }
        ArrayList<String> uris = intent.getStringArrayListExtra(EXTRA_VIDEO_URIS);
        ArrayList<String> titles = intent.getStringArrayListExtra(EXTRA_VIDEO_TITLES);
        ArrayList<String> paths = intent.getStringArrayListExtra(EXTRA_VIDEO_PATHS);
        folderId = intent.getStringExtra(EXTRA_FOLDER_ID);
        folderName = intent.getStringExtra(EXTRA_FOLDER_NAME);
        if (folderId == null) folderId = "";
        if (folderName == null) folderName = "";
        forceStartZeroFirstLoad = intent.getBooleanExtra(EXTRA_FORCE_START_ZERO, false);

        if (uris != null && !uris.isEmpty()) {
            playlistUris = uris;
            playlistTitles = (titles != null && titles.size() == uris.size()) ? titles : new ArrayList<>();
            playlistPaths = (paths != null && paths.size() == uris.size()) ? paths : new ArrayList<>();
            currentIndex = Math.max(0, Math.min(intent.getIntExtra(EXTRA_CURRENT_INDEX, 0), playlistUris.size() - 1));
        } else if (intent.getData() != null) {
            Uri uri = intent.getData();
            playlistUris = new ArrayList<>();
            playlistUris.add(uri.toString());
            playlistTitles = new ArrayList<>();
            playlistTitles.add(resolveDisplayName(uri));
            playlistPaths = new ArrayList<>();
            playlistPaths.add("");
            currentIndex = 0;
        } else {
            finish();
        }
    }

    private String resolveDisplayName(Uri uri) {
        if (uri == null) return "Video";
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.isEmpty()) {
                    int dot = name.lastIndexOf('.');
                    return dot > 0 ? name.substring(0, dot) : name;
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        if (last != null) {
            int slash = last.lastIndexOf('/');
            if (slash >= 0) last = last.substring(slash + 1);
            int dot = last.lastIndexOf('.');
            return dot > 0 ? last.substring(0, dot) : last;
        }
        return "Video";
    }

    private void setupControls() {
        btnBack.setOnClickListener(v -> finishAndReturnToFolder());

        btnPlayPause.setOnClickListener(v -> {
            animateButtonPop(v);
            togglePlayPause();
            scheduleAutoHide();
        });

        btnPrev.setOnClickListener(v -> {
            animateButtonPop(v);
            playPrevious();
            scheduleAutoHide();
        });

        btnNext.setOnClickListener(v -> {
            animateButtonPop(v);
            playNext();
            scheduleAutoHide();
        });

        btnBgAudio.setOnClickListener(v -> {
            boolean next = !prefs.isBackgroundPlayEnabled();
            prefs.setBackgroundPlayEnabled(next);
            updateBgAudioUi();
            if (next) ensureNotificationPermissionIfNeeded();
            showStatusPill(getString(next ? R.string.bg_audio_on : R.string.bg_audio_off));
            scheduleAutoHide();
        });

        btnBgAudio.setOnLongClickListener(v -> {
            prefs.setBackgroundPlayEnabled(true);
            updateBgAudioUi();
            listenInBackgroundNow();
            return true;
        });

        btnRepeat.setOnClickListener(v -> {
            repeatMode = (repeatMode + 1) % 3;
            prefs.setRepeatMode(repeatMode);
            updateRepeatUi();
            int resId = repeatMode == PlaybackPrefs.REPEAT_ONE
                    ? R.string.repeat_one
                    : (repeatMode == PlaybackPrefs.REPEAT_NEXT_IN_FOLDER ? R.string.repeat_next : R.string.repeat_off);
            showStatusPill(getString(resId));
            scheduleAutoHide();
        });

        btnCC.setOnClickListener(v -> {
            if (subtitleCues.isEmpty()) {
                pickSubtitleFile();
            } else {
                subtitlesEnabled = !subtitlesEnabled;
                updateCcUi();
                showStatusPill(getString(subtitlesEnabled ? R.string.subtitles_loaded : R.string.subtitles_off));
                if (!subtitlesEnabled) tvSubtitles.setVisibility(View.GONE);
            }
            scheduleAutoHide();
        });

        btnCC.setOnLongClickListener(v -> {
            pickSubtitleFile();
            return true;
        });

        btnMore.setOnClickListener(v -> showMoreMenu());

        btnScreenshot.setOnClickListener(v -> {
            animateButtonPop(v);
            captureScreenshot();
            scheduleAutoHide();
        });

        btnGif.setOnClickListener(v -> {
            animateButtonPop(v);
            showGifDurationPicker();
            scheduleAutoHide();
        });

        btnAspect.setOnClickListener(v -> {
            pinchZoom = 1.0f;
            aspectMode = (aspectMode + 1) % 5;
            applyVideoTransform();
            showStatusPill(getAspectLabel(aspectMode));
            scheduleAutoHide();
        });

        btnPip.setOnClickListener(v -> enterPipIfSupported());

        btnSpeed.setOnClickListener(v -> {
            speedIndex = (speedIndex + 1) % SPEED_STEPS.length;
            applyPlaybackSpeed();
            showStatusPill(formatSpeed(SPEED_STEPS[speedIndex]));
            scheduleAutoHide();
        });

        btnSpeed.setOnLongClickListener(v -> {
            showSpeedDialog();
            return true;
        });

        btnRotate.setOnClickListener(v -> {
            toggleOrientation();
            scheduleAutoHide();
        });

        btnLock.setOnClickListener(v -> setScreenLocked(true));
        btnUnlock.setOnClickListener(v -> setScreenLocked(false));

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && isPrepared && mediaPlayer != null) {
                    int dur = sb.getMax();
                    tvCurrentTime.setText(VideoItem.formatDuration(progress));
                    showScrubHud(progress, dur, progress - seekStartMs);

                    long now = System.currentTimeMillis();
                    if (now - lastLiveSeekTime >= LIVE_SEEK_THROTTLE_MS) {
                        lastLiveSeekTime = now;
                        seekMediaFast(progress);
                    }
                    updateSubtitleForPosition(progress);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                isSeekingBar = true;
                seekStartMs = sb.getProgress();
                handler.removeCallbacks(hideControlsRunnable);
                handler.removeCallbacks(hideHudRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                isSeekingBar = false;
                seekMediaExact(sb.getProgress());
                handler.postDelayed(hideHudRunnable, 350);
                scheduleAutoHide();
            }
        });
    }

    private void animateButtonPop(View v) {
        v.animate().scaleX(0.86f).scaleY(0.86f).setDuration(75)
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(110).start())
                .start();
    }

    private void setupGestureHandling() {
        scaleGestureDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                if (isLocked) return false;
                activeGesture = GESTURE_PINCH;
                cancelHold2xIfActive();
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                if (isLocked) return false;
                pinchZoom = SeekCalculator.clampFloat(pinchZoom * detector.getScaleFactor(), 0.75f, 3.0f);
                applyVideoTransform();
                showStatusPill(Math.round(pinchZoom * 100f) + "%");
                return true;
            }
        });

        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (isLocked) {
                    btnUnlock.setVisibility(View.VISIBLE);
                    handler.removeCallbacks(hideUnlockBtnRunnable);
                    handler.postDelayed(hideUnlockBtnRunnable, 3000);
                } else {
                    setControlsVisible(!controlsVisible);
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (isLocked || !isPrepared || mediaPlayer == null) return true;
                float w = playerRoot.getWidth();
                float x = e.getX();
                int stepSec = prefs.getDoubleTapSeconds();
                if (x < w * 0.35f) {
                    performDoubleTapSeek(-stepSec);
                } else if (x > w * 0.65f) {
                    performDoubleTapSeek(stepSec);
                } else {
                    togglePlayPause();
                }
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (isLocked || activeGesture != GESTURE_NONE || !isPlayingSafe()) return;
                // Hold-for-2x Speed!
                isHolding2x = true;
                applyPlaybackSpeedOverride(2.0f);
                tvHold2xBadge.setVisibility(View.VISIBLE);
            }
        });

        View touchTarget = findViewById(R.id.videoContainer);
        touchTarget.setOnTouchListener((v, event) -> handlePlayerTouch(event));
    }

    private boolean handlePlayerTouch(MotionEvent event) {
        if (!isLocked) {
            scaleGestureDetector.onTouchEvent(event);
        }
        gestureDetector.onTouchEvent(event);
        if (isLocked) return true;

        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                activeGesture = GESTURE_NONE;
                if (isPrepared && mediaPlayer != null) {
                    try {
                        seekStartMs = mediaPlayer.getCurrentPosition();
                        seekTargetMs = seekStartMs;
                    } catch (Exception ignored) {
                    }
                }
                startBrightness = getCurrentBrightness();
                startVolume = audioManager != null ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                return true;

            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() > 1 || activeGesture == GESTURE_PINCH) {
                    cancelHold2xIfActive();
                    return true;
                }
                if (isHolding2x) return true;

                float dx = event.getX() - downX;
                float dy = event.getY() - downY;

                if (activeGesture == GESTURE_NONE) {
                    float edgeMargin = 32f * getResources().getDisplayMetrics().density;
                    if (downY < edgeMargin || downY > playerRoot.getHeight() - edgeMargin) {
                        return true;
                    }
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                        if (isPrepared && mediaPlayer != null && mediaPlayer.getDuration() > 0) {
                            activeGesture = GESTURE_SEEK;
                            handler.removeCallbacks(hideControlsRunnable);
                            handler.removeCallbacks(hideHudRunnable);
                        }
                    } else if (Math.abs(dy) > touchSlop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        activeGesture = (downX < playerRoot.getWidth() * 0.5f)
                                ? GESTURE_BRIGHTNESS
                                : GESTURE_VOLUME;
                        handler.removeCallbacks(hideHudRunnable);
                    }
                }

                if (activeGesture == GESTURE_SEEK) {
                    handleHorizontalSwipeSeek(dx);
                } else if (activeGesture == GESTURE_BRIGHTNESS) {
                    handleBrightnessSwipe(-dy);
                } else if (activeGesture == GESTURE_VOLUME) {
                    handleVolumeSwipe(-dy);
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                cancelHold2xIfActive();
                if (activeGesture == GESTURE_SEEK) {
                    seekMediaExact(seekTargetMs);
                    handler.removeCallbacks(hideHudRunnable);
                    handler.postDelayed(hideHudRunnable, 420);
                    scheduleAutoHide();
                } else if (activeGesture == GESTURE_BRIGHTNESS || activeGesture == GESTURE_VOLUME) {
                    if (activeGesture == GESTURE_BRIGHTNESS && prefs.isRememberBrightness()) {
                        prefs.setSavedBrightness(getCurrentBrightness());
                    }
                    handler.removeCallbacks(hideHudRunnable);
                    handler.postDelayed(hideHudRunnable, 550);
                }
                activeGesture = GESTURE_NONE;
                return true;
        }
        return true;
    }

    private void cancelHold2xIfActive() {
        if (isHolding2x) {
            isHolding2x = false;
            tvHold2xBadge.setVisibility(View.GONE);
            applyPlaybackSpeed();
        }
    }

    private void handleHorizontalSwipeSeek(float dx) {
        if (!isPrepared || mediaPlayer == null) return;
        int duration;
        try {
            duration = mediaPlayer.getDuration();
        } catch (Exception e) {
            return;
        }
        if (duration <= 0) return;

        SeekCalculator.SeekResult res = SeekCalculator.computeHorizontalSeek(
                seekStartMs,
                duration,
                dx,
                playerRoot.getWidth(),
                prefs.getSwipeSensitivity()
        );
        seekTargetMs = res.targetMs;

        showScrubHud(seekTargetMs, duration, res.deltaMs);

        seekBar.setMax(duration);
        seekBar.setProgress((int) seekTargetMs);
        tvCurrentTime.setText(VideoItem.formatDuration(seekTargetMs));
        updateSubtitleForPosition(seekTargetMs);

        long now = System.currentTimeMillis();
        if (now - lastLiveSeekTime >= LIVE_SEEK_THROTTLE_MS) {
            lastLiveSeekTime = now;
            seekMediaFast(seekTargetMs);
        }
    }

    private void showScrubHud(long targetMs, long durationMs, long deltaMs) {
        ivHudIcon.setVisibility(View.GONE);
        pbHudLevel.setVisibility(View.GONE);
        tvHudPrimary.setText(VideoItem.formatDuration(targetMs) + " / " + VideoItem.formatDuration(durationMs));
        tvHudSecondary.setText(SeekCalculator.formatSignedDelta(deltaMs));
        tvHudSecondary.setVisibility(View.VISIBLE);
        gestureHud.setVisibility(View.VISIBLE);

        // Request async crisp video thumbnail preview for the target timestamp
        framePreviewExtractor.requestFrame(targetMs, bmp -> {
            if (gestureHud.getVisibility() == View.VISIBLE && bmp != null && !bmp.isRecycled()) {
                ivSeekPreview.setImageBitmap(bmp);
                framePreviewBox.setVisibility(View.VISIBLE);
            }
        });
    }

    private void handleBrightnessSwipe(float dyUp) {
        float height = Math.max(1f, playerRoot.getHeight() * 0.65f);
        float newBrightness = SeekCalculator.clampFloat(startBrightness + (dyUp / height), 0.02f, 1.0f);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = newBrightness;
        getWindow().setAttributes(lp);

        int pct = Math.round(newBrightness * 100f);
        framePreviewBox.setVisibility(View.GONE);
        ivHudIcon.setImageResource(R.drawable.ic_brightness);
        ivHudIcon.setVisibility(View.VISIBLE);
        tvHudPrimary.setText(pct + "%");
        tvHudSecondary.setVisibility(View.GONE);
        pbHudLevel.setProgress(pct);
        pbHudLevel.setVisibility(View.VISIBLE);
        gestureHud.setVisibility(View.VISIBLE);
    }

    private void handleVolumeSwipe(float dyUp) {
        if (audioManager == null) return;
        float height = Math.max(1f, playerRoot.getHeight() * 0.65f);
        int deltaVol = Math.round((dyUp / height) * maxVolume);
        int newVol = Math.max(0, Math.min(maxVolume, startVolume + deltaVol));
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0);
        showVolumeHud(newVol);
    }

    private void showVolumeHud(int vol) {
        int pct = Math.round((vol * 100f) / maxVolume);
        String label = boostLevelIdx > 0 ? (pct + "% (+Boost)") : (pct + "%");
        framePreviewBox.setVisibility(View.GONE);
        ivHudIcon.setImageResource(R.drawable.ic_volume);
        ivHudIcon.setVisibility(View.VISIBLE);
        tvHudPrimary.setText(label);
        tvHudSecondary.setVisibility(View.GONE);
        pbHudLevel.setProgress(pct);
        pbHudLevel.setVisibility(View.VISIBLE);
        gestureHud.setVisibility(View.VISIBLE);
    }

    private float getCurrentBrightness() {
        float b = getWindow().getAttributes().screenBrightness;
        if (b >= 0f) return b;
        try {
            int sys = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            return SeekCalculator.clampFloat(sys / 255f, 0.05f, 1.0f);
        } catch (Exception ignored) {
            return 0.5f;
        }
    }

    private void performDoubleTapSeek(int deltaSeconds) {
        if (!isPrepared || mediaPlayer == null) return;
        try {
            int cur = mediaPlayer.getCurrentPosition();
            int dur = mediaPlayer.getDuration();
            long target = SeekCalculator.clamp(cur + deltaSeconds * 1000L, 0, dur);
            seekMediaExact(target);
            seekBar.setProgress((int) target);
            tvCurrentTime.setText(VideoItem.formatDuration(target));
            updateSubtitleForPosition(target);

            int dir = deltaSeconds > 0 ? 1 : -1;
            if (lastDoubleTapDir == dir) {
                accumulatedDoubleTapSec += Math.abs(deltaSeconds);
            } else {
                lastDoubleTapDir = dir;
                accumulatedDoubleTapSec = Math.abs(deltaSeconds);
            }

            if (dir < 0) {
                doubleTapRight.setVisibility(View.GONE);
                tvDoubleTapLeft.setText("« -" + accumulatedDoubleTapSec + "s");
                doubleTapLeft.setVisibility(View.VISIBLE);
                doubleTapLeft.setAlpha(1f);
            } else {
                doubleTapLeft.setVisibility(View.GONE);
                tvDoubleTapRight.setText("+" + accumulatedDoubleTapSec + "s »");
                doubleTapRight.setVisibility(View.VISIBLE);
                doubleTapRight.setAlpha(1f);
            }
            handler.removeCallbacks(hideDoubleTapRunnable);
            handler.postDelayed(hideDoubleTapRunnable, 750);
        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (audioManager != null && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            int dir = (keyCode == KeyEvent.KEYCODE_VOLUME_UP) ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0);
            int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
            showVolumeHud(cur);
            handler.removeCallbacks(hideHudRunnable);
            handler.postDelayed(hideHudRunnable, 900);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void seekMediaFast(long ms) {
        if (!isPrepared || mediaPlayer == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                mediaPlayer.seekTo(ms, MediaPlayer.SEEK_CLOSEST_SYNC);
            } else {
                mediaPlayer.seekTo((int) ms);
            }
        } catch (Exception ignored) {
        }
    }

    private void seekMediaExact(long ms) {
        if (!isPrepared || mediaPlayer == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                mediaPlayer.seekTo(ms, MediaPlayer.SEEK_CLOSEST);
            } else {
                mediaPlayer.seekTo((int) ms);
            }
        } catch (Exception ignored) {
        }
    }

    // --- SurfaceTextureListener ---
    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
        surface = new Surface(st);
        if (mediaPlayer == null) {
            loadVideoAt(currentIndex);
        } else {
            mediaPlayer.setSurface(surface);
            applyVideoTransform();
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
        applyVideoTransform();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        if (mediaPlayer != null) {
            try { mediaPlayer.setSurface(null); } catch (Exception ignored) {}
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {}

    // --- MediaSession, AudioFocus & Receivers ---
    private void setupMediaSession() {
        try {
            mediaSession = new MediaSession(this, "CinemaPlayerSession");
            mediaSession.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { if (!isPlayingSafe()) togglePlayPause(); }
                @Override public void onPause() { if (isPlayingSafe()) togglePlayPause(); }
                @Override public void onSkipToNext() { playNext(); }
                @Override public void onSkipToPrevious() { playPrevious(); }
            });
            mediaSession.setActive(true);
        } catch (Exception ignored) {
        }
    }

    private void updateMediaSessionState(boolean playing) {
        if (mediaSession == null) return;
        try {
            long pos = (isPrepared && mediaPlayer != null) ? mediaPlayer.getCurrentPosition() : 0;
            PlaybackState state = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, SPEED_STEPS[speedIndex])
                    .build();
            mediaSession.setPlaybackState(state);
        } catch (Exception ignored) {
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
                        .setOnAudioFocusChangeListener(audioFocusListener)
                        .build();
                audioManager.requestAudioFocus(audioFocusRequest);
            } else {
                audioManager.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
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
                audioManager.abandonAudioFocus(audioFocusListener);
            }
        } catch (Exception ignored) {
        }
    }

    private void registerReceivers() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        filter.addAction(ACTION_PIP_CONTROL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyAndPipReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(noisyAndPipReceiver, filter);
        }
        receiversRegistered = true;
    }

    // --- MediaPlayer Loading & Playlist ---
    private void loadVideoAt(int index) {
        if (playlistUris.isEmpty()) return;
        saveCurrentPosition();
        releasePlayer();

        currentIndex = Math.max(0, Math.min(index, playlistUris.size() - 1));
        String uriStr = playlistUris.get(currentIndex);
        String title = (currentIndex < playlistTitles.size()) ? playlistTitles.get(currentIndex) : resolveDisplayName(Uri.parse(uriStr));
        String path = (currentIndex < playlistPaths.size()) ? playlistPaths.get(currentIndex) : "";

        abPointAMs = -1L;
        abPointBMs = -1L;
        pinchZoom = 1.0f;
        subtitleSyncOffsetMs = 0L;
        updateActiveModeBadge();

        tvVideoTitle.setText(title);
        btnPrev.setAlpha(playlistUris.size() > 1 ? 1.0f : 0.45f);
        btnNext.setAlpha(playlistUris.size() > 1 ? 1.0f : 0.45f);
        pbLoading.setVisibility(View.VISIBLE);
        tvSubtitles.setVisibility(View.GONE);
        subtitleCues.clear();
        updateCcUi();

        framePreviewExtractor.setVideoUri(uriStr);
        tryAutoLoadSidecarSubtitle(path);

        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            mediaPlayer.setDataSource(this, Uri.parse(uriStr));
            if (surface != null) {
                mediaPlayer.setSurface(surface);
            }
            mediaPlayer.setOnPreparedListener(mp -> {
                isPrepared = true;
                pbLoading.setVisibility(View.GONE);
                videoWidth = mp.getVideoWidth();
                videoHeight = mp.getVideoHeight();
                if (prefs.isAutoOrientation() && !userManuallyRotated && videoWidth > 0 && videoHeight > 0) {
                    if (videoWidth > videoHeight * 1.15f) {
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                    } else if (videoHeight > videoWidth * 1.15f) {
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
                    }
                }
                applyVideoTransform();

                int dur = mp.getDuration();
                seekBar.setMax(Math.max(0, dur));
                tvTotalTime.setText(VideoItem.formatDuration(dur));

                boolean shouldResume = prefs.isResumeEnabled() && !forceStartZeroFirstLoad;
                forceStartZeroFirstLoad = false;
                long resumeTargetMs = 0L;
                if (shouldResume) {
                    long resumeMs = prefs.getPosition(uriStr);
                    if (resumeMs > 500 && dur > 0 && resumeMs < dur - 1000) {
                        resumeTargetMs = resumeMs;
                        seekMediaExact(resumeMs);
                        seekBar.setProgress((int) resumeMs);
                        tvCurrentTime.setText(VideoItem.formatDuration(resumeMs));
                    }
                }

                attachLoudnessEnhancer(mp.getAudioSessionId());
                applyPlaybackSpeed();
                requestAudioFocus();
                mp.start();
                if (resumeTargetMs > 500) {
                    final long targetFinal = resumeTargetMs;
                    showStatusPill("▶ " + VideoItem.formatDuration(targetFinal));
                    // Guard against codecs that reset position to 0 on initial start()
                    handler.postDelayed(() -> {
                        if (isPrepared && mediaPlayer != null) {
                            try {
                                if (mediaPlayer.getCurrentPosition() < targetFinal - 1500) {
                                    seekMediaExact(targetFinal);
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    }, 180);
                }
                updatePlayPauseIcon(true);
                handler.removeCallbacks(progressUpdater);
                handler.post(progressUpdater);
                scheduleAutoHide();
            });

            mediaPlayer.setOnVideoSizeChangedListener((mp, w, h) -> {
                videoWidth = w;
                videoHeight = h;
                applyVideoTransform();
            });

            mediaPlayer.setOnCompletionListener(mp -> {
                prefs.savePosition(uriStr, 0, mp.getDuration());
                if (sleepAtEndOfVideo) {
                    sleepAtEndOfVideo = false;
                    updateActiveModeBadge();
                    updatePlayPauseIcon(false);
                    setControlsVisible(true);
                    return;
                }
                if (repeatMode == PlaybackPrefs.REPEAT_ONE) {
                    seekMediaExact(0);
                    mp.start();
                    updatePlayPauseIcon(true);
                } else if (repeatMode == PlaybackPrefs.REPEAT_NEXT_IN_FOLDER && currentIndex + 1 < playlistUris.size()) {
                    loadVideoAt(currentIndex + 1);
                } else {
                    updatePlayPauseIcon(false);
                    setControlsVisible(true);
                }
            });

            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                pbLoading.setVisibility(View.GONE);
                showStatusPill("Cannot play this video format");
                return true;
            });

            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            pbLoading.setVisibility(View.GONE);
            showStatusPill("Unable to open video");
        }
    }

    private void attachLoudnessEnhancer(int audioSessionId) {
        releaseLoudnessEnhancer();
        if (audioSessionId == 0) return;
        try {
            loudnessEnhancer = new LoudnessEnhancer(audioSessionId);
            applyAudioBoost();
        } catch (Exception ignored) {
            loudnessEnhancer = null;
        }
    }

    private void applyAudioBoost() {
        if (loudnessEnhancer == null) return;
        try {
            int gain = BOOST_GAIN_MB[boostLevelIdx];
            loudnessEnhancer.setTargetGain(gain);
            loudnessEnhancer.setEnabled(gain > 0);
        } catch (Exception ignored) {
        }
    }

    private void releaseLoudnessEnhancer() {
        if (loudnessEnhancer != null) {
            try { loudnessEnhancer.release(); } catch (Exception ignored) {}
            loudnessEnhancer = null;
        }
    }

    private void playPrevious() {
        if (isPrepared && mediaPlayer != null) {
            try {
                if (mediaPlayer.getCurrentPosition() > 3500 && playlistUris.size() <= 1) {
                    seekMediaExact(0);
                    return;
                }
            } catch (Exception ignored) {
            }
        }
        if (playlistUris.size() > 1) {
            loadVideoAt((currentIndex - 1 + playlistUris.size()) % playlistUris.size());
        } else {
            seekMediaExact(0);
        }
    }

    private void playNext() {
        if (playlistUris.size() > 1) {
            loadVideoAt((currentIndex + 1) % playlistUris.size());
        } else {
            seekMediaExact(0);
        }
    }

    private void togglePlayPause() {
        if (!isPrepared || mediaPlayer == null) return;
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
                updatePlayPauseIcon(false);
                handler.removeCallbacks(hideControlsRunnable);
            } else {
                requestAudioFocus();
                mediaPlayer.start();
                applyPlaybackSpeed();
                updatePlayPauseIcon(true);
                scheduleAutoHide();
            }
        } catch (Exception ignored) {
        }
    }

    private boolean isPlayingSafe() {
        try {
            return isPrepared && mediaPlayer != null && mediaPlayer.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    private void updatePlayPauseIcon(boolean playing) {
        btnPlayPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        updateMediaSessionState(playing);
        updatePipParamsIfSupported(playing);
    }

    private void applyPlaybackSpeed() {
        float speed = SPEED_STEPS[speedIndex];
        btnSpeed.setText(formatSpeed(speed));
        applyPlaybackSpeedOverride(speed);
    }

    private void applyPlaybackSpeedOverride(float speed) {
        if (isPrepared && mediaPlayer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                boolean playing = mediaPlayer.isPlaying();
                PlaybackParams params = mediaPlayer.getPlaybackParams();
                params.setSpeed(speed);
                mediaPlayer.setPlaybackParams(params);
                if (!playing) mediaPlayer.pause();
            } catch (Exception ignored) {
            }
        }
    }

    private String formatSpeed(float speed) {
        if (speed == (int) speed) return String.format(Locale.US, "%.1fx", speed);
        return String.format(Locale.US, "%sx", speed);
    }

    private String getAspectLabel(int mode) {
        switch (mode) {
            case SeekCalculator.ASPECT_CROP: return getString(R.string.aspect_crop);
            case SeekCalculator.ASPECT_STRETCH: return getString(R.string.aspect_stretch);
            case SeekCalculator.ASPECT_16_9: return getString(R.string.aspect_16_9);
            case SeekCalculator.ASPECT_ORIGINAL: return getString(R.string.aspect_original);
            default: return getString(R.string.aspect_fit);
        }
    }

    private void applyVideoTransform() {
        int viewW = videoSurface.getWidth();
        int viewH = videoSurface.getHeight();
        if (videoWidth <= 0 || videoHeight <= 0 || viewW <= 0 || viewH <= 0) return;

        SeekCalculator.ScaleResult sc = SeekCalculator.computeTransformScale(
                videoWidth, videoHeight, viewW, viewH, aspectMode, pinchZoom
        );
        Matrix matrix = new Matrix();
        matrix.setScale(sc.scaleX, sc.scaleY, viewW / 2f, viewH / 2f);
        videoSurface.setTransform(matrix);
    }

    // --- Controls Visibility, Lock, Orientation, PiP ---
    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        controlsOverlay.animate().cancel();
        if (visible) {
            controlsOverlay.setVisibility(View.VISIBLE);
            controlsOverlay.animate().alpha(1f).setDuration(180).start();
            scheduleAutoHide();
        } else {
            controlsOverlay.animate().alpha(0f).setDuration(180)
                    .withEndAction(() -> {
                        if (!controlsVisible) controlsOverlay.setVisibility(View.GONE);
                    }).start();
        }
        updateSubtitleMargin();
    }

    private void updateSubtitleMargin() {
        FrameLayoutMarginHelper.setBottomMargin(
                tvSubtitles,
                (int) ((controlsVisible ? 114 : 22) * getResources().getDisplayMetrics().density)
        );
    }

    private void scheduleAutoHide() {
        handler.removeCallbacks(hideControlsRunnable);
        if (isPlayingSafe()) {
            handler.postDelayed(hideControlsRunnable, AUTO_HIDE_DELAY_MS);
        }
    }

    private void setScreenLocked(boolean locked) {
        isLocked = locked;
        if (locked) {
            controlsOverlay.setVisibility(View.GONE);
            controlsVisible = false;
            btnUnlock.setVisibility(View.VISIBLE);
            handler.removeCallbacks(hideUnlockBtnRunnable);
            handler.postDelayed(hideUnlockBtnRunnable, 2500);
            showStatusPill(getString(R.string.screen_locked));
        } else {
            btnUnlock.setVisibility(View.GONE);
            setControlsVisible(true);
            showStatusPill(getString(R.string.screen_unlocked));
        }
        updateSubtitleMargin();
    }

    private void toggleOrientation() {
        userManuallyRotated = true;
        int cur = getResources().getConfiguration().orientation;
        if (cur == Configuration.ORIENTATION_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            showStatusPill("Portrait");
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            showStatusPill("Landscape");
        }
    }

    private PictureInPictureParams buildPipParams(boolean playing) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null;
        int w = videoWidth > 0 ? videoWidth : 16;
        int h = videoHeight > 0 ? videoHeight : 9;
        float ratio = (float) w / (float) h;
        if (ratio > 2.3f) { w = 23; h = 10; }
        else if (ratio < 0.45f) { w = 10; h = 22; }

        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createPipAction(R.drawable.ic_prev, "Previous", PIP_CMD_PREV));
        actions.add(createPipAction(playing ? R.drawable.ic_pause : R.drawable.ic_play,
                playing ? "Pause" : "Play", PIP_CMD_PLAY_PAUSE));
        actions.add(createPipAction(R.drawable.ic_next, "Next", PIP_CMD_NEXT));

        return new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(w, h))
                .setActions(actions)
                .build();
    }

    private RemoteAction createPipAction(int iconRes, String title, int cmd) {
        Intent i = new Intent(ACTION_PIP_CONTROL).setPackage(getPackageName()).putExtra(EXTRA_PIP_CMD, cmd);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(this, cmd, i, flags);
        return new RemoteAction(Icon.createWithResource(this, iconRes), title, title, pi);
    }

    private void updatePipParamsIfSupported(boolean playing) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                PictureInPictureParams params = buildPipParams(playing);
                if (params != null) setPictureInPictureParams(params);
            } catch (Exception ignored) {
            }
        }
    }

    private void enterPipIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                PictureInPictureParams params = buildPipParams(isPlayingSafe());
                if (params != null) enterPictureInPictureMode(params);
            } catch (Exception e) {
                showStatusPill(getString(R.string.pip_not_supported));
            }
        } else {
            showStatusPill(getString(R.string.pip_not_supported));
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) {
            controlsOverlay.setVisibility(View.GONE);
            gestureHud.setVisibility(View.GONE);
            btnUnlock.setVisibility(View.GONE);
        } else {
            setControlsVisible(true);
        }
        videoSurface.post(this::applyVideoTransform);
    }

    // --- Subtitles (Auto-detect, External Pick, Style & Sync Offset) ---
    private void tryAutoLoadSidecarSubtitle(String videoFilePath) {
        if (videoFilePath == null || videoFilePath.isEmpty()) return;
        int dot = videoFilePath.lastIndexOf('.');
        if (dot <= 0) return;
        String base = videoFilePath.substring(0, dot);
        String[] candidates = {base + ".srt", base + ".vtt", base + ".ass", base + ".ssa"};
        bgExecutor.execute(() -> {
            for (String candidate : candidates) {
                File f = new File(candidate);
                if (f.exists() && f.canRead()) {
                    try (InputStream in = new FileInputStream(f)) {
                        List<SubtitleParser.Cue> parsed = SubtitleParser.parse(in);
                        if (!parsed.isEmpty()) {
                            handler.post(() -> {
                                subtitleCues = parsed;
                                subtitlesEnabled = true;
                                updateCcUi();
                            });
                            return;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        });
    }

    private void pickSubtitleFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_PICK_SUBTITLE);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_SUBTITLE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri subUri = data.getData();
            bgExecutor.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(subUri)) {
                    List<SubtitleParser.Cue> parsed = SubtitleParser.parse(in);
                    handler.post(() -> {
                        if (!parsed.isEmpty()) {
                            subtitleCues = parsed;
                            subtitlesEnabled = true;
                            updateCcUi();
                            showStatusPill(getString(R.string.subtitles_loaded));
                        } else {
                            showStatusPill(getString(R.string.no_subtitle_cues));
                        }
                    });
                } catch (Exception e) {
                    handler.post(() -> showStatusPill(getString(R.string.no_subtitle_cues)));
                }
            });
        }
    }

    private void updateSubtitleForPosition(long posMs) {
        if (!subtitlesEnabled || subtitleCues.isEmpty()) {
            tvSubtitles.setVisibility(View.GONE);
            return;
        }
        String text = SubtitleParser.findCueText(subtitleCues, posMs, subtitleSyncOffsetMs);
        if (text != null && !text.isEmpty()) {
            tvSubtitles.setText(text);
            tvSubtitles.setVisibility(View.VISIBLE);
        } else {
            tvSubtitles.setVisibility(View.GONE);
        }
    }

    private void applySubtitleStyle() {
        tvSubtitles.setTextSize(SUBTITLE_SIZES[subtitleSizeIdx]);
        tvSubtitles.setBackgroundResource(subtitleBoxBg ? R.drawable.bg_subtitle_box : 0);
    }

    private void updateCcUi() {
        btnCC.setTextColor((!subtitleCues.isEmpty() && subtitlesEnabled) ? 0xFF60A5FA : 0xFFFFFFFF);
    }

    private void updateRepeatUi() {
        if (repeatMode == PlaybackPrefs.REPEAT_ONE) {
            btnRepeat.setColorFilter(0xFF60A5FA);
            btnRepeat.setAlpha(1.0f);
        } else if (repeatMode == PlaybackPrefs.REPEAT_NEXT_IN_FOLDER) {
            btnRepeat.clearColorFilter();
            btnRepeat.setAlpha(1.0f);
        } else {
            btnRepeat.clearColorFilter();
            btnRepeat.setAlpha(0.5f);
        }
    }

    // --- Screenshot & GIF Capture ---
    private void captureScreenshot() {
        Bitmap bmp;
        if (videoWidth > 0 && videoHeight > 0) {
            int maxDim = 1920;
            int tw = videoWidth;
            int th = videoHeight;
            if (tw > maxDim || th > maxDim) {
                float scale = (float) maxDim / Math.max(tw, th);
                tw = Math.max(1, Math.round(tw * scale));
                th = Math.max(1, Math.round(th * scale));
            }
            bmp = videoSurface.getBitmap(tw, th);
        } else {
            bmp = videoSurface.getBitmap();
        }
        if (bmp == null) {
            showStatusPill(getString(R.string.screenshot_failed));
            return;
        }
        bgExecutor.execute(() -> {
            String filename = "CinemaShot_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png";
            boolean ok = saveImageToPictures(filename, "image/png", out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out));
            bmp.recycle();
            handler.post(() -> showStatusPill(getString(ok ? R.string.screenshot_saved : R.string.screenshot_failed)));
        });
    }

    private void showGifDurationPicker() {
        if (isCreatingGif || !isPrepared || mediaPlayer == null) return;
        String[] options = {"3s GIF", "5s GIF"};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("GIF")
                .setItems(options, (d, which) -> captureAnimatedGif(which == 0 ? 3000L : 5000L))
                .show();
    }

    private void captureAnimatedGif(long requestedClipMs) {
        if (isCreatingGif || !isPrepared || mediaPlayer == null || playlistUris.isEmpty()) return;
        isCreatingGif = true;
        final String uriStr = playlistUris.get(currentIndex);
        final long startMs;
        final long durationMs;
        try {
            startMs = mediaPlayer.getCurrentPosition();
            durationMs = mediaPlayer.getDuration();
        } catch (Exception e) {
            isCreatingGif = false;
            return;
        }
        showStatusPill(getString(R.string.gif_creating));

        bgExecutor.execute(() -> {
            boolean success = false;
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(this, Uri.parse(uriStr));
                long clipLengthMs = Math.min(requestedClipMs, Math.max(800L, durationMs - startMs));
                int frameStepMs = 150;
                int frameCount = (int) Math.max(4, Math.min(34, clipLengthMs / frameStepMs));

                String filename = "CinemaGif_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".gif";
                success = saveImageToPictures(filename, "image/gif", out -> {
                    AnimatedGifEncoder encoder = new AnimatedGifEncoder();
                    encoder.setFrameDelayMs(frameStepMs);
                    encoder.start(out);
                    for (int i = 0; i < frameCount; i++) {
                        long tUs = (startMs + (long) i * frameStepMs) * 1000L;
                        Bitmap raw = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST);
                        if (raw != null) {
                            int targetW = Math.min(360, raw.getWidth());
                            int targetH = Math.max(1, (raw.getHeight() * targetW) / Math.max(1, raw.getWidth()));
                            Bitmap scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true);
                            encoder.addFrame(scaled);
                            if (scaled != raw) scaled.recycle();
                            raw.recycle();
                        }
                    }
                    encoder.finish();
                });
            } catch (Exception ignored) {
                success = false;
            } finally {
                try { retriever.release(); } catch (Exception ignored) {}
                isCreatingGif = false;
            }
            final boolean ok = success;
            handler.post(() -> showStatusPill(getString(ok ? R.string.gif_saved : R.string.gif_failed)));
        });
    }

    private interface StreamWriter {
        void write(OutputStream out) throws Exception;
    }

    @SuppressWarnings("deprecation")
    private boolean saveImageToPictures(String filename, String mimeType, StreamWriter writer) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
                values.put(MediaStore.Images.Media.MIME_TYPE, mimeType);
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CinemaPlayer");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);

                ContentResolver cr = getContentResolver();
                Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) return false;
                try (OutputStream out = cr.openOutputStream(uri)) {
                    if (out == null) return false;
                    writer.write(out);
                }
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                cr.update(uri, values, null, null);
                return true;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "CinemaPlayer");
                if (!dir.exists()) dir.mkdirs();
                File file = new File(dir, filename);
                try (OutputStream out = new FileOutputStream(file)) {
                    writer.write(out);
                }
                sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)));
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    // --- More Menu, Embedded Tracks, Boost, Sleep Timer, A-B Repeat, Subtitle Sync ---
    private void showMoreMenu() {
        PopupMenu menu = new PopupMenu(this, btnMore);
        menu.getMenu().add(0, 11, 0, R.string.opt_listen_bg_now);
        menu.getMenu().add(0, 1, 1, R.string.opt_audio_tracks);
        menu.getMenu().add(0, 2, 2, R.string.opt_load_subtitle);
        menu.getMenu().add(0, 3, 3, R.string.opt_subtitle_style);
        menu.getMenu().add(0, 4, 4, R.string.opt_subtitle_sync);
        menu.getMenu().add(0, 5, 5, R.string.opt_audio_boost);
        menu.getMenu().add(0, 6, 6, R.string.opt_sleep_timer);
        menu.getMenu().add(0, 7, 7, R.string.opt_ab_repeat);
        menu.getMenu().add(0, 8, 8, R.string.opt_speed);
        menu.getMenu().add(0, 9, 9, R.string.opt_info);
        menu.getMenu().add(0, 10, 10, R.string.opt_share);

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 11:
                    prefs.setBackgroundPlayEnabled(true);
                    updateBgAudioUi();
                    listenInBackgroundNow();
                    return true;
                case 1: showEmbeddedTracksDialog(); return true;
                case 2: pickSubtitleFile(); return true;
                case 3: showSubtitleStyleDialog(); return true;
                case 4: showSubtitleSyncDialog(); return true;
                case 5: showAudioBoostDialog(); return true;
                case 6: showSleepTimerDialog(); return true;
                case 7: handleAbRepeatAction(); return true;
                case 8: showSpeedDialog(); return true;
                case 9: showVideoInfoDialog(); return true;
                case 10: shareCurrentVideo(); return true;
            }
            return false;
        });
        menu.show();
    }

    private void showEmbeddedTracksDialog() {
        if (!isPrepared || mediaPlayer == null) return;
        try {
            MediaPlayer.TrackInfo[] tracks = mediaPlayer.getTrackInfo();
            List<String> labels = new ArrayList<>();
            List<Integer> indices = new ArrayList<>();
            for (int i = 0; i < tracks.length; i++) {
                int type = tracks[i].getTrackType();
                if (type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO
                        || type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE
                        || type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) {
                    String prefix = (type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) ? "Audio" : "Subtitle";
                    String lang = tracks[i].getLanguage();
                    if (lang == null || lang.isEmpty() || "und".equals(lang)) lang = "Track " + (i + 1);
                    labels.add(prefix + " • " + lang.toUpperCase(Locale.US));
                    indices.add(i);
                }
            }
            if (labels.isEmpty()) {
                showStatusPill("Single default track");
                return;
            }
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(R.string.opt_audio_tracks)
                    .setItems(labels.toArray(new String[0]), (d, which) -> {
                        try {
                            mediaPlayer.selectTrack(indices.get(which));
                            showStatusPill(labels.get(which));
                        } catch (Exception ignored) {
                        }
                    })
                    .show();
        } catch (Exception e) {
            showStatusPill("No alternate tracks");
        }
    }

    private void showSubtitleStyleDialog() {
        String[] sizes = {"Small", "Medium", "Large", "Extra Large"};
        String boxLabel = "Background Box: " + getString(subtitleBoxBg ? R.string.on : R.string.off);
        String[] opts = {"Size: " + sizes[subtitleSizeIdx], boxLabel};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.opt_subtitle_style)
                .setItems(opts, (d, which) -> {
                    if (which == 0) {
                        subtitleSizeIdx = (subtitleSizeIdx + 1) % SUBTITLE_SIZES.length;
                        prefs.setSubtitleSizeIndex(subtitleSizeIdx);
                    } else {
                        subtitleBoxBg = !subtitleBoxBg;
                        prefs.setSubtitleBoxBackground(subtitleBoxBg);
                    }
                    applySubtitleStyle();
                    showSubtitleStyleDialog();
                })
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void showSubtitleSyncDialog() {
        long[] offsets = {-2000, -1000, -500, 0, 500, 1000, 2000};
        String[] labels = {"-2.0s", "-1.0s", "-0.5s", "0.0s (Default)", "+0.5s", "+1.0s", "+2.0s"};
        int cur = 3;
        for (int i = 0; i < offsets.length; i++) if (offsets[i] == subtitleSyncOffsetMs) cur = i;

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.opt_subtitle_sync)
                .setSingleChoiceItems(labels, cur, (d, which) -> {
                    subtitleSyncOffsetMs = offsets[which];
                    showStatusPill("CC Sync: " + labels[which]);
                    d.dismiss();
                })
                .show();
    }

    private void showAudioBoostDialog() {
        String[] labels = {"100% (Normal)", "135% (+6 dB)", "170% (+12 dB)", "200% (+18 dB)"};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.opt_audio_boost)
                .setSingleChoiceItems(labels, boostLevelIdx, (d, which) -> {
                    boostLevelIdx = which;
                    applyAudioBoost();
                    showStatusPill(labels[which]);
                    d.dismiss();
                })
                .show();
    }

    private void showSleepTimerDialog() {
        String[] labels = {getString(R.string.off), "15 min", "30 min", "45 min", "60 min", "End of video"};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.opt_sleep_timer)
                .setItems(labels, (d, which) -> {
                    sleepAtEndOfVideo = false;
                    sleepTimerEndRealtimeMs = 0L;
                    if (which == 1) sleepTimerEndRealtimeMs = System.currentTimeMillis() + 15 * 60_000L;
                    else if (which == 2) sleepTimerEndRealtimeMs = System.currentTimeMillis() + 30 * 60_000L;
                    else if (which == 3) sleepTimerEndRealtimeMs = System.currentTimeMillis() + 45 * 60_000L;
                    else if (which == 4) sleepTimerEndRealtimeMs = System.currentTimeMillis() + 60 * 60_000L;
                    else if (which == 5) sleepAtEndOfVideo = true;
                    updateActiveModeBadge();
                    showStatusPill(getString(R.string.opt_sleep_timer) + ": " + labels[which]);
                })
                .show();
    }

    private void handleAbRepeatAction() {
        if (!isPrepared || mediaPlayer == null) return;
        long pos = 0;
        try { pos = mediaPlayer.getCurrentPosition(); } catch (Exception ignored) {}
        if (abPointAMs < 0) {
            abPointAMs = pos;
            abPointBMs = -1L;
            showStatusPill("A: " + VideoItem.formatDuration(abPointAMs));
        } else if (abPointBMs < 0) {
            if (pos > abPointAMs + 500) {
                abPointBMs = pos;
                seekMediaExact(abPointAMs);
                showStatusPill("A-B Loop: " + VideoItem.formatDuration(abPointAMs) + " → " + VideoItem.formatDuration(abPointBMs));
            } else {
                abPointAMs = -1L;
                showStatusPill("A-B Loop cleared");
            }
        } else {
            abPointAMs = -1L;
            abPointBMs = -1L;
            showStatusPill("A-B Loop off");
        }
        updateActiveModeBadge();
    }

    private void updateActiveModeBadge() {
        StringBuilder sb = new StringBuilder();
        if (abPointAMs >= 0) {
            sb.append("A-B: ").append(VideoItem.formatDuration(abPointAMs));
            if (abPointBMs > abPointAMs) {
                sb.append("→").append(VideoItem.formatDuration(abPointBMs));
            } else {
                sb.append("→...");
            }
        }
        if (sleepAtEndOfVideo) {
            if (sb.length() > 0) sb.append("  •  ");
            sb.append("Sleep: End");
        } else if (sleepTimerEndRealtimeMs > 0) {
            long rem = Math.max(0, sleepTimerEndRealtimeMs - System.currentTimeMillis());
            if (sb.length() > 0) sb.append("  •  ");
            sb.append("Sleep: ").append(VideoItem.formatDuration(rem));
        }
        if (sb.length() > 0) {
            tvActiveModeBadge.setText(sb.toString());
            tvActiveModeBadge.setVisibility(View.VISIBLE);
        } else {
            tvActiveModeBadge.setVisibility(View.GONE);
        }
    }

    private void showSpeedDialog() {
        String[] labels = new String[SPEED_STEPS.length];
        for (int i = 0; i < SPEED_STEPS.length; i++) labels[i] = formatSpeed(SPEED_STEPS[i]);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.opt_speed)
                .setSingleChoiceItems(labels, speedIndex, (d, which) -> {
                    speedIndex = which;
                    applyPlaybackSpeed();
                    d.dismiss();
                })
                .show();
    }

    private void showVideoInfoDialog() {
        String title = tvVideoTitle.getText().toString();
        String dur = (isPrepared && mediaPlayer != null) ? VideoItem.formatDuration(mediaPlayer.getDuration()) : "0:00";
        String res = (videoWidth > 0 && videoHeight > 0) ? (videoWidth + " × " + videoHeight) : "Unknown";
        StringBuilder msg = new StringBuilder();
        msg.append("File: ").append(title).append("\n");
        if (!folderName.isEmpty()) msg.append("Folder: ").append(folderName).append("\n");
        msg.append("Resolution: ").append(res).append("\n");
        msg.append("Duration: ").append(dur).append("\n");
        msg.append("Track: ").append(currentIndex + 1).append(" / ").append(playlistUris.size());

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.opt_info)
                .setMessage(msg.toString())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void shareCurrentVideo() {
        if (playlistUris.isEmpty()) return;
        Uri uri = Uri.parse(playlistUris.get(currentIndex));
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("video/*");
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(share, getString(R.string.opt_share)));
        } catch (Exception ignored) {
        }
    }

    private void showStatusPill(String message) {
        tvStatusPill.setText(message);
        tvStatusPill.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideStatusPillRunnable);
        handler.postDelayed(hideStatusPillRunnable, 1600);
    }

    // --- Lifecycle & Clean Return to Exact Same Folder ---
    private void finishAndReturnToFolder() {
        saveCurrentPosition();
        Intent result = new Intent();
        if (!playlistUris.isEmpty() && currentIndex < playlistUris.size()) {
            result.putExtra(RESULT_LAST_PLAYED_URI, playlistUris.get(currentIndex));
        }
        setResult(RESULT_OK, result);
        finish();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (isLocked) {
            btnUnlock.setVisibility(View.VISIBLE);
            showStatusPill(getString(R.string.screen_locked));
            return;
        }
        finishAndReturnToFolder();
    }

    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback = () -> {
                if (isLocked) {
                    btnUnlock.setVisibility(View.VISIBLE);
                    showStatusPill(getString(R.string.screen_locked));
                } else {
                    finishAndReturnToFolder();
                }
            };
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    backInvokedCallback
            );
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (prefs.isAutoPip() && isPlayingSafe() && !isLocked) {
            enterPipIfSupported();
        }
    }

    private void updateBgAudioUi() {
        if (btnBgAudio == null) return;
        if (prefs.isBackgroundPlayEnabled()) {
            btnBgAudio.setColorFilter(0xFF60A5FA);
            btnBgAudio.setAlpha(1.0f);
        } else {
            btnBgAudio.clearColorFilter();
            btnBgAudio.setAlpha(0.55f);
        }
    }

    private void ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && prefs.isBackgroundPlayEnabled()) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIF);
            }
        }
    }

    private void listenInBackgroundNow() {
        if (!isPrepared || mediaPlayer == null || playlistUris.isEmpty()) return;
        if (!isPlayingSafe()) {
            try {
                requestAudioFocus();
                mediaPlayer.start();
                updatePlayPauseIcon(true);
            } catch (Exception ignored) {
            }
        }
        startBackgroundAudioHandoff();
        moveTaskToBack(true);
    }

    private void startBackgroundAudioHandoff() {
        if (!isPrepared || mediaPlayer == null || playlistUris.isEmpty()) return;
        long pos = 0L;
        try { pos = mediaPlayer.getCurrentPosition(); } catch (Exception ignored) {}
        saveCurrentPosition();
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
                updatePlayPauseIcon(false);
            }
        } catch (Exception ignored) {
        }
        wasPlayingBeforePause = true;

        Intent svc = new Intent(this, BackgroundAudioService.class);
        svc.setAction(BackgroundAudioService.ACTION_START);
        svc.putStringArrayListExtra(BackgroundAudioService.EXTRA_URIS, playlistUris);
        svc.putStringArrayListExtra(BackgroundAudioService.EXTRA_TITLES, playlistTitles);
        svc.putStringArrayListExtra(BackgroundAudioService.EXTRA_PATHS, playlistPaths);
        svc.putExtra(BackgroundAudioService.EXTRA_FOLDER_ID, folderId);
        svc.putExtra(BackgroundAudioService.EXTRA_FOLDER_NAME, folderName);
        svc.putExtra(BackgroundAudioService.EXTRA_INDEX, currentIndex);
        svc.putExtra(BackgroundAudioService.EXTRA_POSITION_MS, pos);
        svc.putExtra(BackgroundAudioService.EXTRA_SPEED, SPEED_STEPS[speedIndex]);
        svc.putExtra(BackgroundAudioService.EXTRA_BOOST_MB, BOOST_GAIN_MB[boostLevelIdx]);

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveCurrentPosition();
        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        if (!inPip && isPlayingSafe()) {
            if (!isFinishing() && prefs.isBackgroundPlayEnabled()) {
                // Screen turned off or user switched apps -> seamlessly keep audio playing via foreground service!
                startBackgroundAudioHandoff();
            } else {
                wasPlayingBeforePause = true;
                try {
                    mediaPlayer.pause();
                    updatePlayPauseIcon(false);
                } catch (Exception ignored) {
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersiveMode();
        if (BackgroundAudioService.isRunning()) {
            BackgroundAudioService.LiveState state = BackgroundAudioService.getLiveState();
            BackgroundAudioService.stopServiceNow(this);
            wasPlayingBeforePause = false;

            if (state.index != currentIndex && state.index >= 0 && state.index < playlistUris.size()) {
                // User skipped to Next/Previous from lock screen!
                if (state.uriString != null && state.positionMs > 0) {
                    prefs.savePosition(state.uriString, state.positionMs, state.positionMs + 10_000L);
                }
                loadVideoAt(state.index);
            } else if (isPrepared && mediaPlayer != null) {
                try {
                    if (state.positionMs > 0) {
                        seekMediaExact(state.positionMs);
                        seekBar.setProgress((int) state.positionMs);
                        tvCurrentTime.setText(VideoItem.formatDuration(state.positionMs));
                    }
                    if (state.playing) {
                        requestAudioFocus();
                        mediaPlayer.start();
                        updatePlayPauseIcon(true);
                    } else {
                        updatePlayPauseIcon(false);
                    }
                } catch (Exception ignored) {
                }
            }
            return;
        }

        if (wasPlayingBeforePause && isPrepared && mediaPlayer != null) {
            wasPlayingBeforePause = false;
            try {
                requestAudioFocus();
                mediaPlayer.start();
                updatePlayPauseIcon(true);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersiveMode();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyImmersiveMode();
        videoSurface.post(this::applyVideoTransform);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backInvokedCallback);
            } catch (Exception ignored) {
            }
        }
        if (receiversRegistered) {
            try { unregisterReceiver(noisyAndPipReceiver); } catch (Exception ignored) {}
            receiversRegistered = false;
        }
        if (mediaSession != null) {
            try {
                mediaSession.setActive(false);
                mediaSession.release();
            } catch (Exception ignored) {
            }
            mediaSession = null;
        }
        abandonAudioFocus();
        saveCurrentPosition();
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        if (framePreviewExtractor != null) {
            framePreviewExtractor.release();
        }
        bgExecutor.shutdownNow();
    }

    private void saveCurrentPosition() {
        if (isPrepared && mediaPlayer != null && !playlistUris.isEmpty() && currentIndex < playlistUris.size()) {
            try {
                String uriStr = playlistUris.get(currentIndex);
                String title = (currentIndex < playlistTitles.size()) ? playlistTitles.get(currentIndex) : "Video";
                String path = (currentIndex < playlistPaths.size()) ? playlistPaths.get(currentIndex) : "";
                int pos = mediaPlayer.getCurrentPosition();
                int dur = mediaPlayer.getDuration();
                prefs.savePosition(uriStr, pos, dur);
                prefs.saveContinueWatching(uriStr, title, folderId, folderName, path, pos, dur);
            } catch (Exception ignored) {
            }
        }
    }

    private void releasePlayer() {
        isPrepared = false;
        releaseLoudnessEnhancer();
        if (mediaPlayer != null) {
            try { mediaPlayer.stop(); } catch (Exception ignored) {}
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    @SuppressWarnings("deprecation")
    private void applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
            );
        }
    }

    private static class FrameLayoutMarginHelper {
        static void setBottomMargin(View view, int bottomPx) {
            if (view.getLayoutParams() instanceof android.widget.FrameLayout.LayoutParams) {
                android.widget.FrameLayout.LayoutParams lp =
                        (android.widget.FrameLayout.LayoutParams) view.getLayoutParams();
                if (lp.bottomMargin != bottomPx) {
                    lp.bottomMargin = bottomPx;
                    view.setLayoutParams(lp);
                }
            }
        }
    }
}
