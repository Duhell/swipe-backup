package app.swipebackup.mobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;

/** Network and file IO run independently of the WebView and thumbnail loader. */
public final class TransferService extends Service {
    private static final String CHANNEL = "backup";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    static volatile long activeId;
    static volatile int progress;
    private volatile boolean stopped;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "PC backups",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification notice = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Swipe Backup").setContentText("Backing up to your PC")
                .setSmallIcon(R.drawable.ic_upload).setOngoing(true).setContentIntent(open).build();
        startForeground(1, notice);
        worker.execute(() -> {
            TransferQueue queue = TransferQueue.get(this);
            try {
                TransferQueue.Job job;
                while (!stopped && (job = queue.next()) != null) {
                    progress = 0;
                    activeId = job.id;
                    queue.finish(job, transfer(job));
                }
            } finally {
                activeId = 0;
                stopSelfResult(startId);
            }
        });
        return START_NOT_STICKY;
    }

    private String transfer(TransferQueue.Job job) {
        try {
            SharedPreferences prefs = getSharedPreferences("pc", MODE_PRIVATE);
            Map<String, ?> pc = prefs.getAll();
            if (!job.pc.equals(pc.get("address"))) return "Reconnect to the original PC to retry.";
            Receiver receiver = new Receiver(job.pc, (String) pc.get("pin"));
            receiver.pair();
            Library.Item item = job.verify(getContentResolver());
            try (InputStream source = getContentResolver().openInputStream(MediaStore.setRequireOriginal(item.uri))) {
                if (source == null) return "Could not open the original file.";
                job.duplicateHash = receiver.send(item.name, item.bytes, item.modified, source, percent -> progress = percent);
            }
            job.verify(getContentResolver());
            return null;
        } catch (Receiver.Rejected e) {
            return e.getMessage();
        } catch (IOException e) {
            return "Could not finish the transfer. Check Wi-Fi and the PC folder before retrying.";
        } catch (JSONException e) {
            return "The PC did not confirm the file size and checksum. Check the PC copy before retrying.";
        } catch (SecurityException | UnsupportedOperationException e) {
            return "Allow original media access in Android settings.";
        } catch (RuntimeException e) {
            return "The file changed or is unavailable.";
        }
    }

    @Override public void onTimeout(int startId, int fgsType) {
        stopped = true;
        stopSelf();
    }

    @Override public void onDestroy() {
        stopped = true;
        worker.shutdownNow();
        super.onDestroy();
    }
}
