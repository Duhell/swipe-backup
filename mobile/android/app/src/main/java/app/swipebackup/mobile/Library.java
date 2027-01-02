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
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import static android.provider.MediaStore.MediaColumns.*;
import static android.provider.MediaStore.Files.FileColumns.*;

final class Library {
    private static final String[] COLUMNS = {
        _ID, VOLUME_NAME, MEDIA_TYPE, DISPLAY_NAME, SIZE, DATE_MODIFIED, GENERATION_MODIFIED, RELATIVE_PATH
    };
    private final ContentResolver resolver;
    private final SharedPreferences history;
    private static final String SKIPPED = "skipped_v05";
    private static final int LIMIT = 50;
    private final List<String> skipped = new ArrayList<>();
    private final List<Item> gallery = new ArrayList<>();
    private volatile Map<String, Item> page = Map.of();

    Library(ContentResolver resolver, SharedPreferences history) {
        this.resolver = resolver;
        this.history = history;
        String keys = history.getString(SKIPPED, "");
        if (!keys.isEmpty()) skipped.addAll(Arrays.asList(keys.split("\n")));
    }

    static final class Item {
        final String key, name, album;
        final boolean video;
        final long bytes, modified;
        final Uri uri, fileUri;

        Item(Cursor row) {
            long id = row.getLong(0);
            String volume = row.getString(1);
            String directory = row.getString(7);
            album = volume + ":" + (directory == null ? "" : directory);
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
                    .put("album", album).put("modified", modified).put("video", video);
        }
    }

    JSObject load(Set<String> selected) {
        Map<String, Item> next = new HashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<Item> kept = new ArrayList<>();
        int remaining = 0;
        JSONArray cards = new JSONArray();
        String selection = MEDIA_TYPE + " IN (" + MEDIA_TYPE_IMAGE + "," + MEDIA_TYPE_VIDEO + ") AND "
                + SIZE + " > 0 AND " + IS_PENDING + " = 0 AND " + IS_TRASHED + " = 0";
        try (Cursor rows = resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                COLUMNS, selection, null, DATE_MODIFIED + " DESC, " + _ID + " DESC")) {
            if (rows == null) throw new IllegalStateException("MediaStore unavailable");
            while (rows.moveToNext()) {
                Item item = new Item(rows);
                counts.putIfAbsent(item.album, 0);
                boolean included = selected.isEmpty() || selected.contains(item.album);
                if (!history.contains(item.key)) {
                    counts.merge(item.album, 1, Integer::sum);
                    if (!included) continue;
                    remaining++;
                    if (remaining <= LIMIT) {
                        next.put(item.key, item);
                        cards.put(item.json());
                    }
                } else if (included && (!history.getBoolean(item.key, true) || skipped.contains(item.key))) {
                    // v0.5 used true for both actions. Only its explicit rewind list is recoverable.
                    next.put(item.key, item);
                    kept.add(item);
                }
            }
        }
        JSONArray recent = new JSONArray();
        for (String key : skipped) {
            Item item = next.get(key);
            if (item != null) recent.put(item.json());
        }
        JSONArray albums = new JSONArray();
        counts.forEach((id, count) -> albums.put(new JSObject().put("id", id).put("remaining", count)));
        gallery.clear();
        gallery.addAll(kept);
        page = next;
        return new JSObject().put("items", cards).put("skipped", recent).put("albums", albums)
                .put("remaining", remaining).put("kept", gallery.size());
    }

    JSObject gallery(int offset) {
        JSONArray items = new JSONArray();
        for (int i = offset; i < gallery.size() && i < offset + 36; i++) items.put(gallery.get(i).json());
        return new JSObject().put("items", items);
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

    String preview(String key, boolean small) throws IOException {
        Item item = current(key);
        Bitmap bitmap = small ? resolver.loadThumbnail(item.uri, new android.util.Size(320, 320), null)
                : item.video ? poster(item.uri) : photo(resolver, item.uri, 1200, 1800);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException("Preview unavailable");
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } finally {
            bitmap.recycle();
        }
    }

    void mark(String key, boolean backup) {
        // Persist skip status independently of the bounded rewind cursor. Migrate
        // old entries before they can fall off the end of the v0.5 list.
        SharedPreferences.Editor edit = history.edit();
        if (!history.contains("gallery_v06")) {
            for (String old : skipped) edit.putBoolean(old, false);
            edit.putBoolean("gallery_v06", true);
        }
        skipped.remove(key);
        if (!backup) skipped.add(0, key);
        if (skipped.size() > LIMIT) skipped.remove(LIMIT);
        edit.putBoolean(key, backup).putString(SKIPPED, String.join("\n", skipped)).apply();
    }
}
