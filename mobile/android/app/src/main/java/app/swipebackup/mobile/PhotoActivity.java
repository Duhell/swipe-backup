package app.swipebackup.mobile;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;

import java.io.IOException;

/** Fullscreen inspection is isolated from deck gestures and never submits a review. */
public final class PhotoActivity extends Activity {
    private ImageButton close;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        ZoomPhoto photo = new ZoomPhoto();
        frame.addView(photo, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        ProgressBar loading = new ProgressBar(this);
        frame.addView(loading, new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        close = new ImageButton(this);
        close.setContentDescription("Close photo");
        close.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        close.setColorFilter(Color.WHITE);
        close.setBackgroundColor(0x99000000);
        close.setOnClickListener(v -> finish());
        int size = Math.round(48 * getResources().getDisplayMetrics().density);
        frame.addView(close, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START));
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            var cutout = insets.getInsets(WindowInsets.Type.displayCutout());
            v.setPadding(cutout.left, cutout.top, cutout.right, cutout.bottom);
            return insets;
        });
        setContentView(frame);
        WindowInsetsController bars = getWindow().getInsetsController();
        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsets.Type.systemBars());

        new Thread(() -> {
            try {
                Bitmap bitmap = Library.photo(getContentResolver(), getIntent().getData(), 2880, 2880);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) { bitmap.recycle(); return; }
                    loading.setVisibility(View.GONE);
                    photo.setImageBitmap(bitmap);
                    photo.fit();
                });
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> {
                    setResult(PlayerActivity.UNSUPPORTED);
                    finish();
                });
            }
        }, "fullscreen-photo").start();
    }

    private final class ZoomPhoto extends ImageView {
        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector pinch;
        private final GestureDetector taps;
        private float zoom = 1, scale = 1, x, y;

        ZoomPhoto() {
            super(PhotoActivity.this);
            setScaleType(ScaleType.MATRIX);
            pinch = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    zoomAt(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });
            taps = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }
                @Override public boolean onSingleTapConfirmed(MotionEvent event) { return performClick(); }
                @Override public boolean onDoubleTap(MotionEvent event) {
                    zoomAt(zoom > 1 ? 1 : 2.5f, event.getX(), event.getY());
                    return true;
                }
                @Override public boolean onScroll(MotionEvent start, MotionEvent end, float dx, float dy) {
                    if (zoom > 1 && !pinch.isInProgress() && end.getPointerCount() == 1) {
                        x -= dx;
                        y -= dy;
                        drawFrame();
                    }
                    return true;
                }
            });
        }

        @Override public boolean performClick() {
            super.performClick();
            close.setVisibility(close.isShown() ? INVISIBLE : VISIBLE);
            return true;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            pinch.onTouchEvent(event);
            taps.onTouchEvent(event);
            return true;
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            fit();
        }

        private void fit() {
            if (getDrawable() == null || getWidth() == 0 || getHeight() == 0) return;
            scale = Math.min((float) getWidth() / getDrawable().getIntrinsicWidth(),
                    (float) getHeight() / getDrawable().getIntrinsicHeight());
            zoom = 1;
            x = y = 0;
            drawFrame();
        }

        private void zoomAt(float target, float focusX, float focusY) {
            if (getDrawable() == null) return;
            float next = Math.max(1, Math.min(6, target));
            x = focusX - (focusX - x) * next / zoom;
            y = focusY - (focusY - y) * next / zoom;
            zoom = next;
            drawFrame();
        }

        private float clamp(float offset, float gap) {
            return gap >= 0 ? gap / 2 : Math.max(gap, Math.min(0, offset));
        }

        private void drawFrame() {
            float factor = scale * zoom;
            x = clamp(x, getWidth() - factor * getDrawable().getIntrinsicWidth());
            y = clamp(y, getHeight() - factor * getDrawable().getIntrinsicHeight());
            matrix.setScale(factor, factor);
            matrix.postTranslate(x, y);
            setImageMatrix(matrix);
        }
    }
}
