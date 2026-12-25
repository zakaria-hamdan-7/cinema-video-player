package com.cinemaplayer.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight background frame preview extractor for smooth scrub-preview thumbnails
 * while swiping horizontally or dragging the timeline seekbar.
 */
public class FramePreviewExtractor {

    public interface Callback {
        void onFrameReady(Bitmap bitmap);
    }

    private final Context appContext;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<Integer, Bitmap> frameCache;
    private final AtomicInteger requestToken = new AtomicInteger(0);

    private MediaMetadataRetriever retriever;
    private String currentUri;
    private boolean released = false;

    public FramePreviewExtractor(Context context) {
        this.appContext = context.getApplicationContext();
        this.frameCache = new LruCache<Integer, Bitmap>(28) {
            @Override
            protected int sizeOf(Integer key, Bitmap value) {
                return 1;
            }
        };
    }

    public void setVideoUri(final String uriString) {
        requestToken.incrementAndGet();
        frameCache.evictAll();
        executor.execute(() -> {
            if (released) return;
            closeRetrieverLocked();
            currentUri = uriString;
            if (uriString == null || uriString.isEmpty()) return;
            try {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                r.setDataSource(appContext, Uri.parse(uriString));
                retriever = r;
            } catch (Exception ignored) {
                closeRetrieverLocked();
            }
        });
    }

    /**
     * Requests a scaled scrub preview frame quantized to 1-second buckets for instant cache hits.
     */
    public void requestFrame(long positionMs, Callback callback) {
        if (released || callback == null) return;
        final int bucketSec = (int) Math.max(0, positionMs / 1000L);
        Bitmap cached = frameCache.get(bucketSec);
        if (cached != null && !cached.isRecycled()) {
            callback.onFrameReady(cached);
            return;
        }

        final int token = requestToken.incrementAndGet();
        executor.execute(() -> {
            if (released || token != requestToken.get() || retriever == null) return;
            try {
                long timeUs = bucketSec * 1_000_000L;
                Bitmap frame;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    frame = retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            240,
                            136
                    );
                } else {
                    Bitmap raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (raw != null) {
                        int tw = 240;
                        int th = Math.max(1, (raw.getHeight() * tw) / Math.max(1, raw.getWidth()));
                        frame = Bitmap.createScaledBitmap(raw, tw, th, true);
                        if (frame != raw) raw.recycle();
                    } else {
                        frame = null;
                    }
                }
                if (frame != null) {
                    frameCache.put(bucketSec, frame);
                    if (token == requestToken.get()) {
                        mainHandler.post(() -> {
                            if (!released && token == requestToken.get()) {
                                callback.onFrameReady(frame);
                            }
                        });
                    }
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void release() {
        released = true;
        requestToken.incrementAndGet();
        frameCache.evictAll();
        executor.execute(() -> {
            closeRetrieverLocked();
            executor.shutdown();
        });
    }

    private void closeRetrieverLocked() {
        if (retriever != null) {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
            retriever = null;
        }
    }
}
