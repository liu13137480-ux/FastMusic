package com.fastmusic.app;

import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.Hashtable;

/** 本地生成二维码位图（ZXing core，离线可用）。 */
final class QrCode {
    private QrCode() {
    }

    static Bitmap make(String text, int sizePx) {
        if (text == null || text.isEmpty() || sizePx <= 0) return null;
        try {
            Hashtable<EncodeHintType, Object> hints = new Hashtable<>();
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            int side = Math.max(160, sizePx);
            com.google.zxing.common.BitMatrix matrix = new QRCodeWriter().encode(
                    text, BarcodeFormat.QR_CODE, side, side, hints);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                int off = y * w;
                for (int x = 0; x < w; x++) {
                    pixels[off + x] = matrix.get(x, y) ? 0xFF111827 : 0xFFFFFFFF;
                }
            }
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bm.setPixels(pixels, 0, w, 0, 0, w, h);
            return bm;
        } catch (Throwable e) {
            return null;
        }
    }
}