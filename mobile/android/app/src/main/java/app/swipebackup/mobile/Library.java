package app.swipebackup.mobile;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import android.graphics.ImageDecoder;
import android.media.MediaMetadataRetriever;
import com.getcapacitor.JSObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import static android.provider.MediaStore.MediaColumns.*;
import static android.provider.MediaStore.Files.FileColumns.*;

final class Library {
    private static final String[] COLUMNS = {
        _ID, VOLUME_NAME, MEDIA_TYPE, DISPLAY_NAME, SIZE, DATE_MODIFIED, GENERATION_MODIFIED
    };
    private final ContentResolver resolver;
    private final SharedPreferences history;
    private static final String SKIPPED = "skipped_v05";
    private static final int LIMIT = 50;
    private final List<String> skipped = new ArrayList<>();
    private volatile Map<String, Item> page = Map.of();

    Library(ContentResolver resolver, SharedPreferences history) {
        this.resolver = resolver;
        this.history = history;
        String keys = history.getString(SKIPPED, "");
        if (!keys.isEmpty()) skipped.addAll(Arrays.asList(keys.split("\n")));
    }

    static final class Item {
        final String key, name;
        final boolean video;
        final long bytes, modified;
        final Uri uri, fileUri;

        Item(Cursor row) {
            long id = row.getLong(0);
            String volume = row.getString(1);
            video = row.getInt(2) == MEDIA_TYPE_VIDEO;
            name = row.getString(3);
            bytes = row.getLong(4);
            modified = row.getLong(5) * 1000L;
            fileUri = ContentUris.withAppendedId(MediaStore.Files.getContentUri(volume), id);
            uri = ContentUris.withAppendedId(video ? MediaStore.Video.Media.getContentUri(volume)
                    : MediaStore.Images.Media.getContentUri(volume), id);
            key = uri + ":" + row.getLong(6) + ":" + modified + ":" + bytes;
        }

        JSObject json() {
            return new JSObject().put("key", key).put("name", name).put("bytes", bytes)
                    .put("modified", modified).put("video", video);
        }
    }

    JSObject load() {
        Map<String, Item> next = new HashMap<>();
        JSONArray cards = new JSONArray();
        String selection = MEDIA_TYPE + " IN (" + MEDIA_TYPE_IMAGE + "," + MEDIA_TYPE_VIDEO + ") AND "
                + SIZE + " > 0 AND " + IS_PENDING + " = 0 AND " + IS_TRASHED + " = 0";
        try (Cursor rows = resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                COLUMNS, selection, null, DATE_MODIFIED + " DESC, " + _ID + " DESC")) {
            if (rows == null) throw new IllegalStateException("MediaStore unavailable");
            while (next.size() < 50 && rows.moveToNext()) {
                Item item = new Item(rows);
                if (!history.contains(item.key)) {
                    next.put(item.key, item);
                    cards.put(item.json());
                }
            }
        }
        // One bounded query for skipped files, even across page boundaries and app restarts.
        // Recheck the entire key so an edited or inaccessible file cannot replace a skipped one.
        JSONArray recent = new JSONArray();
        if (!skipped.isEmpty()) {
            String[] ids = new String[skipped.size()];
            for (int i = 0; i < ids.length; i++) {
                String key = skipped.get(i);
                ids[i] = key.substring(key.lastIndexOf('/') + 1).split(":", 2)[0];
            }
            String slots = String.join(",", Collections.nCopies(ids.length, "?"));
            try (Cursor rows = resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                    COLUMNS, selection + " AND " + _ID + " IN (" + slots + ")", ids, null)) {
                if (rows != null) {
                    while (rows.moveToNext()) {
                        Item item = new Item(rows);
                        if (skipped.contains(item.key)) next.put(item.key, item);
                    }
                }
            }
            for (String key : skipped) {
                Item item = next.get(key);
                if (item != null) recent.put(item.json());
            }
        }
        page = next;
        return new JSObject().put("items", cards).put("skipped", recent);
    }

    Item current(String key) {
        Item item = page.get(key);
        if (item == null) throw new IllegalStateException("Card no longer available");
        return verify(resolver, item.fileUri, key, item.name);
    }

    static Item verify(ContentResolver resolver, Uri fileUri, String key, String name) {
        try (Cursor row = resolver.query(fileUri, COLUMNS, null, null, null)) {
            if (row != null && row.moveToFirst()) {
                Item now = new Item(row);
                if (key.equals(now.key) && now.name.equals(name)) return now;
            }
        }
        throw new IllegalStateException("Media changed");
    }

    static Bitmap photo(ContentResolver resolver, Uri uri, int maxWidth, int maxHeight) throws IOException {
        // MediaStore thumbnails can already be cropped. Decode the full frame at a bounded size,
        // leaving EXIF orientation to ImageDecoder and preserving both dimensions.
        ImageDecoder.Source source = ImageDecoder.createSource(resolver, uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            double scale = Math.min(1.0, Math.min((double) maxWidth / width, (double) maxHeight / height));
            decoder.setTargetSize(Math.max(1, (int) Math.round(width * scale)),
                    Math.max(1, (int) Math.round(height * scale)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    private Bitmap poster(Uri uri) throws IOException {
        try (MediaMetadataRetriever video = new MediaMetadataRetriever()) {
            try (android.os.ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "r")) {
                if (file == null) throw new IOException("Video unavailable");
                video.setDataSource(file.getFileDescriptor());
            }
            Bitmap frame = video.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 960, 1440);
            if (frame == null) throw new IOException("No video frame");
            return frame;
        }
    }

    String preview(String key) throws IOException {
        Item item = current(key);
        Bitmap bitmap = item.video ? poster(item.uri) : photo(resolver, item.uri, 1200, 1800);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException("Preview unavailable");
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } finally {
            bitmap.recycle();
        }
    }

    void mark(String key, boolean backup) {
        // The old reviewed flags cannot distinguish backups from skips. Never infer history from them.
        skipped.remove(key);
        if (!backup) skipped.add(0, key);
        if (skipped.size() > LIMIT) skipped.remove(LIMIT);
        history.edit().putBoolean(key, true).putString(SKIPPED, String.join("\n", skipped)).apply();
    }
}
