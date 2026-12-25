package com.cinemaplayer.app;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Multi-format subtitle parser supporting SRT, WebVTT, and ASS/SSA,
 * with automatic UTF-8 / Windows-1256 (Arabic) charset detection and timing offset support.
 */
public class SubtitleParser {

    public static class Cue {
        public final long startMs;
        public final long endMs;
        public final String text;

        public Cue(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
        }
    }

    private static final Pattern TIME_RANGE = Pattern.compile(
            "(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})[,.](\\d{3})"
    );

    // ASS/SSA Dialogue: Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text
    private static final Pattern ASS_DIALOGUE = Pattern.compile(
            "^Dialogue:\\s*[^,]*,(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2}),(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2}),[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,(.*)$"
    );

    public static List<Cue> parse(InputStream in) throws IOException {
        if (in == null) return new ArrayList<>();
        byte[] raw = readAllBytes(in);
        String content = decodeSmart(raw);
        return parseString(content);
    }

    public static List<Cue> parseString(String content) throws IOException {
        if (content == null || content.isEmpty()) return new ArrayList<>();
        if (content.contains("[Events]") && content.contains("Dialogue:")) {
            return parseAss(content);
        }
        return parseSrtOrVtt(content);
    }

    /**
     * Decodes UTF-8 (with or without BOM), UTF-16, or automatically falls back to Windows-1256
     * (the most common legacy encoding for Arabic subtitle files).
     */
    public static String decodeSmart(byte[] raw) {
        if (raw == null || raw.length == 0) return "";
        // UTF-8 BOM
        if (raw.length >= 3 && (raw[0] & 0xFF) == 0xEF && (raw[1] & 0xFF) == 0xBB && (raw[2] & 0xFF) == 0xBF) {
            return new String(raw, 3, raw.length - 3, StandardCharsets.UTF_8);
        }
        // UTF-16 LE BOM
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xFE) {
            return new String(raw, 2, raw.length - 2, StandardCharsets.UTF_16LE);
        }
        // UTF-16 BE BOM
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFE && (raw[1] & 0xFF) == 0xFF) {
            return new String(raw, 2, raw.length - 2, StandardCharsets.UTF_16BE);
        }
        // Try strict UTF-8 decoding first
        CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return utf8.decode(ByteBuffer.wrap(raw)).toString();
        } catch (CharacterCodingException e) {
            // Fall back to Windows-1256 (Arabic)
            try {
                return new String(raw, Charset.forName("windows-1256"));
            } catch (Exception ignored) {
                return new String(raw, StandardCharsets.ISO_8859_1);
            }
        }
    }

    private static List<Cue> parseSrtOrVtt(String content) throws IOException {
        List<Cue> cues = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new StringReader(content));
        String line;
        long startMs = -1;
        long endMs = -1;
        StringBuilder textBuf = new StringBuilder();

        while ((line = reader.readLine()) != null) {
            if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                line = line.substring(1);
            }
            String trimmed = line.trim();

            if (trimmed.isEmpty()) {
                if (startMs >= 0 && textBuf.length() > 0) {
                    String cleaned = cleanTags(textBuf.toString().trim());
                    if (!cleaned.isEmpty()) {
                        cues.add(new Cue(startMs, endMs, cleaned));
                    }
                }
                startMs = -1;
                endMs = -1;
                textBuf.setLength(0);
                continue;
            }

            if (startMs < 0) {
                Matcher m = TIME_RANGE.matcher(trimmed);
                if (m.find()) {
                    startMs = toMillis(m.group(1), m.group(2), m.group(3), m.group(4));
                    endMs = toMillis(m.group(5), m.group(6), m.group(7), m.group(8));
                }
            } else {
                if (textBuf.length() > 0) textBuf.append('\n');
                textBuf.append(trimmed);
            }
        }

        if (startMs >= 0 && textBuf.length() > 0) {
            String cleaned = cleanTags(textBuf.toString().trim());
            if (!cleaned.isEmpty()) {
                cues.add(new Cue(startMs, endMs, cleaned));
            }
        }

        Collections.sort(cues, (a, b) -> Long.compare(a.startMs, b.startMs));
        return cues;
    }

    private static List<Cue> parseAss(String content) throws IOException {
        List<Cue> cues = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new StringReader(content));
        String line;
        while ((line = reader.readLine()) != null) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("Dialogue:")) continue;
            Matcher m = ASS_DIALOGUE.matcher(trimmed);
            if (m.find()) {
                long startMs = assToMillis(m.group(1), m.group(2), m.group(3), m.group(4));
                long endMs = assToMillis(m.group(5), m.group(6), m.group(7), m.group(8));
                String rawText = m.group(9);
                if (rawText != null) {
                    String text = cleanTags(rawText.replace("\\N", "\n").replace("\\n", "\n")).trim();
                    if (!text.isEmpty()) {
                        cues.add(new Cue(startMs, endMs, text));
                    }
                }
            }
        }
        Collections.sort(cues, (a, b) -> Long.compare(a.startMs, b.startMs));
        return cues;
    }

    public static String findCueText(List<Cue> cues, long positionMs) {
        return findCueText(cues, positionMs, 0L);
    }

    /**
     * Looks up active subtitle cue(s) at positionMs with an optional sync offset (positive delays subtitles,
     * negative advances them).
     */
    public static String findCueText(List<Cue> cues, long positionMs, long syncOffsetMs) {
        if (cues == null || cues.isEmpty()) return null;
        long adjustedPos = positionMs - syncOffsetMs;
        int lo = 0;
        int hi = cues.size() - 1;
        int candidate = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (cues.get(mid).startMs <= adjustedPos) {
                candidate = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (candidate < 0) return null;

        List<String> active = new ArrayList<>();
        for (int i = Math.max(0, candidate - 3); i <= candidate; i++) {
            Cue cue = cues.get(i);
            if (adjustedPos >= cue.startMs && adjustedPos <= cue.endMs) {
                active.add(cue.text);
            }
        }
        if (active.isEmpty()) return null;
        if (active.size() == 1) return active.get(0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < active.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(active.get(i));
        }
        return sb.toString();
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static long toMillis(String hStr, String mStr, String sStr, String msStr) {
        long h = (hStr != null && !hStr.isEmpty()) ? Long.parseLong(hStr) : 0;
        long m = Long.parseLong(mStr);
        long s = Long.parseLong(sStr);
        long ms = Long.parseLong(msStr);
        return (((h * 60) + m) * 60 + s) * 1000 + ms;
    }

    private static long assToMillis(String hStr, String mStr, String sStr, String csStr) {
        long h = Long.parseLong(hStr);
        long m = Long.parseLong(mStr);
        long s = Long.parseLong(sStr);
        long cs = Long.parseLong(csStr);
        return (((h * 60) + m) * 60 + s) * 1000 + cs * 10;
    }

    private static String cleanTags(String raw) {
        return raw.replaceAll("<[^>]+>", "").replaceAll("\\{[^}]*\\}", "");
    }
}
