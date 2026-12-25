package com.cinemaplayer.app;

public class FolderItem {
    public final String bucketId;
    public final String name;
    public final String path;
    public int videoCount;
    public long totalSizeBytes;
    public long latestDateSec;
    public long coverVideoId;
    public String coverUriString;

    public FolderItem(
            String bucketId,
            String name,
            String path,
            long coverVideoId,
            String coverUriString,
            long latestDateSec) {
        this.bucketId = bucketId;
        this.name = name;
        this.path = path;
        this.coverVideoId = coverVideoId;
        this.coverUriString = coverUriString;
        this.latestDateSec = latestDateSec;
        this.videoCount = 0;
        this.totalSizeBytes = 0;
    }
}
