package com.cinemaplayer.app;

import android.content.Context;
import android.content.SharedPreferences;

public class PlaybackPrefs {
    private static final String PREF_NAME = "cinema_player_prefs";
    private static final String KEY_POS_PREFIX = "pos_";
    private static final String KEY_SORT_MODE = "sort_mode";
    private static final String KEY_REPEAT_MODE = "repeat_mode";
    private static final String KEY_GRID_MODE = "grid_mode";
    private static final String KEY_LANGUAGE = "app_language";
    private static final String KEY_RESUME_ENABLED = "resume_enabled";
    private static final String KEY_DOUBLE_TAP_SEC = "double_tap_sec";
    private static final String KEY_SWIPE_SENSITIVITY = "swipe_sensitivity";
    private static final String KEY_REMEMBER_BRIGHTNESS = "remember_brightness";
    private static final String KEY_SAVED_BRIGHTNESS = "saved_brightness";
    private static final String KEY_SUB_SIZE_IDX = "sub_size_idx";
    private static final String KEY_SUB_BOX_BG = "sub_box_bg";
    private static final String KEY_AUTO_ORIENTATION = "auto_orientation";
    private static final String KEY_AUTO_PIP = "auto_pip";
    private static final String KEY_BG_AUDIO_ENABLED = "bg_audio_enabled";

    // Active folder state persistence
    private static final String KEY_LAST_FOLDER_ID = "last_folder_id";
    private static final String KEY_LAST_FOLDER_NAME = "last_folder_name";
    private static final String KEY_LAST_FOLDER_IS_SAF = "last_folder_is_saf";
    private static final String KEY_LAST_SCROLL_POS = "last_scroll_pos";
    private static final String KEY_LAST_SCROLL_TOP = "last_scroll_top";

    // Continue watching banner state
    private static final String KEY_CW_URI = "cw_uri";
    private static final String KEY_CW_TITLE = "cw_title";
    private static final String KEY_CW_FOLDER_ID = "cw_folder_id";
    private static final String KEY_CW_FOLDER_NAME = "cw_folder_name";
    private static final String KEY_CW_PATH = "cw_path";
    private static final String KEY_CW_DURATION = "cw_duration";
    private static final String KEY_CW_POSITION = "cw_position";

    public static final int SORT_DATE_DESC = 0;
    public static final int SORT_DATE_ASC = 1;
    public static final int SORT_NAME_ASC = 2;
    public static final int SORT_SIZE_DESC = 3;
    public static final int SORT_DURATION_DESC = 4;

    public static final int REPEAT_NEXT_IN_FOLDER = 0;
    public static final int REPEAT_ONE = 1;
    public static final int REPEAT_OFF = 2;

    public static final String LANG_AUTO = "auto";
    public static final String LANG_AR = "ar";
    public static final String LANG_EN = "en";

    private final SharedPreferences prefs;

