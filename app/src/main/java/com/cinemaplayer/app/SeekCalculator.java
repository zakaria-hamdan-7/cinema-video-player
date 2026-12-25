package com.cinemaplayer.app;

/**
 * Pure, unit-testable math engine for gesture seeking, pinch-zoom, and video aspect transforms.
 */
public class SeekCalculator {

    public static final int SENSITIVITY_LOW = 0;
    public static final int SENSITIVITY_NORMAL = 1;
    public static final int SENSITIVITY_HIGH = 2;

    public static final int ASPECT_FIT = 0;
    public static final int ASPECT_CROP = 1;
    public static final int ASPECT_STRETCH = 2;
    public static final int ASPECT_16_9 = 3;
    public static final int ASPECT_ORIGINAL = 4;

    public static class SeekResult {
        public final long targetMs;
        public final long deltaMs;

        public SeekResult(long targetMs, long deltaMs) {
            this.targetMs = targetMs;
            this.deltaMs = deltaMs;
        }
    }

    public static class ScaleResult {
        public final float scaleX;
        public final float scaleY;

        public ScaleResult(float scaleX, float scaleY) {
            this.scaleX = scaleX;
            this.scaleY = scaleY;
        }
    }

    /**
     * Computes adaptive horizontal swipe seek target based on video duration, screen width, and sensitivity.
     */
    public static SeekResult computeHorizontalSeek(
            long startMs,
            long durationMs,
            float dxPx,
            float screenWidthPx,
            int sensitivity) {
        if (durationMs <= 0 || screenWidthPx <= 0f) {
            return new SeekResult(Math.max(0L, startMs), 0L);
        }

        long baseSpanMs;
        if (durationMs <= 60_000L) {
            baseSpanMs = durationMs;
        } else if (durationMs <= 300_000L) {
            baseSpanMs = Math.min(durationMs, 90_000L);
        } else {
            baseSpanMs = 120_000L;
        }

        float multiplier;
        if (sensitivity == SENSITIVITY_LOW) {
            multiplier = 0.65f;
        } else if (sensitivity == SENSITIVITY_HIGH) {
            multiplier = 1.55f;
        } else {
            multiplier = 1.0f;
        }

        long effectiveSpanMs = Math.max(5_000L, Math.min(durationMs, (long) (baseSpanMs * multiplier)));
        long rawDeltaMs = (long) ((dxPx / screenWidthPx) * effectiveSpanMs);
        long targetMs = clamp(startMs + rawDeltaMs, 0L, durationMs);
        return new SeekResult(targetMs, targetMs - startMs);
    }

    /**
     * Computes TextureView X/Y scale factors for a given aspect ratio mode and pinch-zoom multiplier.
     */
    public static ScaleResult computeTransformScale(
            int videoWidth,
            int videoHeight,
            int viewWidth,
            int viewHeight,
            int aspectMode,
            float pinchZoom) {
        if (videoWidth <= 0 || videoHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) {
            return new ScaleResult(1f, 1f);
        }

        float videoRatio = (float) videoWidth / (float) videoHeight;
        float viewRatio = (float) viewWidth / (float) viewHeight;

        float scaleX = 1f;
        float scaleY = 1f;

        switch (aspectMode) {
            case ASPECT_FIT:
                if (videoRatio > viewRatio) {
                    scaleY = viewRatio / videoRatio;
                } else {
                    scaleX = videoRatio / viewRatio;
                }
                break;

            case ASPECT_CROP:
                if (videoRatio > viewRatio) {
                    scaleX = videoRatio / viewRatio;
                } else {
                    scaleY = viewRatio / videoRatio;
                }
                break;

            case ASPECT_STRETCH:
                scaleX = 1f;
                scaleY = 1f;
                break;

            case ASPECT_16_9:
                float targetRatio = 16f / 9f;
                if (targetRatio > viewRatio) {
                    scaleY = viewRatio / targetRatio;
                } else {
                    scaleX = targetRatio / viewRatio;
                }
                break;

            case ASPECT_ORIGINAL:
                scaleX = (float) videoWidth / (float) viewWidth;
                scaleY = (float) videoHeight / (float) viewHeight;
                float maxScale = Math.max(scaleX, scaleY);
                if (maxScale > 1f) {
                    scaleX /= maxScale;
                    scaleY /= maxScale;
                }
                break;
        }

        float clampedZoom = clampFloat(pinchZoom, 0.5f, 3.0f);
        return new ScaleResult(scaleX * clampedZoom, scaleY * clampedZoom);
    }

    public static String formatSignedDelta(long deltaMs) {
        String sign = deltaMs >= 0 ? "+" : "-";
        return sign + VideoItem.formatDuration(Math.abs(deltaMs));
    }

    public static long clamp(long val, long min, long max) {
        return Math.max(min, Math.min(max, val));
    }

    public static float clampFloat(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }
}
