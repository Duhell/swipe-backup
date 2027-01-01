package app.swipebackup.mobile;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup.LayoutParams;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.MediaController;
import android.widget.VideoView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** Private, local playback only. Closing the player never reviews or queues the video. */
public final class PlayerActivity extends Activity {
    static final int UNSUPPORTED = RESULT_FIRST_USER;
    private VideoView video;
    private MediaController controls;
    private int position;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) position = state.getInt("position");
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        ViewCompat.setOnApplyWindowInsetsListener(frame, (v, insets) -> {
            var safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        video = new VideoView(this);
        frame.addView(video, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        controls = new MediaController(this);
        video.setMediaController(controls);
        video.setOnPreparedListener(player -> video.post(() -> {
            if (video.isAttachedToWindow() && !isFinishing()) controls.show(2500);
        }));
        video.setOnCompletionListener(player -> {
            video.seekTo(0);
            controls.show(0);
        });
        video.setOnErrorListener((player, what, extra) -> {
            setResult(UNSUPPORTED);
            finish();
            return true;
        });
        ImageButton close = new ImageButton(this);
        close.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        close.setContentDescription("Close video");
        close.setColorFilter(Color.WHITE);
        close.setBackgroundColor(0x99000000);
        close.setOnClickListener(view -> finish());
        int size = Math.round(48 * getResources().getDisplayMetrics().density);
        frame.addView(close, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START));
        setContentView(frame);
        video.setVideoURI(getIntent().getData());
        if (position > 0) video.seekTo(position);
        if (state == null) video.start();
    }

    @Override protected void onPause() {
        position = video.getCurrentPosition();
        video.pause();
        controls.hide();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("position", position);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        video.stopPlayback();
        super.onDestroy();
    }
}
