package com.cinemaplayer.app;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MediaRepository {

    public static class LibrarySnapshot {
        public final List<FolderItem> folders;
        public final Map<String, List<VideoItem>> videosByFolder;

        public LibrarySnapshot(List<FolderItem> folders, Map<String, List<VideoItem>> videosByFolder) {
            this.folders = folders;
            this.videosByFolder = videosByFolder;
        }
    }

    public static LibrarySnapshot loadLibrary(Context context, int sortMode) {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;

        List<String> projectionList = new ArrayList<>();
        projectionList.add(MediaStore.Video.Media._ID);
        projectionList.add(MediaStore.Video.Media.TITLE);
        projectionList.add(MediaStore.Video.Media.DISPLAY_NAME);
        projectionList.add(MediaStore.Video.Media.DURATION);
        projectionList.add(MediaStore.Video.Media.SIZE);
        projectionList.add(MediaStore.Video.Media.DATE_ADDED);
        projectionList.add(MediaStore.Video.Media.WIDTH);
        projectionList.add(MediaStore.Video.Media.HEIGHT);
        projectionList.add(MediaStore.Video.Media.BUCKET_ID);
        projectionList.add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);
        projectionList.add(MediaStore.Video.Media.DATA);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projectionList.add(MediaStore.Video.Media.RELATIVE_PATH);
        }

        String[] projection = projectionList.toArray(new String[0]);
        String sortOrder = MediaStore.Video.Media.DATE_ADDED + " DESC";

        Map<String, FolderItem> folderMap = new LinkedHashMap<>();
        Map<String, List<VideoItem>> videosByFolder = new LinkedHashMap<>();

        try (Cursor cursor = resolver.query(collection, projection, null, null, sortOrder)) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
                int titleCol = cursor.getColumnIndex(MediaStore.Video.Media.TITLE);
                int nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME);
                int durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION);
                int sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE);
                int dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED);
                int wCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH);
                int hCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT);
                int bucketIdCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID);
                int bucketNameCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);
                int dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA);
                int relPathCol = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                        ? cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                        : -1;

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0;
                    if (size <= 0) continue;

                    String title = titleCol >= 0 ? cursor.getString(titleCol) : "";
                    String displayName = nameCol >= 0 ? cursor.getString(nameCol) : title;
                    long duration = durCol >= 0 ? cursor.getLong(durCol) : 0;
                    long dateAdded = dateCol >= 0 ? cursor.getLong(dateCol) : 0;
                    int width = wCol >= 0 ? cursor.getInt(wCol) : 0;
                    int height = hCol >= 0 ? cursor.getInt(hCol) : 0;

                    String filePath = dataCol >= 0 ? cursor.getString(dataCol) : null;
                    String relPath = relPathCol >= 0 ? cursor.getString(relPathCol) : null;
                    String bucketId = bucketIdCol >= 0 ? cursor.getString(bucketIdCol) : null;
                    String bucketName = bucketNameCol >= 0 ? cursor.getString(bucketNameCol) : null;

                    String folderPath = relPath;
                    if ((folderPath == null || folderPath.isEmpty()) && filePath != null) {
                        File parent = new File(filePath).getParentFile();
                        if (parent != null) {
                            folderPath = parent.getAbsolutePath();
                        }
                    }
                    if (folderPath == null) folderPath = "Internal Storage";
                    if (bucketName == null || bucketName.trim().isEmpty()) {
                        bucketName = extractFolderName(folderPath);
                    }
                    if (bucketId == null || bucketId.trim().isEmpty()) {
                        bucketId = String.valueOf(folderPath.hashCode());
                    }

                    Uri contentUri = ContentUris.withAppendedId(collection, id);
                    VideoItem item = new VideoItem(
                            id,
                            contentUri.toString(),
                            title,
                            displayName,
                            bucketId,
                            bucketName,
                            folderPath,
                            filePath,
                            duration,
                            size,
                            dateAdded,
                            width,
                            height
                    );

                    FolderItem folder = folderMap.get(bucketId);
                    if (folder == null) {
                        folder = new FolderItem(
                                bucketId,
                                bucketName,
                                cleanDisplayPath(folderPath),
                                id,
                                contentUri.toString(),
                                dateAdded
                        );
                        folderMap.put(bucketId, folder);
                        videosByFolder.put(bucketId, new ArrayList<>());
                    }
                    folder.videoCount++;
                    folder.totalSizeBytes += size;
                    if (dateAdded > folder.latestDateSec) {
                        folder.latestDateSec = dateAdded;
                        folder.coverVideoId = id;
                        folder.coverUriString = contentUri.toString();
                    }
                    videosByFolder.get(bucketId).add(item);
                }
            }
        } catch (Exception ignored) {
        }

        Comparator<VideoItem> videoComparator = getVideoComparator(sortMode);
        for (List<VideoItem> list : videosByFolder.values()) {
            Collections.sort(list, videoComparator);
        }

        List<FolderItem> folders = new ArrayList<>(folderMap.values());
        Collections.sort(folders, getFolderComparator(sortMode));

        return new LibrarySnapshot(folders, videosByFolder);
    }

    /**
     * Loads all video files from a user-selected SAF folder tree (e.g., SD card or custom folder).
     */
    public static List<VideoItem> loadSafFolderVideos(Context context, String treeUriString, String folderName, int sortMode) {
        List<VideoItem> result = new ArrayList<>();
        if (treeUriString == null || treeUriString.isEmpty()) return result;
        try {
            Uri treeUri = Uri.parse(treeUriString);
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
            String[] proj = {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
            };
            ContentResolver cr = context.getContentResolver();
            try (Cursor c = cr.query(childrenUri, proj, null, null, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        String childDocId = c.getString(0);
                        String name = c.getString(1);
                        String mime = c.getString(2);
                        long size = c.getLong(3);
                        long lastModMs = c.getLong(4);

                        boolean isVideo = (mime != null && mime.startsWith("video/"))
                                || hasVideoExtension(name);
                        if (!isVideo) continue;

                        Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId);
                        long durMs = 0;
                        int w = 0, h = 0;
                        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                        try {
                            mmr.setDataSource(context, fileUri);
                            String dStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                            String wStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                            String hStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                            if (dStr != null) durMs = Long.parseLong(dStr);
                            if (wStr != null) w = Integer.parseInt(wStr);
                            if (hStr != null) h = Integer.parseInt(hStr);
                        } catch (Exception ignored) {
                        } finally {
                            try { mmr.release(); } catch (Exception ignored) {}
                        }

                        result.add(new VideoItem(
                                -Math.abs(fileUri.toString().hashCode()),
                                fileUri.toString(),
                                name,
                                name,
                                treeUriString,
                                folderName != null ? folderName : "Folder",
                                folderName != null ? folderName : "Folder",
                                "",
                                durMs,
                                size,
                                lastModMs / 1000L,
                                w,
                                h
                        ));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        Collections.sort(result, getVideoComparator(sortMode));
        return result;
    }

    public static String extractSafFolderName(Uri treeUri) {
        if (treeUri == null) return "Folder";
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId != null) {
                int slash = docId.lastIndexOf('/');
                if (slash >= 0 && slash < docId.length() - 1) return docId.substring(slash + 1);
                int colon = docId.lastIndexOf(':');
                if (colon >= 0 && colon < docId.length() - 1) return docId.substring(colon + 1);
            }
        } catch (Exception ignored) {
        }
        return "Folder";
    }

    private static boolean hasVideoExtension(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm")
                || lower.endsWith(".mov") || lower.endsWith(".avi") || lower.endsWith(".3gp")
                || lower.endsWith(".m4v") || lower.endsWith(".ts");
    }

    private static Comparator<VideoItem> getVideoComparator(int sortMode) {
        switch (sortMode) {
            case PlaybackPrefs.SORT_DATE_ASC:
                return (a, b) -> Long.compare(a.dateAddedSec, b.dateAddedSec);
            case PlaybackPrefs.SORT_NAME_ASC:
                return (a, b) -> a.getCleanTitle().compareToIgnoreCase(b.getCleanTitle());
            case PlaybackPrefs.SORT_SIZE_DESC:
                return (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes);
            case PlaybackPrefs.SORT_DURATION_DESC:
                return (a, b) -> Long.compare(b.durationMs, a.durationMs);
            case PlaybackPrefs.SORT_DATE_DESC:
            default:
                return (a, b) -> Long.compare(b.dateAddedSec, a.dateAddedSec);
        }
    }

    private static Comparator<FolderItem> getFolderComparator(int sortMode) {
        switch (sortMode) {
            case PlaybackPrefs.SORT_DATE_ASC:
                return (a, b) -> Long.compare(a.latestDateSec, b.latestDateSec);
            case PlaybackPrefs.SORT_NAME_ASC:
                return (a, b) -> a.name.compareToIgnoreCase(b.name);
            case PlaybackPrefs.SORT_SIZE_DESC:
                return (a, b) -> Long.compare(b.totalSizeBytes, a.totalSizeBytes);
            case PlaybackPrefs.SORT_DATE_DESC:
            default:
                return (a, b) -> Long.compare(b.latestDateSec, a.latestDateSec);
        }
    }

    private static String extractFolderName(String path) {
        if (path == null || path.isEmpty()) return "Videos";
        String cleaned = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        int idx = cleaned.lastIndexOf('/');
        if (idx >= 0 && idx < cleaned.length() - 1) {
            return cleaned.substring(idx + 1);
        }
        return cleaned.isEmpty() ? "Internal Storage" : cleaned;
    }

    private static String cleanDisplayPath(String path) {
        if (path == null) return "";
        String p = path.replace("/storage/emulated/0/", "");
        if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p.isEmpty() ? "Internal Storage" : p;
    }
}
