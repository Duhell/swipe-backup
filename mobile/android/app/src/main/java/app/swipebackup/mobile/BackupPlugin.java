package app.swipebackup.mobile;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.Settings;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.Manifest.permission.*;

@CapacitorPlugin(name = "Backup")
public class BackupPlugin extends Plugin {
    private Library library;
    private Receiver pending;
    private SharedPreferences connection;
    private ActivityResultLauncher<String[]> permissions;
    private ActivityResultLauncher<IntentSenderRequest> deletion;
    private PluginCall requesting, deleting;
    private final ExecutorService previews = Executors.newSingleThreadExecutor();
    private final ExecutorService checks = Executors.newSingleThreadExecutor();
    private final ExecutorService probes = Executors.newSingleThreadExecutor();
    private TransferQueue queue;
    private List<TransferQueue.Job> batch = List.of();
    private ActivityResultLauncher<Intent> manage;
    private PluginCall changing, playing;
    private ActivityResultLauncher<Intent> player;

    @Override
    public void load() {
        Context context = getContext();
        queue = TransferQueue.get(context);
        connection = context.getSharedPreferences("pc", Context.MODE_PRIVATE);
        // Preserve reviewed files and queued jobs, but never reuse a legacy plaintext PIN.
        if (connection.contains("pin")) {
            queue.disableAutomatic();
            connection.edit().remove("pin").putString("hint", connection.getString("address",""))
                    .remove("address").remove("receiver").apply();
        }
        library = new Library(context.getContentResolver(),
                context.getSharedPreferences("reviewed", Context.MODE_PRIVATE));
        permissions = bridge.registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                    if (requesting != null) requesting.resolve(status());
                    requesting = null;
                });
        manage = bridge.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (changing == null) return;
            connection.edit().putBoolean("auto", canManage()).apply();
            changing.resolve(status());
            changing = null;
        });
        player = bridge.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (playing == null) return;
            if (result.getResultCode() == PlayerActivity.UNSUPPORTED) {
                playing.reject("Cannot open this file. Check the file format and media access.");
            } else playing.resolve();
            playing = null;
        });
        deletion = bridge.registerForActivityResult(
                new ActivityResultContracts.StartIntentSenderForResult(), result -> {
                    if (deleting != null) complete(result.getResultCode() == Activity.RESULT_OK);
                });
    }

    // A link can only prefill the form. Never change the saved PC without confirmation.
    @Override
    protected void handleOnNewIntent(Intent intent) {
        Uri uri = intent.getData();
        if (!Intent.ACTION_VIEW.equals(intent.getAction()) || uri == null ||
                !"swipebackup".equals(uri.getScheme()) || !"pair".equals(uri.getHost())) return;
        String address = uri.getQueryParameter("address");
        if (address == null || address.length() > 21) return;
        try {
            Receiver.host(address);
            notifyListeners("pairLink", new JSObject().put("address", address), true);
        } catch (IOException ignored) {
            // Ignore malformed or non-local deep links.
        }
    }

    private boolean allowed(String permission) {
        return getContext().checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean canManage() {
        return Build.VERSION.SDK_INT >= 31 && MediaStore.canManageMedia(getContext());
    }

    private boolean automatic() {
        return connection.getBoolean("auto", false) && canManage();
    }

    @PluginMethod
    public void setAutomatic(PluginCall call) {
        boolean enabled = call.getBoolean("enabled", false);
        if (!enabled || canManage()) {
            connection.edit().putBoolean("auto", enabled).apply();
            if (!enabled) queue.disableAutomatic();
            call.resolve(status());
            return;
        }
        if (Build.VERSION.SDK_INT < 31) {
            call.reject("Automatic deletion requires Android 12 or newer.");
            return;
        }
        getActivity().runOnUiThread(() -> {
            if (changing != null) { call.reject("Permission request already open."); return; }
            changing = call;
            try {
                manage.launch(new Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA,
                        Uri.parse("package:" + getContext().getPackageName())));
            } catch (RuntimeException e) {
                changing = null;
                call.reject("Media management access is unavailable on this device.");
            }
        });
    }

    private JSObject status() {
        boolean full = Build.VERSION.SDK_INT >= 33
                ? allowed(READ_MEDIA_IMAGES) && allowed(READ_MEDIA_VIDEO)
                : allowed(READ_EXTERNAL_STORAGE);
        boolean any = full || (Build.VERSION.SDK_INT >= 33 &&
                (allowed(READ_MEDIA_IMAGES) || allowed(READ_MEDIA_VIDEO))) ||
                (Build.VERSION.SDK_INT >= 34 && allowed(READ_MEDIA_VISUAL_USER_SELECTED));
        return new JSObject().put("access", any).put("limited", any && !full)
                .put("supportsAuto", Build.VERSION.SDK_INT >= 31).put("auto", automatic())
                .put("hint", connection.getString("hint", ""))
                .put("device", connection.getString("device", ""))
                .put("address", connection.getString("address", ""));
    }

    @PluginMethod
    public void state(PluginCall call) {
        if (connection.getBoolean("auto", false) && !canManage()) {
            connection.edit().putBoolean("auto", false).apply();
            queue.disableAutomatic();
        }
        if (connection.contains("credential") && queue.next() != null && TransferService.activeId == 0) startTransfers();
        call.resolve(status());
    }

    @PluginMethod
    public void requestMedia(PluginCall call) {
        String[] needed = Build.VERSION.SDK_INT >= 34
                ? new String[]{READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION}
                : Build.VERSION.SDK_INT >= 33
                ? new String[]{READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION}
                : new String[]{READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION};
        getActivity().runOnUiThread(() -> {
            if (requesting != null) { call.reject("Media request already open."); return; }
            requesting = call;
            permissions.launch(needed);
        });
    }

    @PluginMethod
    public void settings(PluginCall call) {
        getActivity().startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getContext().getPackageName())));
        call.resolve();
    }

    @PluginMethod
    public void list(PluginCall call) {
        try {
            Set<String> selected = new HashSet<>();
            JSONArray ids = call.getArray("albums");
            if (ids != null) {
                for (int i = 0; i < ids.length(); i++) selected.add(ids.optString(i));
            }
            call.resolve(library.load(selected));
        } catch (RuntimeException e) {
            call.reject("Could not read your library. Check media access in Settings.");
        }
    }

    @PluginMethod
    public void gallery(PluginCall call) {
        call.resolve(library.gallery(Math.max(0, call.getInt("offset", 0))));
    }

    @PluginMethod
    public void preview(PluginCall call) {
        previews.execute(() -> {
            try {
                call.resolve(new JSObject().put("url", library.preview(call.getString("key"), call.getBoolean("small", false))));
            } catch (IOException | RuntimeException e) {
                call.reject("Preview unavailable. Refresh your library.");
            }
        });
    }

    @PluginMethod
    public void threshold(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            if (getActivity().hasWindowFocus()) {
                bridge.getWebView().performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void openReleases(PluginCall call) {
        try {
            getActivity().startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://github.com/Duhell/swipe-backup/releases/latest")));
            call.resolve();
        } catch (RuntimeException e) {
            call.reject("Could not open browser.");
        }
    }

    @PluginMethod
    public void openMedia(PluginCall call) {
        try {
            Library.Item item = library.current(call.getString("key"));
            Class<?> viewer = item.video ? PlayerActivity.class : PhotoActivity.class;
            getActivity().runOnUiThread(() -> {
                if (playing != null) { call.reject("Viewer already open."); return; }
                playing = call;
                try {
                    player.launch(new Intent(getContext(), viewer).setData(item.uri));
                } catch (RuntimeException e) {
                    playing = null;
                    call.reject("Could not open the viewer.");
                }
            });
        } catch (RuntimeException e) {
            call.reject("File unavailable. Refresh your library.");
        }
    }

    @Override protected void handleOnDestroy() {
        previews.shutdownNow();
        checks.shutdownNow();
        probes.shutdownNow();
    }

    private void startTransfers() {
        try {
            getContext().startForegroundService(new Intent(getContext(), TransferService.class));
        } catch (IllegalStateException | SecurityException e) {
            // Already persisted. A foreground resume will restart the worker.
        }
    }

    @PluginMethod
    public void review(PluginCall call) {
        String key = call.getString("key");
        boolean backup = call.getBoolean("backup", false);
        try {
            Library.Item item = library.current(key);
            if (backup) {
                String pc = connection.getString("address", "");
                if (pc.isEmpty()) { call.reject("Pair your PC first."); return; }
                queue.enqueue(item, pc, connection.getString("receiver", ""), automatic());
            }
            library.mark(key, backup);
            if (backup) startTransfers();
            call.resolve();
        } catch (RuntimeException e) {
            call.reject("Could not save this swipe. Refresh your library and check storage.");
        }
    }

    @PluginMethod
    public void transfers(PluginCall call) {
        call.resolve(queue.snapshot(call.getBoolean("details", false),
                connection.getString("address", ""), connection.getString("receiver", "")));
    }

    // Never block swipes or previews on a LAN timeout. Ignore a late probe after re-pairing.
    @PluginMethod
    public void probe(PluginCall call) {
        probes.execute(() -> {
            JSObject result = new JSObject().put("phone", Receiver.phoneFree());
            java.util.Map<String, ?> prefs = connection.getAll();
            String address = (String) prefs.get("address");
            if (address != null) {
                try {
                    Receiver receiver = Receiver.trusted(prefs);
                    String known = (String) prefs.get("receiver");
                    String id = receiver.pair(known == null ? "" : known);
                    if (prefs.equals(connection.getAll())) {
                        if (!id.isEmpty() && (known == null || known.isEmpty())) {
                            connection.edit().putString("receiver", id).apply();
                        }
                        result.put("online", true).put("free", receiver.free);
                        if (queue.resume(address, id)) startTransfers();
                    }
                } catch (Receiver.Rejected e) {
                    result.put("issue", e.getMessage()).put("checkAgain", e.status == 409 || e.status == 429);
                } catch (IOException e) {
                    result.put("online", false);
                }
            }
            call.resolve(result);
        });
    }

    @PluginMethod
    public void retry(PluginCall call) {
        queue.retry(connection.getString("address", ""), connection.getString("receiver", ""));
        startTransfers();
        call.resolve();
    }

    private Set<Long> confirmedIds(PluginCall call) {
        Set<Long> ids = new HashSet<>();
        JSONArray input = call.getArray("ids");
        if (input != null) {
            for (int i = 0; i < input.length(); i++) ids.add(input.optLong(i, -1));
        }
        return ids;
    }

    @PluginMethod
    public void keep(PluginCall call) {
        long id = call.getData().optLong("id", -1);
        if (id > 0) queue.keepFailed(id);
        else queue.keepSaved(confirmedIds(call));
        call.resolve();
    }

    @PluginMethod
    public void inspectPc(PluginCall call) {
        pending = null;
        try {
            pending = Receiver.discover(call.getString("address", ""));
            if (pending.reconnect(connection)) {
                String address = pending.address;
                connection.edit().putString("address", address).apply();
                pending = null;
                queue.resume(address, connection.getString("receiver", ""));
                if (queue.next() != null) startTransfers();
                call.resolve(new JSObject().put("reconnected", true));
            } else {
                call.resolve(new JSObject().put("fingerprint", pending.fingerprint()));
            }
        } catch (Receiver.Rejected e) {
            call.reject(e.getMessage());
        } catch (IOException e) {
            call.reject("Check the PC address and open Swipe Backup v0.8 or newer.");
        }
    }

    @PluginMethod
    public void pair(PluginCall call) {
        String address = call.getString("address", "");
        Receiver receiver = pending;
        if (receiver == null || !address.equals(receiver.address)
                || !receiver.fingerprint().equals(call.getString("fingerprint"))) {
            call.reject("Check the PC fingerprint again.");
            return;
        }
        try {
            receiver.enroll(call.getString("pin", ""));
            String id = receiver.pair("");
            receiver.remember(connection, id);
            pending = null;
            queue.resume(address, id);
            if (queue.next() != null) startTransfers();
            call.resolve(status());
        } catch (Receiver.Rejected e) {
            call.reject(e.getMessage());
        } catch (IOException e) {
            call.reject("Could not establish a secure connection. Check both PC ports and the fingerprint.");
        }
    }

    @PluginMethod
    public void forget(PluginCall call) {
        if (TransferService.activeId != 0) {
            call.reject("Wait for the current transfer to finish.");
            return;
        }
        queue.disableAutomatic();
        connection.edit().clear().apply();
        pending = null;
        call.resolve(status());
    }

    // The WebView never specifies a URI for deletion. Only native verified receipts
    // qualify, and the original must still be the exact MediaStore generation sent.
    @PluginMethod
    public void removeSaved(PluginCall call) {
        boolean auto = call.getBoolean("automatic", false);
        if (auto && !automatic()) {
            queue.disableAutomatic();
            call.resolve();
            return;
        }
        checks.execute(() -> checkSaved(call, auto));
    }

    private Library.Item cleanupItem(TransferQueue.Job job) throws IOException {
        try {
            return job.verify(getContext().getContentResolver());
        } catch (RuntimeException changed) {
            // A missing or edited item must not block every future manual batch.
            queue.unverified(job, "Original changed or unavailable. Check photo access.");
            throw new IOException(changed);
        }
    }

    private void checkSaved(PluginCall call, boolean auto) {
        List<TransferQueue.Job> selected = queue.saved(auto, confirmedIds(call));
        if (selected.isEmpty()) {
            call.resolve();
            return;
        }
        java.util.Map<String, ?> pc = connection.getAll();
        String id = (String) pc.get("receiver");
        List<Uri> uris = new ArrayList<>();
        try {
            Receiver receiver = Receiver.trusted(pc);
            if (id == null || id.isEmpty()) throw new IOException("Missing receiver");
            receiver.pair(id);
            for (TransferQueue.Job job : selected) {
                if (job.receiver.isEmpty() ? !job.pc.equals(pc.get("address")) : !job.receiver.equals(id)) {
                    throw new IOException("Different PC");
                }
                Library.Item item = cleanupItem(job);
                String hash;
                try (InputStream input = getContext().getContentResolver()
                        .openInputStream(MediaStore.setRequireOriginal(item.uri))) {
                    hash = Receipt.originalHash(input, item.bytes);
                } catch (IOException | RuntimeException unreadable) {
                    queue.unverified(job, "Cannot read the original. Check photo access.");
                    throw unreadable;
                }
                if ((job.duplicateHash != null && !job.duplicateHash.equals(hash))
                        || !receiver.stillSaved(item.bytes, hash)) {
                    queue.unverified(job, "No matching PC copy. Check the backup folder and retry.");
                    call.reject("No matching PC copy. Originals kept. Check the backup folder and retry in Queue.");
                    return;
                }
            }
            // No partial request if a file changed or the user kept a copy during the checks.
            for (TransferQueue.Job job : selected) {
                if (!queue.eligible(job, auto)) throw new IOException("Selection changed");
                uris.add(cleanupItem(job).uri);
            }
        } catch (IOException | RuntimeException unavailable) {
            if (auto) queue.resolve(selected.get(0), false);
            call.reject("Originals kept. Check photo access and the connection to the original PC, then try again in Queue.");
            return;
        }
        getActivity().runOnUiThread(() -> {
            if (deleting != null || !getActivity().hasWindowFocus() || !pc.equals(connection.getAll())
                    || (auto && !automatic())) {
                call.resolve();
                return;
            }
            deleting = call;
            batch = selected;
            try {
                PendingIntent request = MediaStore.createDeleteRequest(getContext().getContentResolver(), uris);
                deletion.launch(new IntentSenderRequest.Builder(request).build());
            } catch (RuntimeException e) {
                complete(false);
            }
        });
    }

    private void complete(boolean removed) {
        for (TransferQueue.Job job : batch) queue.resolve(job, removed);
        deleting.resolve(new JSObject().put("removed", removed).put("count", batch.size()));
        deleting = null;
        batch = List.of();
    }
}
