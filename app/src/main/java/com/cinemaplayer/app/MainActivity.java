package com.cinemaplayer.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_STORAGE_PERMISSION = 1001;
    private static final int REQ_PICK_VIDEO = 1002;
    private static final int REQ_PLAY_VIDEO = 1003;
    private static final int REQ_PICK_FOLDER_SAF = 1004;
    private static final int REQ_DELETE_MEDIA = 1005;

    private static final String STATE_FOLDER_ID = "state_folder_id";
    private static final String STATE_FOLDER_NAME = "state_folder_name";
    private static final String STATE_FOLDER_IS_SAF = "state_folder_is_saf";
    private static final String STATE_VIDEO_SCROLL_POS = "state_video_scroll_pos";
    private static final String STATE_VIDEO_SCROLL_TOP = "state_video_scroll_top";
    private static final String STATE_FOLDER_SCROLL_POS = "state_folder_scroll_pos";
    private static final String STATE_FOLDER_SCROLL_TOP = "state_folder_scroll_top";

    private ImageButton btnBackFolder;
    private TextView tvHeaderTitle;
    private TextView tvHeaderSubtitle;
    private ImageButton btnToggleLayout;
    private ImageButton btnSort;
    private ImageButton btnSettings;
    private EditText etSearch;
    private ImageButton btnClearSearch;

    private View cardContinueWatching;
    private View cwThumbWrap;
    private ImageView ivCwThumb;
    private ProgressBar pbCwProgress;
    private TextView tvCwTitle;
    private TextView tvCwMeta;
    private ImageButton btnCwDismiss;

    private ListView listFolders;
    private ListView listVideos;
    private GridView gridVideos;
    private View layoutEmpty;
    private TextView tvEmptyMessage;
    private View layoutPermission;
    private Button btnGrantPermission;
    private Button btnPickFolderFallback;
    private Button btnPickVideoFallback;

    private PlaybackPrefs prefs;
    private final FolderNavigationState navState = new FolderNavigationState();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private List<FolderItem> allFolders = new ArrayList<>();
    private Map<String, List<VideoItem>> videosByFolder = new LinkedHashMap<>();
    private List<VideoItem> safFolderVideos = new ArrayList<>();

    private final List<FolderItem> displayedFolders = new ArrayList<>();
    private final List<VideoItem> displayedVideos = new ArrayList<>();

    private FolderAdapter folderAdapter;
    private VideoAdapter videoListAdapter;
    private VideoAdapter videoGridAdapter;

    private String searchQuery = "";
    private boolean isGridMode = false;
    private boolean pendingRestoreVideoScroll = false;

    private OnBackInvokedCallback backInvokedCallback;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = new PlaybackPrefs(this);
        isGridMode = prefs.isGridMode();

        if (savedInstanceState != null) {
            String fId = savedInstanceState.getString(STATE_FOLDER_ID, null);
            String fName = savedInstanceState.getString(STATE_FOLDER_NAME, null);
            boolean fSaf = savedInstanceState.getBoolean(STATE_FOLDER_IS_SAF, false);
            int vPos = savedInstanceState.getInt(STATE_VIDEO_SCROLL_POS, 0);
            int vTop = savedInstanceState.getInt(STATE_VIDEO_SCROLL_TOP, 0);
            if (fId != null) {
                navState.restoreFolder(fId, fName, fSaf, vPos, vTop);
                pendingRestoreVideoScroll = true;
            }
        } else {
            String lastFolderId = prefs.getLastFolderId();
            if (lastFolderId != null) {
                navState.restoreFolder(
                        lastFolderId,
                        prefs.getLastFolderName(),
                        prefs.isLastFolderSaf(),
                        prefs.getLastScrollPos(),
                        prefs.getLastScrollTop()
                );
                pendingRestoreVideoScroll = true;
            }
        }

        bindViews();
        setupListeners();
        registerPredictiveBack();
        checkPermissionAndLoad();
    }

    private void bindViews() {
        btnBackFolder = findViewById(R.id.btnBackFolder);
        tvHeaderTitle = findViewById(R.id.tvHeaderTitle);
        tvHeaderSubtitle = findViewById(R.id.tvHeaderSubtitle);
        btnToggleLayout = findViewById(R.id.btnToggleLayout);
        btnSort = findViewById(R.id.btnSort);
        btnSettings = findViewById(R.id.btnSettings);
        etSearch = findViewById(R.id.etSearch);
        btnClearSearch = findViewById(R.id.btnClearSearch);

        cardContinueWatching = findViewById(R.id.cardContinueWatching);
        cwThumbWrap = findViewById(R.id.cwThumbWrap);
        ivCwThumb = findViewById(R.id.ivCwThumb);
        pbCwProgress = findViewById(R.id.pbCwProgress);
        tvCwTitle = findViewById(R.id.tvCwTitle);
        tvCwMeta = findViewById(R.id.tvCwMeta);
        btnCwDismiss = findViewById(R.id.btnCwDismiss);
        ThumbnailLoader.clipRoundedCorners(cwThumbWrap, 10f);

        listFolders = findViewById(R.id.listFolders);
        listVideos = findViewById(R.id.listVideos);
        gridVideos = findViewById(R.id.gridVideos);
        layoutEmpty = findViewById(R.id.layoutEmpty);
        tvEmptyMessage = findViewById(R.id.tvEmptyMessage);
        layoutPermission = findViewById(R.id.layoutPermission);
        btnGrantPermission = findViewById(R.id.btnGrantPermission);
        btnPickFolderFallback = findViewById(R.id.btnPickFolderFallback);
        btnPickVideoFallback = findViewById(R.id.btnPickVideoFallback);

        folderAdapter = new FolderAdapter();
        videoListAdapter = new VideoAdapter(false);
        videoGridAdapter = new VideoAdapter(true);
        listFolders.setAdapter(folderAdapter);
        listVideos.setAdapter(videoListAdapter);
        gridVideos.setAdapter(videoGridAdapter);
        updateLayoutToggleIcon();
    }

    private void setupListeners() {
        btnBackFolder.setOnClickListener(v -> exitFolderToRoot());
        btnSort.setOnClickListener(v -> showSortDialog());
        btnSettings.setOnClickListener(v -> showSettingsDialog());
        btnGrantPermission.setOnClickListener(v -> requestVideoPermission());
        btnPickFolderFallback.setOnClickListener(v -> launchSafFolderPicker());
        btnPickVideoFallback.setOnClickListener(v -> launchSystemVideoPicker());

        btnToggleLayout.setOnClickListener(v -> {
            isGridMode = !isGridMode;
            prefs.setGridMode(isGridMode);
            updateLayoutToggleIcon();
            applyFilterAndRender(false);
        });

        btnClearSearch.setOnClickListener(v -> etSearch.setText(""));

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim().toLowerCase(Locale.getDefault()) : "";
                btnClearSearch.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                applyFilterAndRender(false);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        cardContinueWatching.setOnClickListener(v -> openContinueWatchingVideo());
        btnCwDismiss.setOnClickListener(v -> {
            prefs.clearContinueWatching();
            cardContinueWatching.setVisibility(View.GONE);
        });

        listFolders.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= displayedFolders.size()) return;
            FolderItem folder = displayedFolders.get(position);
            int[] scroll = captureScroll(listFolders);
            navState.enterFolder(folder.bucketId, folder.name, false, scroll[0], scroll[1]);
            if (!searchQuery.isEmpty()) {
                etSearch.setText("");
                searchQuery = "";
            }
            prefs.saveActiveFolder(folder.bucketId, folder.name, false, 0, 0);
            applyFilterAndRender(true);
        });

        listVideos.setOnItemClickListener((parent, view, position, id) -> onVideoItemTapped(position, false));
        gridVideos.setOnItemClickListener((parent, view, position, id) -> onVideoItemTapped(position, false));

        listVideos.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < displayedVideos.size()) {
                showVideoContextMenu(view, displayedVideos.get(position), position);
                return true;
            }
            return false;
        });

        gridVideos.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < displayedVideos.size()) {
                showVideoContextMenu(view, displayedVideos.get(position), position);
                return true;
            }
            return false;
        });
    }

    private void onVideoItemTapped(int position, boolean forceStartZero) {
        if (position < 0 || position >= displayedVideos.size()) return;
        AbsListView activeView = isGridMode ? gridVideos : listVideos;
        int[] scroll = captureScroll(activeView);
        VideoItem tapped = displayedVideos.get(position);

        navState.onLaunchVideoFromCurrentFolder(scroll[0], scroll[1], tapped.uriString);
        prefs.saveActiveFolder(
                navState.getCurrentFolderId(),
                navState.getCurrentFolderName(),
                navState.isCurrentFolderSaf(),
                scroll[0],
                scroll[1]
        );
        openVideoInPlayer(displayedVideos, position, navState.getCurrentFolderId(), navState.getCurrentFolderName(), forceStartZero);
    }

    private void openContinueWatchingVideo() {
        PlaybackPrefs.ContinueWatchingItem cw = prefs.getContinueWatching();
        if (cw == null) return;

        // If the video belongs to a loaded folder, launch with that full folder playlist!
        List<VideoItem> folderList = videosByFolder.get(cw.folderId);
        if (folderList != null && !folderList.isEmpty()) {
            for (int i = 0; i < folderList.size(); i++) {
                if (cw.uriString.equals(folderList.get(i).uriString)) {
                    openVideoInPlayer(folderList, i, cw.folderId, cw.folderName, false);
                    return;
                }
            }
        }
        // Fallback single-video launch
        ArrayList<String> uris = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        ArrayList<String> paths = new ArrayList<>();
        uris.add(cw.uriString);
        titles.add(cw.title);
        paths.add(cw.filePath != null ? cw.filePath : "");

        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_URIS, uris);
        intent.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_TITLES, titles);
        intent.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_PATHS, paths);
        intent.putExtra(PlayerActivity.EXTRA_CURRENT_INDEX, 0);
        intent.putExtra(PlayerActivity.EXTRA_FOLDER_ID, cw.folderId);
        intent.putExtra(PlayerActivity.EXTRA_FOLDER_NAME, cw.folderName);
        startActivityForResult(intent, REQ_PLAY_VIDEO);
    }

    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback = () -> {
                if (navState.isInsideFolder()) {
                    exitFolderToRoot();
                } else {
                    finish();
                }
            };
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    backInvokedCallback
            );
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (navState.isInsideFolder()) {
            exitFolderToRoot();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasVideoPermission() || (navState.isInsideFolder() && navState.isCurrentFolderSaf())) {
            if (navState.isInsideFolder()) {
                pendingRestoreVideoScroll = true;
            }
            loadLibraryAsync();
        }
        refreshContinueWatchingCard();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        int[] vScroll = captureScroll(isGridMode ? gridVideos : listVideos);
        int[] fScroll = captureScroll(listFolders);
        outState.putString(STATE_FOLDER_ID, navState.getCurrentFolderId());
        outState.putString(STATE_FOLDER_NAME, navState.getCurrentFolderName());
        outState.putBoolean(STATE_FOLDER_IS_SAF, navState.isCurrentFolderSaf());
        outState.putInt(STATE_VIDEO_SCROLL_POS, navState.isInsideFolder() ? vScroll[0] : navState.getFolderScrollPos());
        outState.putInt(STATE_VIDEO_SCROLL_TOP, navState.isInsideFolder() ? vScroll[1] : navState.getFolderScrollTop());
        outState.putInt(STATE_FOLDER_SCROLL_POS, !navState.isInsideFolder() ? fScroll[0] : navState.getRootScrollPos());
        outState.putInt(STATE_FOLDER_SCROLL_TOP, !navState.isInsideFolder() ? fScroll[1] : navState.getRootScrollTop());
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
        executor.shutdownNow();
    }

    private int[] captureScroll(AbsListView view) {
        int pos = view.getFirstVisiblePosition();
        View first = view.getChildAt(0);
        int top = (first == null) ? 0 : (first.getTop() - view.getPaddingTop());
        return new int[]{pos, top};
    }

    private void restoreVideoScrollPosition() {
        int pos = navState.getFolderScrollPos();
        int top = navState.getFolderScrollTop();
        if (isGridMode) {
            gridVideos.post(() -> gridVideos.setSelection(pos));
        } else {
            listVideos.post(() -> listVideos.setSelectionFromTop(pos, top));
        }
    }

    private void exitFolderToRoot() {
        int rootPos = navState.getRootScrollPos();
        int rootTop = navState.getRootScrollTop();
        navState.handleBackPress();
        safFolderVideos.clear();
        prefs.saveActiveFolder(null, null, false, 0, 0);
        if (!searchQuery.isEmpty()) {
            etSearch.setText("");
            searchQuery = "";
        }
        applyFilterAndRender(false);
        listFolders.post(() -> listFolders.setSelectionFromTop(rootPos, rootTop));
    }

    private void openVideoInPlayer(
            List<VideoItem> playlist,
            int clickedIndex,
            String folderId,
            String folderName,
            boolean forceStartZero) {
        BackgroundAudioService.stopServiceNow(this);
        ArrayList<String> uris = new ArrayList<>(playlist.size());
        ArrayList<String> titles = new ArrayList<>(playlist.size());
        ArrayList<String> paths = new ArrayList<>(playlist.size());
        for (VideoItem item : playlist) {
            uris.add(item.uriString);
            titles.add(item.getCleanTitle());
            paths.add(item.filePath != null ? item.filePath : "");
        }

        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_URIS, uris);
        intent.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_TITLES, titles);
        intent.putStringArrayListExtra(PlayerActivity.EXTRA_VIDEO_PATHS, paths);
        intent.putExtra(PlayerActivity.EXTRA_CURRENT_INDEX, clickedIndex);
        intent.putExtra(PlayerActivity.EXTRA_FOLDER_ID, folderId != null ? folderId : "");
        intent.putExtra(PlayerActivity.EXTRA_FOLDER_NAME, folderName != null ? folderName : "");
        intent.putExtra(PlayerActivity.EXTRA_FORCE_START_ZERO, forceStartZero);
        startActivityForResult(intent, REQ_PLAY_VIDEO);
    }

    private void launchSystemVideoPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_PICK_VIDEO);
        } catch (Exception ignored) {
        }
    }

    private void launchSafFolderPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_PICK_FOLDER_SAF);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            Intent playerIntent = new Intent(this, PlayerActivity.class);
            playerIntent.setData(uri);
            startActivity(playerIntent);
        } else if (requestCode == REQ_PICK_FOLDER_SAF && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri treeUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            String folderName = MediaRepository.extractSafFolderName(treeUri);
            int[] scroll = captureScroll(listFolders);
            navState.enterFolder(treeUri.toString(), folderName, true, scroll[0], scroll[1]);
            prefs.saveActiveFolder(treeUri.toString(), folderName, true, 0, 0);
            loadLibraryAsync();
        } else if (requestCode == REQ_PLAY_VIDEO) {
            // Returning from PlayerActivity: stay right inside the exact same folder and highlight last played video!
            String lastPlayedUri = (data != null) ? data.getStringExtra(PlayerActivity.RESULT_LAST_PLAYED_URI) : null;
            navState.onReturnFromPlayer(lastPlayedUri);
            if (navState.isInsideFolder()) {
                videoListAdapter.notifyDataSetChanged();
                videoGridAdapter.notifyDataSetChanged();
                restoreVideoScrollPosition();
            }
            refreshContinueWatchingCard();
        } else if (requestCode == REQ_DELETE_MEDIA && resultCode == RESULT_OK) {
            Toast.makeText(this, R.string.deleted_toast, Toast.LENGTH_SHORT).show();
            loadLibraryAsync();
        }
    }

    private boolean hasVideoPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
        } else {
            return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void requestVideoPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO}, REQ_STORAGE_PERMISSION);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE_PERMISSION);
        }
    }

    private void checkPermissionAndLoad() {
        if (hasVideoPermission() || (navState.isInsideFolder() && navState.isCurrentFolderSaf())) {
            layoutPermission.setVisibility(View.GONE);
            loadLibraryAsync();
        } else {
            layoutPermission.setVisibility(View.VISIBLE);
            listFolders.setVisibility(View.GONE);
            listVideos.setVisibility(View.GONE);
            gridVideos.setVisibility(View.GONE);
            layoutEmpty.setVisibility(View.GONE);
            cardContinueWatching.setVisibility(View.GONE);
            requestVideoPermission();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                layoutPermission.setVisibility(View.GONE);
                loadLibraryAsync();
            } else {
                layoutPermission.setVisibility(View.VISIBLE);
            }
        }
    }

    private void loadLibraryAsync() {
        final int sortMode = prefs.getSortMode();
        final boolean isSafFolder = navState.isInsideFolder() && navState.isCurrentFolderSaf();
        final String safTreeUri = isSafFolder ? navState.getCurrentFolderId() : null;
        final String safName = isSafFolder ? navState.getCurrentFolderName() : null;

        executor.execute(() -> {
            MediaRepository.LibrarySnapshot snapshot = hasVideoPermission()
                    ? MediaRepository.loadLibrary(this, sortMode)
                    : new MediaRepository.LibrarySnapshot(new ArrayList<>(), new LinkedHashMap<>());
            List<VideoItem> safList = isSafFolder
                    ? MediaRepository.loadSafFolderVideos(this, safTreeUri, safName, sortMode)
                    : new ArrayList<>();

            mainHandler.post(() -> {
                allFolders = snapshot.folders;
                videosByFolder = snapshot.videosByFolder;
                if (isSafFolder) {
                    safFolderVideos = safList;
                } else if (navState.isInsideFolder()) {
                    boolean stillExists = videosByFolder.containsKey(navState.getCurrentFolderId());
                    navState.resetToRootIfMissing(stillExists);
                    if (!stillExists) {
                        prefs.saveActiveFolder(null, null, false, 0, 0);
                    }
                }

                applyFilterAndRender(false);
                if (navState.isInsideFolder() && pendingRestoreVideoScroll) {
                    pendingRestoreVideoScroll = false;
                    restoreVideoScrollPosition();
                }
            });
        });
    }

    private void refreshContinueWatchingCard() {
        if (!hasVideoPermission() || !searchQuery.isEmpty()) {
            cardContinueWatching.setVisibility(View.GONE);
            return;
        }
        PlaybackPrefs.ContinueWatchingItem cw = prefs.getContinueWatching();
        if (cw == null) {
            cardContinueWatching.setVisibility(View.GONE);
            return;
        }
        // When inside a folder, show Continue Watching if it belongs to this folder (or has no folderId)
        if (navState.isInsideFolder()
                && cw.folderId != null && !cw.folderId.isEmpty()
                && !cw.folderId.equals(navState.getCurrentFolderId())) {
            cardContinueWatching.setVisibility(View.GONE);
            return;
        }
        cardContinueWatching.setVisibility(View.VISIBLE);
        tvCwTitle.setText(cw.title);
        String remaining = VideoItem.formatDuration(Math.max(0, cw.durationMs - cw.positionMs));
        String meta = (cw.folderName != null && !cw.folderName.isEmpty())
                ? (cw.folderName + " • " + VideoItem.formatDuration(cw.positionMs) + " / " + VideoItem.formatDuration(cw.durationMs))
                : (VideoItem.formatDuration(cw.positionMs) + " / " + VideoItem.formatDuration(cw.durationMs) + " (-" + remaining + ")");
        tvCwMeta.setText(meta);
        int pct = (int) Math.min(100, (cw.positionMs * 100L) / Math.max(1, cw.durationMs));
        pbCwProgress.setProgress(pct);
        ThumbnailLoader.getInstance().load(this, -1, cw.uriString, ivCwThumb);
    }

    private void updateLayoutToggleIcon() {
        btnToggleLayout.setImageResource(isGridMode ? R.drawable.ic_list : R.drawable.ic_grid);
    }

    private void applyFilterAndRender(boolean scrollToTop) {
        if (!hasVideoPermission() && !(navState.isInsideFolder() && navState.isCurrentFolderSaf())) return;
        layoutPermission.setVisibility(View.GONE);

        if (!navState.isInsideFolder()) {
            btnBackFolder.setVisibility(View.GONE);
            btnToggleLayout.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.folders_title);
            refreshContinueWatchingCard();

            displayedFolders.clear();
            int totalVideos = 0;
            for (FolderItem folder : allFolders) {
                totalVideos += folder.videoCount;
                if (searchQuery.isEmpty() || folder.name.toLowerCase(Locale.getDefault()).contains(searchQuery)) {
                    displayedFolders.add(folder);
                }
            }
            tvHeaderSubtitle.setText(getString(R.string.folders_count_fmt, displayedFolders.size(), totalVideos));

            listVideos.setVisibility(View.GONE);
            gridVideos.setVisibility(View.GONE);
            if (displayedFolders.isEmpty()) {
                listFolders.setVisibility(View.GONE);
                layoutEmpty.setVisibility(View.VISIBLE);
                tvEmptyMessage.setText(R.string.empty_folders);
            } else {
                layoutEmpty.setVisibility(View.GONE);
                listFolders.setVisibility(View.VISIBLE);
                folderAdapter.notifyDataSetChanged();
                if (scrollToTop) listFolders.setSelection(0);
            }
        } else {
            btnBackFolder.setVisibility(View.VISIBLE);
            btnToggleLayout.setVisibility(View.VISIBLE);
            refreshContinueWatchingCard();
            tvHeaderTitle.setText(navState.getCurrentFolderName());

            List<VideoItem> sourceVideos = navState.isCurrentFolderSaf()
                    ? safFolderVideos
                    : videosByFolder.get(navState.getCurrentFolderId());

            displayedVideos.clear();
            if (sourceVideos != null) {
                for (VideoItem video : sourceVideos) {
                    if (searchQuery.isEmpty()
                            || video.getCleanTitle().toLowerCase(Locale.getDefault()).contains(searchQuery)) {
                        displayedVideos.add(video);
                    }
                }
            }
            String countText = (displayedVideos.size() == 1)
                    ? getString(R.string.video_count_one)
                    : getString(R.string.video_count_many, displayedVideos.size());
            tvHeaderSubtitle.setText(countText);

            listFolders.setVisibility(View.GONE);
            if (displayedVideos.isEmpty()) {
                listVideos.setVisibility(View.GONE);
                gridVideos.setVisibility(View.GONE);
                layoutEmpty.setVisibility(View.VISIBLE);
                tvEmptyMessage.setText(R.string.empty_videos);
            } else {
                layoutEmpty.setVisibility(View.GONE);
                if (isGridMode) {
                    listVideos.setVisibility(View.GONE);
                    gridVideos.setVisibility(View.VISIBLE);
                    videoGridAdapter.notifyDataSetChanged();
                    if (scrollToTop) gridVideos.setSelection(0);
                } else {
                    gridVideos.setVisibility(View.GONE);
                    listVideos.setVisibility(View.VISIBLE);
                    videoListAdapter.notifyDataSetChanged();
                    if (scrollToTop) listVideos.setSelection(0);
                }
            }
        }
    }

    private void showVideoContextMenu(View anchor, VideoItem item, int position) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.menu_play_start);
        menu.getMenu().add(0, 2, 1, R.string.menu_video_info);
        menu.getMenu().add(0, 3, 2, R.string.menu_share);
        if (item.id > 0) {
            menu.getMenu().add(0, 4, 3, R.string.menu_delete);
        }
        menu.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    onVideoItemTapped(position, true);
                    return true;
                case 2:
                    showVideoDetailsDialog(item);
                    return true;
                case 3:
                    shareVideo(item);
                    return true;
                case 4:
                    confirmDeleteVideo(item);
                    return true;
            }
            return false;
        });
        menu.show();
    }

    private void showVideoDetailsDialog(VideoItem item) {
        SimpleDateFormat fmt = new SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault());
        StringBuilder sb = new StringBuilder();
        sb.append(item.displayName != null ? item.displayName : item.getCleanTitle()).append("\n\n");
        sb.append("Folder: ").append(item.folderName).append("\n");
        sb.append("Duration: ").append(VideoItem.formatDuration(item.durationMs)).append("\n");
        sb.append("Size: ").append(VideoItem.formatSize(item.sizeBytes)).append("\n");
        if (item.width > 0 && item.height > 0) {
            sb.append("Resolution: ").append(item.width).append(" × ").append(item.height).append("\n");
        }
        if (item.dateAddedSec > 0) {
            sb.append("Date: ").append(fmt.format(new Date(item.dateAddedSec * 1000L))).append("\n");
        }
        if (item.folderPath != null && !item.folderPath.isEmpty()) {
            sb.append("Path: ").append(item.folderPath);
        }

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.menu_video_info)
                .setMessage(sb.toString())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void shareVideo(VideoItem item) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("video/*");
        share.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uriString));
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(share, getString(R.string.menu_share)));
        } catch (Exception ignored) {
        }
    }

    private void confirmDeleteVideo(VideoItem item) {
        Uri uri = Uri.parse(item.uriString);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                PendingIntent pi = MediaStore.createDeleteRequest(getContentResolver(), Collections.singletonList(uri));
                startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE_MEDIA, null, 0, 0, 0);
                return;
            } catch (Exception ignored) {
            }
        }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.delete_confirm_title)
                .setMessage(getString(R.string.delete_confirm_msg, item.getCleanTitle()))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.menu_delete, (d, w) -> {
                    try {
                        int rows = getContentResolver().delete(uri, null, null);
                        Toast.makeText(this, rows > 0 ? R.string.deleted_toast : R.string.delete_failed, Toast.LENGTH_SHORT).show();
                        if (rows > 0) loadLibraryAsync();
                    } catch (Exception e) {
                        Toast.makeText(this, R.string.delete_failed, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void showSortDialog() {
        String[] options = new String[]{
                getString(R.string.sort_date_desc),
                getString(R.string.sort_date_asc),
                getString(R.string.sort_name_asc),
                getString(R.string.sort_size_desc),
                getString(R.string.sort_duration_desc)
        };
        int current = prefs.getSortMode();
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.sort_by)
                .setSingleChoiceItems(options, current, (dialog, which) -> {
                    prefs.setSortMode(which);
                    dialog.dismiss();
                    loadLibraryAsync();
                })
                .show();
    }

    private void showSettingsDialog() {
        String langLabel = PlaybackPrefs.LANG_AR.equals(prefs.getLanguage()) ? "العربية"
                : (PlaybackPrefs.LANG_EN.equals(prefs.getLanguage()) ? "English" : "Auto");
        String resumeLabel = getString(prefs.isResumeEnabled() ? R.string.on : R.string.off);
        String brightLabel = getString(prefs.isRememberBrightness() ? R.string.on : R.string.off);
        String orientLabel = getString(prefs.isAutoOrientation() ? R.string.on : R.string.off);
        String pipLabel = getString(prefs.isAutoPip() ? R.string.on : R.string.off);
        String bgAudioLabel = getString(prefs.isBackgroundPlayEnabled() ? R.string.on : R.string.off);
        String sensLabel = getSensitivityLabel(prefs.getSwipeSensitivity());

        String[] items = new String[]{
                getString(R.string.setting_language) + ": " + langLabel,
                getString(R.string.setting_bg_audio) + ": " + bgAudioLabel,
                getString(R.string.setting_resume) + ": " + resumeLabel,
                getString(R.string.setting_double_tap) + ": " + prefs.getDoubleTapSeconds() + "s",
                getString(R.string.setting_sensitivity) + ": " + sensLabel,
                getString(R.string.setting_brightness_mem) + ": " + brightLabel,
                getString(R.string.setting_auto_orient) + ": " + orientLabel,
                getString(R.string.setting_auto_pip) + ": " + pipLabel,
                getString(R.string.setting_open_saf_folder),
                getString(R.string.pick_video_fallback),
                getString(R.string.setting_refresh)
        };

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.settings_title)
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            showLanguageDialog();
                            break;
                        case 1:
                            prefs.setBackgroundPlayEnabled(!prefs.isBackgroundPlayEnabled());
                            showSettingsDialog();
                            break;
                        case 2:
                            prefs.setResumeEnabled(!prefs.isResumeEnabled());
                            showSettingsDialog();
                            break;
                        case 3:
                            showDoubleTapDialog();
                            break;
                        case 4:
                            showSensitivityDialog();
                            break;
                        case 5:
                            prefs.setRememberBrightness(!prefs.isRememberBrightness());
                            showSettingsDialog();
                            break;
                        case 6:
                            prefs.setAutoOrientation(!prefs.isAutoOrientation());
                            showSettingsDialog();
                            break;
                        case 7:
                            prefs.setAutoPip(!prefs.isAutoPip());
                            showSettingsDialog();
                            break;
                        case 8:
                            launchSafFolderPicker();
                            break;
                        case 9:
                            launchSystemVideoPicker();
                            break;
                        case 10:
                            loadLibraryAsync();
                            break;
                    }
                })
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void showLanguageDialog() {
        String[] labels = {"Auto (System)", "العربية", "English"};
        String[] codes = {PlaybackPrefs.LANG_AUTO, PlaybackPrefs.LANG_AR, PlaybackPrefs.LANG_EN};
        int cur = 0;
        String saved = prefs.getLanguage();
        for (int i = 0; i < codes.length; i++) if (codes[i].equals(saved)) cur = i;

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.setting_language)
                .setSingleChoiceItems(labels, cur, (d, which) -> {
                    prefs.setLanguage(codes[which]);
                    d.dismiss();
                    recreate();
                })
                .show();
    }

    private void showDoubleTapDialog() {
        int[] values = {5, 10, 15, 30};
        String[] labels = {"5s", "10s", "15s", "30s"};
        int cur = 1;
        int saved = prefs.getDoubleTapSeconds();
        for (int i = 0; i < values.length; i++) if (values[i] == saved) cur = i;

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.setting_double_tap)
                .setSingleChoiceItems(labels, cur, (d, which) -> {
                    prefs.setDoubleTapSeconds(values[which]);
                    d.dismiss();
                })
                .show();
    }

    private void showSensitivityDialog() {
        String[] labels = {
                getString(R.string.sensitivity_low),
                getString(R.string.sensitivity_normal),
                getString(R.string.sensitivity_high)
        };
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.setting_sensitivity)
                .setSingleChoiceItems(labels, prefs.getSwipeSensitivity(), (d, which) -> {
                    prefs.setSwipeSensitivity(which);
                    d.dismiss();
                })
                .show();
    }

    private String getSensitivityLabel(int s) {
        if (s == SeekCalculator.SENSITIVITY_LOW) return getString(R.string.sensitivity_low);
        if (s == SeekCalculator.SENSITIVITY_HIGH) return getString(R.string.sensitivity_high);
        return getString(R.string.sensitivity_normal);
    }

    private class FolderAdapter extends BaseAdapter {
        private final LayoutInflater inflater = LayoutInflater.from(MainActivity.this);

        @Override
        public int getCount() {
            return displayedFolders.size();
        }

        @Override
        public FolderItem getItem(int position) {
            return displayedFolders.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            FolderHolder holder;
            if (convertView == null) {
                convertView = inflater.inflate(R.layout.item_folder, parent, false);
                holder = new FolderHolder();
                holder.thumbWrap = convertView.findViewById(R.id.folderThumbWrap);
                holder.thumb = convertView.findViewById(R.id.ivFolderThumb);
                holder.name = convertView.findViewById(R.id.tvFolderName);
                holder.meta = convertView.findViewById(R.id.tvFolderMeta);
                holder.path = convertView.findViewById(R.id.tvFolderPath);
                ThumbnailLoader.clipRoundedCorners(holder.thumbWrap, 10f);
                convertView.setTag(holder);
            } else {
                holder = (FolderHolder) convertView.getTag();
            }

            FolderItem item = getItem(position);
            holder.name.setText(item.name);
            String countLabel = (item.videoCount == 1)
                    ? getString(R.string.video_count_one)
                    : getString(R.string.video_count_many, item.videoCount);
            holder.meta.setText(countLabel + " • " + VideoItem.formatSize(item.totalSizeBytes));
            holder.path.setText(item.path);
            ThumbnailLoader.getInstance().load(MainActivity.this, item.coverVideoId, item.coverUriString, holder.thumb);
            return convertView;
        }
    }

    private static class FolderHolder {
        View thumbWrap;
        ImageView thumb;
        TextView name;
        TextView meta;
        TextView path;
    }

    private class VideoAdapter extends BaseAdapter {
        private final LayoutInflater inflater = LayoutInflater.from(MainActivity.this);
        private final SimpleDateFormat dateFormat = new SimpleDateFormat("MMM d", Locale.getDefault());
        private final boolean grid;

        VideoAdapter(boolean grid) {
            this.grid = grid;
        }

        @Override
        public int getCount() {
            return displayedVideos.size();
        }

        @Override
        public VideoItem getItem(int position) {
            return displayedVideos.get(position);
        }

        @Override
        public long getItemId(int position) {
            return displayedVideos.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            VideoHolder holder;
            if (convertView == null) {
                convertView = inflater.inflate(grid ? R.layout.item_video_grid : R.layout.item_video, parent, false);
                holder = new VideoHolder();
                holder.root = convertView.findViewById(R.id.videoRowRoot);
                holder.thumbWrap = convertView.findViewById(R.id.videoThumbWrap);
                holder.thumb = convertView.findViewById(R.id.ivVideoThumb);
                holder.duration = convertView.findViewById(R.id.tvVideoDuration);
                holder.progress = convertView.findViewById(R.id.pbWatchProgress);
                holder.title = convertView.findViewById(R.id.tvVideoTitle);
                holder.meta = convertView.findViewById(R.id.tvVideoMeta);
                holder.moreBtn = convertView.findViewById(R.id.btnVideoMore);
                ThumbnailLoader.clipRoundedCorners(holder.thumbWrap, 10f);
                convertView.setTag(holder);
            } else {
                holder = (VideoHolder) convertView.getTag();
            }

            VideoItem item = getItem(position);
            holder.title.setText(item.getCleanTitle());
            holder.duration.setText(VideoItem.formatDuration(item.durationMs));

            // Highlight the last played video when returning to this folder!
            String lastPlayed = navState.getLastPlayedUriInFolder();
            boolean isLastPlayed = lastPlayed != null && lastPlayed.equals(item.uriString);
            holder.root.setBackgroundResource(isLastPlayed ? R.drawable.bg_card_active : R.drawable.bg_card);

            StringBuilder meta = new StringBuilder();
            meta.append(VideoItem.formatSize(item.sizeBytes));
            if (!grid && item.width > 0 && item.height > 0) {
                meta.append(" • ").append(item.width).append("x").append(item.height);
            }
            if (item.dateAddedSec > 0) {
                meta.append(" • ").append(dateFormat.format(new Date(item.dateAddedSec * 1000L)));
            }
            holder.meta.setText(meta.toString());

            long savedPos = prefs.getPosition(item.uriString);
            if (savedPos > 500 && item.durationMs > 0) {
                int pct = (int) Math.min(100, (savedPos * 100L) / item.durationMs);
                holder.progress.setProgress(pct);
                holder.progress.setVisibility(View.VISIBLE);
            } else {
                holder.progress.setVisibility(View.GONE);
            }

            holder.root.setOnClickListener(v -> onVideoItemTapped(position, false));
            holder.root.setOnLongClickListener(v -> {
                showVideoContextMenu(v, item, position);
                return true;
            });
            holder.moreBtn.setOnClickListener(v -> showVideoContextMenu(v, item, position));
            holder.moreBtn.setFocusable(false);
            holder.moreBtn.setFocusableInTouchMode(false);
            ThumbnailLoader.getInstance().load(MainActivity.this, item.id, item.uriString, holder.thumb);
            return convertView;
        }
    }

    private static class VideoHolder {
        View root;
        View thumbWrap;
        ImageView thumb;
        TextView duration;
        ProgressBar progress;
        TextView title;
        TextView meta;
        ImageButton moreBtn;
    }
}
