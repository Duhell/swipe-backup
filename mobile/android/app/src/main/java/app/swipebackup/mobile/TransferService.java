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
    static volatile long speed, remaining;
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
                    speed = remaining = 0;
                    activeId = job.id;
                    try {
                        queue.finish(job, transfer(job));
                    } catch (IOException offline) {
                        if (job.receiver.isEmpty()) {
                            queue.finish(job, "Could not connect. Pair with the PC and retry.");
                            continue;
                        }
                        queue.waitForPc(job);
                        // A short outage can recover even with the WebView in the background.
                        // Longer outages resume via the foreground status check.
                        if (!(offline instanceof Receiver.Rejected)) reconnect(queue, job);
                    }
                }
            } finally {
                activeId = 0;
                stopSelfResult(startId);
            }
        });
        return START_NOT_STICKY;
    }

    private void reconnect(TransferQueue queue, TransferQueue.Job job) {
        activeId = 0;
        for (int seconds : new int[]{3, 8, 20}) {
            try {
                Thread.sleep(seconds * 1000L);
                if (stopped || queue.next() != null) return;
                Map<String, ?> pc = getSharedPreferences("pc", MODE_PRIVATE).getAll();
                if (!job.receiver.equals(pc.get("receiver"))) return;
                String address = (String) pc.get("address");
                new Receiver(address, (String) pc.get("pin")).pair(job.receiver);
                queue.resume(address, job.receiver);
                return;
            } catch (InterruptedException | Receiver.Rejected e) {
                return;
            } catch (IOException ignored) {
                // A network outage is not a verified transfer.
            }
        }
    }

    private String transfer(TransferQueue.Job job) throws IOException {
        boolean paired = false;
        try {
            SharedPreferences prefs = getSharedPreferences("pc", MODE_PRIVATE);
            Map<String, ?> pc = prefs.getAll();
            String address = (String) pc.get("address");
            if (job.receiver.isEmpty() ? !job.pc.equals(address) : !job.receiver.equals(pc.get("receiver"))) {
                return "Reconnect to the original PC to retry.";
            }
            Receiver receiver = new Receiver(address, (String) pc.get("pin"));
            receiver.pair(job.receiver);
            paired = true;
            Library.Item item = job.verify(getContentResolver());
            if (receiver.free >= 0 && receiver.free < item.bytes) return "Not enough free space on the PC.";
            remaining = item.bytes;
            try (InputStream source = getContentResolver().openInputStream(MediaStore.setRequireOriginal(item.uri))) {
                if (source == null) return "Could not open the original file.";
                long start = android.os.SystemClock.elapsedRealtime();
                job.duplicateHash = receiver.send(item, source, sent -> {
                    remaining = item.bytes - sent;
                    progress = (int) (sent * 100L / item.bytes);
                    speed = sent * 1000L / Math.max(100, android.os.SystemClock.elapsedRealtime() - start);
                });
            }
            job.verify(getContentResolver());
            return null;
        } catch (Receiver.Rejected e) {
            if (e.status == 401 || e.status == 409 || e.status == 429) throw e;
            return e.getMessage();
        } catch (IOException e) {
            if (!paired) throw e;
            // A server can answer probes but repeatedly drop a large upload.
            // Cap retransmissions across app restarts until the user retries.
            if (job.interruptions < 3 && (e instanceof java.net.SocketException
                    || e instanceof java.net.SocketTimeoutException || e instanceof java.io.EOFException)) {
                TransferQueue.get(this).interrupted(job);
                throw e;
            }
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
