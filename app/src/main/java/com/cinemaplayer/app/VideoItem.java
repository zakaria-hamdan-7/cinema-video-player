package com.cinemaplayer.app;

import java.util.Locale;

public class VideoItem {
    public final long id;
    public final String uriString;
    public final String title;
    public final String displayName;
    public final String folderId;
    public final String folderName;
    public final String folderPath;
    public final String filePath;
    public final long durationMs;
    public final long sizeBytes;
    public final long dateAddedSec;
    public final int width;
    public final int height;

    public VideoItem(
            long id,
            String uriString,
            String title,
            String displayName,
            String folderId,
            String folderName,
            String folderPath,
            String filePath,
            long durationMs,
            long sizeBytes,
            long dateAddedSec,
            int width,
            int height) {
        this.id = id;
        this.uriString = uriString;
        this.title = title;
        this.displayName = displayName;
        this.folderId = folderId;
        this.folderName = folderName;
        this.folderPath = folderPath;
        this.filePath = filePath;
        this.durationMs = durationMs;
        this.sizeBytes = sizeBytes;
        this.dateAddedSec = dateAddedSec;
        this.width = width;
        this.height = height;
    }

    public String getCleanTitle() {
        String name = (displayName != null && !displayName.isEmpty()) ? displayName : title;
        if (name == null) return "Video";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            return name.substring(0, dot);
        }
        return name;
    }

    public static String formatDuration(long ms) {
        if (ms < 0) ms = 0;
        long totalSeconds = ms / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }
}
