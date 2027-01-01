package app.swipebackup.mobile;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Size;
import com.getcapacitor.JSObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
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
    private final Map<String, Item> page = new ConcurrentHashMap<>();

    Library(ContentResolver resolver, SharedPreferences history) {
        this.resolver = resolver;
        this.history = history;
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

    JSONArray load() {
        page.clear();
        JSONArray cards = new JSONArray();
        String selection = MEDIA_TYPE + " IN (" + MEDIA_TYPE_IMAGE + "," + MEDIA_TYPE_VIDEO + ") AND "
                + SIZE + " > 0 AND " + IS_PENDING + " = 0 AND " + IS_TRASHED + " = 0";
        try (Cursor rows = resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                COLUMNS, selection, null, DATE_MODIFIED + " DESC, " + _ID + " DESC")) {
            if (rows == null) throw new IllegalStateException("MediaStore unavailable");
            while (page.size() < 50 && rows.moveToNext()) {
                Item item = new Item(rows);
                if (!history.contains(item.key)) {
                    page.put(item.key, item);
                    cards.put(item.json());
                }
            }
        }
        return cards;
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

    String preview(String key) throws IOException {
        Item item = current(key);
        Bitmap bitmap = resolver.loadThumbnail(item.uri, new Size(960, 1200), null);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out);
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } finally {
            bitmap.recycle();
        }
    }

    void mark(String key, boolean reviewed) {
        if (reviewed) history.edit().putBoolean(key, true).apply();
        else history.edit().remove(key).apply();
    }
}
