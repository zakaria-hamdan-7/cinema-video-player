package com.cinemaplayer.app;

import android.graphics.Bitmap;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Compact pure-Java GIF89a animated encoder using a 216-color web-safe + 40-gray 256-color palette
 * and standard LZW compression so the GIF button works natively with zero external dependencies.
 */
public class AnimatedGifEncoder {
    private OutputStream out;
    private int width;
    private int height;
    private int delayCs = 12; // 120ms per frame (~8.3 fps)
    private boolean started = false;
    private boolean headerWritten = false;

    public void setFrameDelayMs(int ms) {
        this.delayCs = Math.max(2, ms / 10);
    }

    public boolean start(OutputStream os) {
        if (os == null) return false;
        this.out = os;
        this.started = true;
        this.headerWritten = false;
        return true;
    }

    public boolean addFrame(Bitmap bitmap) {
        if (!started || bitmap == null) return false;
        int targetW = headerWritten ? width : bitmap.getWidth();
        int targetH = headerWritten ? height : bitmap.getHeight();
        Bitmap frame = (bitmap.getWidth() == targetW && bitmap.getHeight() == targetH)
                ? bitmap
                : Bitmap.createScaledBitmap(bitmap, targetW, targetH, true);
        int[] pixels = new int[targetW * targetH];
        frame.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH);
        if (frame != bitmap) frame.recycle();
        return addFramePixels(targetW, targetH, pixels);
    }

    public boolean addFramePixels(int frameW, int frameH, int[] argbPixels) {
        if (!started || argbPixels == null || frameW <= 0 || frameH <= 0) return false;
        if (argbPixels.length < frameW * frameH) return false;
        try {
            if (!headerWritten) {
                width = frameW;
                height = frameH;
                writeHeader();
                headerWritten = true;
            }
            byte[] indexed = quantizeTo256(argbPixels);
            writeGraphicControlExt();
            writeImageDescriptor();
            writeLzwPixels(indexed);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public boolean finish() {
        if (!started) return false;
        started = false;
        try {
            out.write(0x3B); // GIF trailer
            out.flush();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void writeHeader() throws IOException {
        out.write("GIF89a".getBytes("US-ASCII"));
        writeShort(width);
        writeShort(height);
        // Global Color Table Flag = 1, Color Res = 7, Sort = 0, Size = 7 (256 entries)
        out.write(0xF7);
        out.write(0); // Background color index
        out.write(0); // Pixel aspect ratio

        // Write 256-entry Global Color Table: 6x6x6 RGB cube (0..215) + 40 grayscale ramp (216..255)
        for (int r = 0; r < 6; r++) {
            for (int g = 0; g < 6; g++) {
                for (int b = 0; b < 6; b++) {
                    out.write(r * 51);
                    out.write(g * 51);
                    out.write(b * 51);
                }
            }
        }
        for (int i = 0; i < 40; i++) {
            int v = (i * 255) / 39;
            out.write(v);
            out.write(v);
            out.write(v);
        }

        // NETSCAPE2.0 looping application extension (infinite loop)
        out.write(0x21);
        out.write(0xFF);
        out.write(11);
        out.write("NETSCAPE2.0".getBytes("US-ASCII"));
        out.write(3);
        out.write(1);
        writeShort(0); // loop forever
        out.write(0);
    }

    private void writeGraphicControlExt() throws IOException {
        out.write(0x21);
        out.write(0xF9);
        out.write(4);
        out.write(0x04); // dispose = do not dispose
        writeShort(delayCs);
        out.write(0); // transparent index unused
        out.write(0);
    }

    private void writeImageDescriptor() throws IOException {
        out.write(0x2C);
        writeShort(0);
        writeShort(0);
        writeShort(width);
        writeShort(height);
        out.write(0); // use global color table, non-interlaced
    }

    private byte[] quantizeTo256(int[] pixels) {
        byte[] outIdx = new byte[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            // If near-grayscale, map to smoother 40-step gray ramp (216..255)
            int max = Math.max(r, Math.max(g, b));
            int min = Math.min(r, Math.min(g, b));
            if (max - min <= 14) {
                int gray = (r * 30 + g * 59 + b * 11) / 100;
                int idx = 216 + (gray * 39 + 127) / 255;
                outIdx[i] = (byte) Math.min(255, Math.max(216, idx));
            } else {
                int ri = (r * 5 + 127) / 255;
                int gi = (g * 5 + 127) / 255;
                int bi = (b * 5 + 127) / 255;
                outIdx[i] = (byte) (ri * 36 + gi * 6 + bi);
            }
        }
        return outIdx;
    }

    private void writeLzwPixels(byte[] pixels) throws IOException {
        int minCodeSize = 8;
        out.write(minCodeSize);
        LzwEncoder encoder = new LzwEncoder(minCodeSize);
        encoder.encode(pixels, out);
        out.write(0); // block terminator
    }

    private void writeShort(int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
    }

    private static class LzwEncoder {
        private static final int HSIZE = 5003;
        private final int initCodeSize;
        private final int[] htab = new int[HSIZE];
        private final int[] codetab = new int[HSIZE];
        private final byte[] accum = new byte[256];
        private int aCount = 0;
        private int curAccum = 0;
        private int curBits = 0;
        private int nBits;
        private int maxcode;
        private int clearCode;
        private int eofCode;
        private int freeEnt;
        private boolean clearFlg;

        LzwEncoder(int colorDepth) {
            this.initCodeSize = Math.max(2, colorDepth);
        }

        void encode(byte[] pixels, OutputStream os) throws IOException {
            int gInitBits = initCodeSize + 1;
            clearFlg = false;
            nBits = gInitBits;
            maxcode = (1 << nBits) - 1;
            clearCode = 1 << initCodeSize;
            eofCode = clearCode + 1;
            freeEnt = clearCode + 2;
            aCount = 0;
            curAccum = 0;
            curBits = 0;

            clearHash();
            output(clearCode, os);

            if (pixels.length == 0) {
                output(eofCode, os);
                return;
            }

            int ent = pixels[0] & 0xFF;
            int hshift = 0;
            for (int fcode = HSIZE; fcode < 65536; fcode *= 2) hshift++;
            hshift = 8 - hshift;

            for (int idx = 1; idx < pixels.length; idx++) {
                int c = pixels[idx] & 0xFF;
                int fcode = (c << 12) + ent;
                int i = (c << hshift) ^ ent;

                if (htab[i] == fcode) {
                    ent = codetab[i];
                    continue;
                } else if (htab[i] >= 0) {
                    int disp = HSIZE - i;
                    if (i == 0) disp = 1;
                    boolean found = false;
                    while (true) {
                        i -= disp;
                        if (i < 0) i += HSIZE;
                        if (htab[i] == fcode) {
                            ent = codetab[i];
                            found = true;
                            break;
                        }
                        if (htab[i] < 0) break;
                    }
                    if (found) continue;
                }

                output(ent, os);
                ent = c;
                if (freeEnt < 4096) {
                    codetab[i] = freeEnt++;
                    htab[i] = fcode;
                } else {
                    clearHash();
                    freeEnt = clearCode + 2;
                    clearFlg = true;
                    output(clearCode, os);
                }
            }

            output(ent, os);
            output(eofCode, os);
        }

        private void clearHash() {
            for (int i = 0; i < HSIZE; i++) htab[i] = -1;
        }

        private void output(int code, OutputStream os) throws IOException {
            curAccum &= (1 << curBits) - 1;
            if (curBits > 0) curAccum |= (code << curBits);
            else curAccum = code;
            curBits += nBits;

            while (curBits >= 8) {
                charOut((byte) (curAccum & 0xFF), os);
                curAccum >>= 8;
                curBits -= 8;
            }

            if (freeEnt > maxcode || clearFlg) {
                if (clearFlg) {
                    nBits = initCodeSize + 1;
                    maxcode = (1 << nBits) - 1;
                    clearFlg = false;
                } else {
                    nBits++;
                    maxcode = (nBits == 12) ? 4096 : (1 << nBits) - 1;
                }
            }

            if (code == eofCode) {
                while (curBits > 0) {
                    charOut((byte) (curAccum & 0xFF), os);
                    curAccum >>= 8;
                    curBits -= 8;
                }
                flushChar(os);
            }
        }

        private void charOut(byte c, OutputStream os) throws IOException {
            accum[aCount++] = c;
            if (aCount >= 254) flushChar(os);
        }

        private void flushChar(OutputStream os) throws IOException {
            if (aCount > 0) {
                os.write(aCount);
                os.write(accum, 0, aCount);
                aCount = 0;
            }
        }
    }
}