    public PlaybackPrefs(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void savePosition(String uriString, long positionMs, long durationMs) {
        if (uriString == null || durationMs <= 0) return;
        long toSave = (positionMs >= durationMs - 1000) ? 0 : Math.max(0, positionMs);
        prefs.edit().putLong(KEY_POS_PREFIX + uriString.hashCode(), toSave).apply();
    }

    public long getPosition(String uriString) {
        if (uriString == null) return 0;
        return prefs.getLong(KEY_POS_PREFIX + uriString.hashCode(), 0);
    }

    public void saveContinueWatching(
            String uriString,
            String title,
            String folderId,
            String folderName,
            String path,
            long positionMs,
            long durationMs) {
        if (uriString == null || durationMs <= 0) return;
        SharedPreferences.Editor ed = prefs.edit();
        if (positionMs >= durationMs - 1000) {
            // Completed video; keep metadata cleared if same URI
            if (uriString.equals(prefs.getString(KEY_CW_URI, null))) {
                ed.remove(KEY_CW_URI);
            }
        } else {
            ed.putString(KEY_CW_URI, uriString)
              .putString(KEY_CW_TITLE, title != null ? title : "Video")
              .putString(KEY_CW_FOLDER_ID, folderId != null ? folderId : "")
              .putString(KEY_CW_FOLDER_NAME, folderName != null ? folderName : "")
              .putString(KEY_CW_PATH, path != null ? path : "")
              .putLong(KEY_CW_POSITION, Math.max(0, positionMs))
              .putLong(KEY_CW_DURATION, durationMs);
        }
        ed.apply();
    }

    public ContinueWatchingItem getContinueWatching() {
        String uri = prefs.getString(KEY_CW_URI, null);
        if (uri == null || uri.isEmpty()) return null;
        long dur = prefs.getLong(KEY_CW_DURATION, 0);
        long pos = prefs.getLong(KEY_CW_POSITION, 0);
        if (dur <= 0 || pos <= 0) return null;
        return new ContinueWatchingItem(
                uri,
                prefs.getString(KEY_CW_TITLE, "Video"),
                prefs.getString(KEY_CW_FOLDER_ID, ""),
                prefs.getString(KEY_CW_FOLDER_NAME, ""),
                prefs.getString(KEY_CW_PATH, ""),
                pos,
                dur
        );
    }

    public void clearContinueWatching() {
        prefs.edit().remove(KEY_CW_URI).apply();
    }

    public static class ContinueWatchingItem {
        public final String uriString;
        public final String title;
        public final String folderId;
        public final String folderName;
        public final String filePath;
        public final long positionMs;
        public final long durationMs;

        public ContinueWatchingItem(
                String uriString,
                String title,
                String folderId,
                String folderName,
                String filePath,
                long positionMs,
                long durationMs) {
            this.uriString = uriString;
            this.title = title;
            this.folderId = folderId;
            this.folderName = folderName;
            this.filePath = filePath;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
        }
    }

    public void setSortMode(int mode) {
        prefs.edit().putInt(KEY_SORT_MODE, mode).apply();
    }

    public int getSortMode() {
        return prefs.getInt(KEY_SORT_MODE, SORT_DATE_DESC);
    }

    public void setRepeatMode(int mode) {
        prefs.edit().putInt(KEY_REPEAT_MODE, mode).apply();
    }

    public int getRepeatMode() {
        return prefs.getInt(KEY_REPEAT_MODE, REPEAT_NEXT_IN_FOLDER);
    }

    public void setGridMode(boolean grid) {
        prefs.edit().putBoolean(KEY_GRID_MODE, grid).apply();
    }

    public boolean isGridMode() {
        return prefs.getBoolean(KEY_GRID_MODE, false);
    }

    public void setLanguage(String lang) {
        prefs.edit().putString(KEY_LANGUAGE, lang).apply();
    }

    public String getLanguage() {
        return prefs.getString(KEY_LANGUAGE, LANG_AUTO);
    }

    public void setResumeEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_RESUME_ENABLED, enabled).apply();
    }

    public boolean isResumeEnabled() {
        return prefs.getBoolean(KEY_RESUME_ENABLED, true);
    }

    public void setDoubleTapSeconds(int seconds) {
        prefs.edit().putInt(KEY_DOUBLE_TAP_SEC, seconds).apply();
    }

    public int getDoubleTapSeconds() {
        return prefs.getInt(KEY_DOUBLE_TAP_SEC, 10);
    }

    public void setSwipeSensitivity(int sensitivity) {
        prefs.edit().putInt(KEY_SWIPE_SENSITIVITY, sensitivity).apply();
    }

    public int getSwipeSensitivity() {
        return prefs.getInt(KEY_SWIPE_SENSITIVITY, SeekCalculator.SENSITIVITY_NORMAL);
    }

    public void setRememberBrightness(boolean remember) {
        prefs.edit().putBoolean(KEY_REMEMBER_BRIGHTNESS, remember).apply();
    }

    public boolean isRememberBrightness() {
        return prefs.getBoolean(KEY_REMEMBER_BRIGHTNESS, true);
    }

    public void setSavedBrightness(float brightness) {
        prefs.edit().putFloat(KEY_SAVED_BRIGHTNESS, brightness).apply();
    }

    public float getSavedBrightness() {
        return prefs.getFloat(KEY_SAVED_BRIGHTNESS, -1f);
    }

    public void setSubtitleSizeIndex(int idx) {
        prefs.edit().putInt(KEY_SUB_SIZE_IDX, idx).apply();
    }

    public int getSubtitleSizeIndex() {
        return prefs.getInt(KEY_SUB_SIZE_IDX, 1);
    }

    public void setSubtitleBoxBackground(boolean enabled) {
        prefs.edit().putBoolean(KEY_SUB_BOX_BG, enabled).apply();
    }

    public boolean isSubtitleBoxBackground() {
        return prefs.getBoolean(KEY_SUB_BOX_BG, false);
    }

    public void setAutoOrientation(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_ORIENTATION, enabled).apply();
    }

    public boolean isAutoOrientation() {
        return prefs.getBoolean(KEY_AUTO_ORIENTATION, true);
    }

    public void setAutoPip(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_PIP, enabled).apply();
    }

    public boolean isAutoPip() {
        return prefs.getBoolean(KEY_AUTO_PIP, false);
    }

    public void setBackgroundPlayEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_BG_AUDIO_ENABLED, enabled).apply();
    }

    public boolean isBackgroundPlayEnabled() {
        return prefs.getBoolean(KEY_BG_AUDIO_ENABLED, true);
    }

    public void saveActiveFolder(String folderId, String folderName, boolean isSaf, int scrollPos, int scrollTop) {
        SharedPreferences.Editor ed = prefs.edit();
        if (folderId == null) {
            ed.remove(KEY_LAST_FOLDER_ID)
              .remove(KEY_LAST_FOLDER_NAME)
              .putBoolean(KEY_LAST_FOLDER_IS_SAF, false)
              .putInt(KEY_LAST_SCROLL_POS, 0)
              .putInt(KEY_LAST_SCROLL_TOP, 0);
        } else {
            ed.putString(KEY_LAST_FOLDER_ID, folderId)
              .putString(KEY_LAST_FOLDER_NAME, folderName != null ? folderName : "")
              .putBoolean(KEY_LAST_FOLDER_IS_SAF, isSaf)
              .putInt(KEY_LAST_SCROLL_POS, scrollPos)
              .putInt(KEY_LAST_SCROLL_TOP, scrollTop);
        }
        ed.apply();
    }

    public String getLastFolderId() {
        return prefs.getString(KEY_LAST_FOLDER_ID, null);
    }

    public String getLastFolderName() {
        return prefs.getString(KEY_LAST_FOLDER_NAME, "");
    }

    public boolean isLastFolderSaf() {
        return prefs.getBoolean(KEY_LAST_FOLDER_IS_SAF, false);
    }

    public int getLastScrollPos() {
        return prefs.getInt(KEY_LAST_SCROLL_POS, 0);
    }

    public int getLastScrollTop() {
        return prefs.getInt(KEY_LAST_SCROLL_TOP, 0);
    }
}
