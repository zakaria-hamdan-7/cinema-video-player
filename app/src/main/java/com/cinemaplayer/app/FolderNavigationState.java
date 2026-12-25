package com.cinemaplayer.app;

/**
 * Pure state machine managing folder-level navigation so entering a folder, playing a video,
 * and pressing Back ALWAYS returns cleanly to the exact same folder and scroll position.
 */
public class FolderNavigationState {

    public static final int BACK_EXIT_APP = 0;
    public static final int BACK_TO_ROOT_FOLDERS = 1;

    private String currentFolderId;
    private String currentFolderName;
    private boolean currentFolderIsSaf;
    private int rootScrollPos;
    private int rootScrollTop;
    private int folderScrollPos;
    private int folderScrollTop;
    private String lastPlayedUriInFolder;

    public boolean isInsideFolder() {
        return currentFolderId != null;
    }

    public String getCurrentFolderId() {
        return currentFolderId;
    }

    public String getCurrentFolderName() {
        return currentFolderName;
    }

    public boolean isCurrentFolderSaf() {
        return currentFolderIsSaf;
    }

    public int getRootScrollPos() {
        return rootScrollPos;
    }

    public int getRootScrollTop() {
        return rootScrollTop;
    }

    public int getFolderScrollPos() {
        return folderScrollPos;
    }

    public int getFolderScrollTop() {
        return folderScrollTop;
    }

    public String getLastPlayedUriInFolder() {
        return lastPlayedUriInFolder;
    }

    public void enterFolder(String folderId, String folderName, boolean isSaf, int currentRootPos, int currentRootTop) {
        this.rootScrollPos = Math.max(0, currentRootPos);
        this.rootScrollTop = currentRootTop;
        this.currentFolderId = folderId;
        this.currentFolderName = folderName != null ? folderName : "";
        this.currentFolderIsSaf = isSaf;
        this.folderScrollPos = 0;
        this.folderScrollTop = 0;
        this.lastPlayedUriInFolder = null;
    }

    public void restoreFolder(String folderId, String folderName, boolean isSaf, int savedPos, int savedTop) {
        this.currentFolderId = folderId;
        this.currentFolderName = folderName != null ? folderName : "";
        this.currentFolderIsSaf = isSaf;
        this.folderScrollPos = Math.max(0, savedPos);
        this.folderScrollTop = savedTop;
    }

    public void onLaunchVideoFromCurrentFolder(int scrollPos, int scrollTop, String videoUri) {
        this.folderScrollPos = Math.max(0, scrollPos);
        this.folderScrollTop = scrollTop;
        this.lastPlayedUriInFolder = videoUri;
    }

    public void onReturnFromPlayer(String finalPlayedUri) {
        if (finalPlayedUri != null && !finalPlayedUri.isEmpty()) {
            this.lastPlayedUriInFolder = finalPlayedUri;
        }
        // Invariant: currentFolderId, currentFolderName, folderScrollPos, and folderScrollTop remain preserved!
    }

    public int handleBackPress() {
        if (isInsideFolder()) {
            currentFolderId = null;
            currentFolderName = null;
            currentFolderIsSaf = false;
            folderScrollPos = 0;
            folderScrollTop = 0;
            lastPlayedUriInFolder = null;
            return BACK_TO_ROOT_FOLDERS;
        }
        return BACK_EXIT_APP;
    }

    public void resetToRootIfMissing(boolean folderStillExists) {
        if (isInsideFolder() && !folderStillExists) {
            handleBackPress();
        }
    }
}
