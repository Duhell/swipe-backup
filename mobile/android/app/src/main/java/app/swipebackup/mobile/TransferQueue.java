package app.swipebackup.mobile;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import com.getcapacitor.JSObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;

/** Durable FIFO. Only a verified receipt may promote a job to 'saved'. */
final class TransferQueue extends SQLiteOpenHelper {
    private static TransferQueue instance;
    static synchronized TransferQueue get(Context context) {
        if (instance == null) instance = new TransferQueue(context.getApplicationContext());
        return instance;
    }

    private TransferQueue(Context context) { super(context, "transfers.db", null, 4); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE jobs (id INTEGER PRIMARY KEY AUTOINCREMENT, media TEXT UNIQUE NOT NULL,"
                + " uri TEXT NOT NULL, name TEXT NOT NULL, pc TEXT NOT NULL, auto INTEGER NOT NULL,"
                + " state TEXT NOT NULL DEFAULT 'queued', error TEXT, interruptions INTEGER NOT NULL DEFAULT 0, receiver TEXT NOT NULL DEFAULT '', duplicateHash TEXT, legacy INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX job_counts ON jobs(state,auto,legacy)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int before, int after) {
        if (before < 2) {
            // Old receipts verified size only. Never auto-delete those originals after an upgrade.
            db.execSQL("ALTER TABLE jobs ADD COLUMN legacy INTEGER NOT NULL DEFAULT 0");
            db.execSQL("CREATE INDEX job_counts ON jobs(state,auto,legacy)");
            db.execSQL("UPDATE jobs SET auto=0,legacy=1 WHERE state='saved'");
        }
        if (before < 4) {
            db.execSQL("ALTER TABLE jobs ADD COLUMN receiver TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE jobs ADD COLUMN interruptions INTEGER NOT NULL DEFAULT 0");
        }
        if (before < 3) db.execSQL("ALTER TABLE jobs ADD COLUMN duplicateHash TEXT");
    }

    static final class Job {
        final long id;
        final int interruptions;
        final String key, name, pc, receiver;
        final Uri uri;
        String duplicateHash;
        Job(Cursor row) {
            id = row.getLong(0);
            key = row.getString(1);
            uri = Uri.parse(row.getString(2));
            name = row.getString(3);
            pc = row.getString(4);
            duplicateHash = row.getString(5);
            receiver = row.getString(6);
            interruptions = row.getInt(7);
        }
        Library.Item verify(ContentResolver resolver) {
            return Library.verify(resolver, uri, key, name);
        }
    }

    void enqueue(Library.Item item, String address, String receiver, boolean auto) {
        ContentValues values = new ContentValues();
        values.put("media", item.key);
        values.put("uri", item.fileUri.toString());
        values.put("name", item.name);
        values.put("pc", address);
        values.put("receiver", receiver);
        values.put("auto", auto);
        getWritableDatabase().insertOrThrow("jobs", null, values);
    }

    private List<Job> jobs(String where, int limit, String... args) {
        List<Job> list = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT id,media,uri,name,pc,duplicateHash,receiver,interruptions FROM jobs WHERE " + where + " ORDER BY id LIMIT " + limit, args)) {
            while (rows.moveToNext()) list.add(new Job(rows));
        }
        return list;
    }

    Job next() {
        List<Job> jobs = jobs("state='queued'", 1);
        return jobs.isEmpty() ? null : jobs.get(0);
    }

    List<Job> saved(boolean automatic, Set<Long> confirmed) {
        // Check one automatic removal at a time. Manual batches can span PCs in
        // the queue, so query the exact IDs shown in the confirmation dialog.
        if (automatic) return jobs("state='saved' AND auto=1 AND legacy=0", 1);
        if (confirmed.isEmpty() || confirmed.size() > 100) return List.of();
        String[] ids = new String[confirmed.size()];
        int index = 0;
        for (long id : confirmed) ids[index++] = Long.toString(id);
        String slots = String.join(",", java.util.Collections.nCopies(ids.length, "?"));
        return jobs("state='saved' AND id IN (" + slots + ")", 100, ids);
    }

