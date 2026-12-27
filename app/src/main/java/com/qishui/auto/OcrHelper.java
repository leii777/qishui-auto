package com.qishui.auto;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 离线中文 OCR（ML Kit 中文模型已打包进 APK，不依赖谷歌服务框架、不联网）
 */
public class OcrHelper {
    private TextRecognizer recognizer;

    private TextRecognizer getRecognizer() {
        if (recognizer == null) {
            recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        }
        return recognizer;
    }

    public List<NodeInfo> recognize(Bitmap bmp, String source) {
        return recognize(bmp, 1f, 0, 0, source);
    }

    /**
     * @param scale 原图像素 / 传入图片像素
     */
    public List<NodeInfo> recognize(Bitmap bmp, float scale, int offsetX, int offsetY, String source) {
        List<NodeInfo> out = new ArrayList<>();
        if (bmp == null) return out;
        try {
            InputImage image = InputImage.fromBitmap(bmp, 0);
            Text result = Tasks.await(getRecognizer().process(image), 12, TimeUnit.SECONDS);
            for (Text.TextBlock block : result.getTextBlocks()) {
                for (Text.Line line : block.getLines()) {
                    Rect r = line.getBoundingBox();
                    if (r == null) continue;
                    String t = line.getText();
                    if (t == null || t.trim().isEmpty()) continue;
                    int x1 = Math.round(r.left * scale) + offsetX;
                    int y1 = Math.round(r.top * scale) + offsetY;
                    int x2 = Math.round(r.right * scale) + offsetX;
                    int y2 = Math.round(r.bottom * scale) + offsetY;
                    out.add(new NodeInfo(t.trim(), (x1 + x2) / 2, (y1 + y2) / 2, x1, y1, x2, y2, source));
                }
            }
        } catch (Throwable t) {
            LogBus.add("OCR 异常: " + t.getClass().getSimpleName() + " " + String.valueOf(t.getMessage()));
        }
        return out;
    }

    public void close() {
        try {
            if (recognizer != null) recognizer.close();
        } catch (Throwable ignored) {
        }
        recognizer = null;
    }
}
