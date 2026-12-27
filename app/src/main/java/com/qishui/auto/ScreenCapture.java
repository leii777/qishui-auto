package com.qishui.auto;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ColorSpace;
import android.graphics.Paint;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public class ScreenCapture {
    public static class ScaledImage {
        public final Bitmap bmp;
        public final float scale; // 原图像素 / bmp 像素
        public ScaledImage(Bitmap bmp, float scale) {
            this.bmp = bmp;
            this.scale = scale;
        }
    }

    public static Bitmap captureSync(AccessibilityService service, Executor executor) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
        final Bitmap[] out = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, new AccessibilityService.TakeScreenshotCallback() {
                @Override
                public void onSuccess(AccessibilityService.ScreenshotResult result) {
                    HardwareBuffer hwb = null;
                    try {
                        hwb = result.getHardwareBuffer();
                        ColorSpace cs = result.getColorSpace();
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hwb, cs);
                        if (hw != null) {
                            Bitmap sw = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hw.recycle();
                            out[0] = sw;
                        }
                    } catch (Throwable t) {
                        LogBus.add("截图转换失败: " + t.getMessage());
                    } finally {
                        try { if (hwb != null) hwb.close(); } catch (Throwable ignored) {}
                        latch.countDown();
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    latch.countDown();
                }
            });
            latch.await(3, TimeUnit.SECONDS);
        } catch (Throwable t) {
            LogBus.add("截屏调用异常: " + t.toString());
        }
        return out[0];
    }

    public static ScaledImage downscale(Bitmap src, int maxW) {
        if (src == null) return new ScaledImage(null, 1f);
        if (src.getWidth() <= maxW) return new ScaledImage(src, 1f);
        float scale = maxW / (float) src.getWidth();
        int nh = Math.max(1, Math.round(src.getHeight() * scale));
        Bitmap small = Bitmap.createScaledBitmap(src, maxW, nh, true);
        return new ScaledImage(small, 1f / scale);
    }

    /** 放大对比度，用于右上角浅色「领取成功 ×」二次识别 */
    public static Bitmap enhanceContrast(Bitmap src) {
        if (src == null) return null;
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint();
        float s = 2.2f, b = -75f;
        ColorMatrix cm = new ColorMatrix(new float[]{
                s, 0, 0, 0, b,
                0, s, 0, 0, b,
                0, 0, s, 0, b,
                0, 0, 0, 1f, 0
        });
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        c.drawBitmap(src, 0, 0, p);
        return out;
    }

    public static void recycleQuietly(Bitmap b) {
        try {
            if (b != null && !b.isRecycled()) b.recycle();
        } catch (Throwable ignored) {
        }
    }
}
