package com.cinemaplayer.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ThumbnailLoader {
    private static ThumbnailLoader instance;
    private final LruCache<String, Bitmap> cache;
    private final ExecutorService executor;
    private final Handler mainHandler;

    private ThumbnailLoader() {
        int maxMemKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        int cacheSizeKb = Math.min(maxMemKb / 6, 32 * 1024);
        cache = new LruCache<String, Bitmap>(cacheSizeKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        executor = Executors.newFixedThreadPool(3);
        mainHandler = new Handler(Looper.getMainLooper());
    }

    public static synchronized ThumbnailLoader getInstance() {
        if (instance == null) {
            instance = new ThumbnailLoader();
        }
        return instance;
    }

    public static void clipRoundedCorners(View view, float radiusDp) {
        if (view == null) return;
        final float radiusPx = radiusDp * view.getResources().getDisplayMetrics().density;
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
            }
        });
        view.setClipToOutline(true);
    }

    public void load(Context context, long videoId, String uriString, ImageView imageView) {
        if (uriString == null || uriString.isEmpty()) {
            imageView.setImageResource(R.drawable.ic_video_file);
            return;
        }
        imageView.setTag(uriString);
        Bitmap cached = cache.get(uriString);
        if (cached != null && !cached.isRecycled()) {
            imageView.setImageBitmap(cached);
            imageView.setAlpha(1f);
            return;
        }

        imageView.setImageDrawable(null);
        Context appCtx = context.getApplicationContext();

        executor.execute(() -> {
            Bitmap bmp = fetchThumbnail(appCtx, videoId, uriString);
            if (bmp != null) {
                cache.put(uriString, bmp);
            }
            mainHandler.post(() -> {
                if (uriString.equals(imageView.getTag())) {
                    if (bmp != null && !bmp.isRecycled()) {
                        imageView.setAlpha(0f);
                        imageView.setImageBitmap(bmp);
                        imageView.animate().alpha(1f).setDuration(150).start();
                    } else {
                        imageView.setAlpha(1f);
                        imageView.setImageResource(R.drawable.ic_video_file);
                    }
                }
            });
        });
    }

    @SuppressWarnings("deprecation")
    private Bitmap fetchThumbnail(Context context, long videoId, String uriString) {
        try {
            Uri uri = Uri.parse(uriString);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return context.getContentResolver().loadThumbnail(uri, new Size(360, 220), null);
            } else if (videoId > 0) {
                Bitmap b = MediaStore.Video.Thumbnails.getThumbnail(
                        context.getContentResolver(),
                        videoId,
                        MediaStore.Video.Thumbnails.MINI_KIND,
                        null
                );
                if (b != null) return b;
            }
        } catch (Exception ignored) {
        }

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, Uri.parse(uriString));
            Bitmap raw = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (raw != null && raw.getWidth() > 400) {
                int tw = 360;
                int th = Math.max(1, (raw.getHeight() * tw) / raw.getWidth());
                Bitmap scaled = Bitmap.createScaledBitmap(raw, tw, th, true);
                if (scaled != raw) raw.recycle();
                return scaled;
            }
            return raw;
        } catch (Exception ignored) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }
}
