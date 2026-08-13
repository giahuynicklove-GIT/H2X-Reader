package com.artifex.mupdf.viewer;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * H2X on-device OCR engine.
 * Uses the bundled ML Kit Latin recognizer so OCR works offline after install.
 * Vietnamese and English both use the Latin recognizer.
 */
public final class H2XOcrEngine implements AutoCloseable {
    public static final class Block {
        public final String text;
        public final Rect bounds;
        Block(String text, Rect bounds) {
            this.text = text == null ? "" : text;
            this.bounds = bounds == null ? null : new Rect(bounds);
        }
    }

    public static final class Result {
        public final String text;
        public final ArrayList<Block> blocks;
        Result(String text, ArrayList<Block> blocks) {
            this.text = text == null ? "" : text;
            this.blocks = blocks == null ? new ArrayList<Block>() : blocks;
        }
        public boolean hasText() { return !text.trim().isEmpty(); }
    }

    public interface Callback {
        void onSuccess(Result result);
        void onError(Throwable error);
    }

    private final TextRecognizer recognizer;

    public H2XOcrEngine() {
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
    }

    public void recognize(Bitmap bitmap, final Callback callback) {
        if (bitmap == null || bitmap.isRecycled()) {
            if (callback != null) callback.onError(new IllegalArgumentException("OCR bitmap is empty"));
            return;
        }
        InputImage image = InputImage.fromBitmap(bitmap, 0);
        recognizer.process(image)
            .addOnSuccessListener(result -> {
                ArrayList<Block> blocks = new ArrayList<Block>();
                List<Text.TextBlock> source = result.getTextBlocks();
                if (source != null) {
                    for (Text.TextBlock b : source) {
                        if (b == null) continue;
                        blocks.add(new Block(b.getText(), b.getBoundingBox()));
                    }
                }
                if (callback != null) callback.onSuccess(new Result(result.getText(), blocks));
            })
            .addOnFailureListener(e -> {
                if (callback != null) callback.onError(e);
            });
    }

    @Override public void close() {
        try { recognizer.close(); } catch (Throwable ignored) {}
    }
}