    boolean eligible(Job job, boolean automatic) {
        String sql = "SELECT 1 FROM jobs WHERE id=? AND state='saved'" + (automatic ? " AND auto=1" : "");
        try (Cursor row = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(job.id)})) {
            return row.moveToFirst();
        }
    }

    void finish(Job job, String error) {
        getWritableDatabase().execSQL("UPDATE jobs SET state=?, error=?, duplicateHash=? WHERE id=? AND state='queued'",
                new Object[]{error == null ? "saved" : "failed", error, error == null ? job.duplicateHash : null, job.id});
    }

    void unverified(Job job, String reason) {
        getWritableDatabase().execSQL("UPDATE jobs SET state='failed',error=?,duplicateHash=NULL,auto=0,legacy=0 WHERE id=? AND state='saved'",
                new Object[]{reason, job.id});
    }

    void disableAutomatic() {
        getWritableDatabase().execSQL("UPDATE jobs SET auto=0 WHERE auto=1");
    }

    void interrupted(Job job) {
        getWritableDatabase().execSQL("UPDATE jobs SET interruptions=interruptions+1 WHERE id=?", new Object[]{job.id});
    }

    // Only jobs bound to a known receiver can resume without manual intervention.
    void waitForPc(Job job) {
        getWritableDatabase().execSQL("UPDATE jobs SET state='waiting' WHERE state='queued' AND receiver=? AND receiver<>''",
                new Object[]{job.receiver});
    }

    boolean resume(String address, String receiver) {
        if (receiver.isEmpty()) return false;
        ContentValues values = new ContentValues();
        values.put("state", "queued");
        values.put("pc", address);
        return getWritableDatabase().update("jobs", values, "state='waiting' AND receiver=?", new String[]{receiver}) > 0;
    }

    void retry(String address, String receiver) {
        getWritableDatabase().execSQL("UPDATE jobs SET state='queued',error=NULL,interruptions=0,pc=?,receiver=? WHERE state='failed'"
                + " AND ((receiver='' AND pc=?) OR (receiver<>'' AND receiver=?))",
                new Object[]{address,receiver,address,receiver});
    }

    void keepFailed(long id) {
        getWritableDatabase().delete("jobs", "id=? AND state IN ('failed','waiting')", new String[]{String.valueOf(id)});
    }

    void keepSaved(Set<Long> ids) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Long id : ids) db.delete("jobs", "id=? AND state='saved'", new String[]{id.toString()});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void resolve(Job job, boolean removed) {
        SQLiteDatabase db = getWritableDatabase();
        if (removed) db.delete("jobs", "id=? AND state='saved'", new String[]{String.valueOf(job.id)});
        else db.execSQL("UPDATE jobs SET auto=0 WHERE id=?", new Object[]{job.id});
    }

    JSObject snapshot(boolean details, String address, String receiver) {
        // The deck only needs counts. Keep names and full rows off the bridge until Queue is open.
        int queued = 0, waiting = 0, failed = 0, saved = 0, automatic = 0, legacy = 0;
        JSONArray items = new JSONArray();
        String query = details
                ? "SELECT state,auto,legacy,1,id,name,error,pc,duplicateHash,receiver FROM jobs ORDER BY id"
                : "SELECT state,auto,legacy,COUNT(*) FROM jobs GROUP BY state,auto,legacy";
        try (Cursor rows = getReadableDatabase().rawQuery(query, null)) {
            while (rows.moveToNext()) {
                String state = rows.getString(0);
                int count = rows.getInt(3);
                if ("queued".equals(state)) queued += count;
                if ("waiting".equals(state)) waiting += count;
                if ("failed".equals(state)) failed += count;
                if ("saved".equals(state)) {
                    saved += count;
                    if (rows.getInt(1) == 1) automatic += count;
                    if (rows.getInt(2) == 1) legacy += count;
                }
                if (details) items.put(new JSObject().put("id", rows.getLong(4))
                        .put("name", rows.getString(5)).put("state", state)
                        .put("error", rows.getString(6)).put("pc", rows.getString(7))
                        .put("paired", rows.getString(9).isEmpty() ? address.equals(rows.getString(7)) : receiver.equals(rows.getString(9)))
                        .put("duplicate", !rows.isNull(8)).put("legacy", rows.getInt(2) == 1));
            }
        }
        return new JSObject().put("queued", queued).put("waiting", waiting).put("failed", failed).put("saved", saved)
                .put("automatic", automatic).put("legacy", legacy).put("items", items)
                .put("speed", TransferService.speed).put("remaining", TransferService.remaining)
                .put("progress", TransferService.progress).put("active", TransferService.activeId);
    }
}
