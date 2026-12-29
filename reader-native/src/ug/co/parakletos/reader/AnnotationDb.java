package ug.co.parakletos.reader;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

final class AnnotationDb extends SQLiteOpenHelper {
    static final int MAX_NOTE = 2000;

    static final class Anchor {
        final String edition;
        final String revision;
        final String book;
        final int chapter;
        final int verse;

        Anchor(String e, String r, String b, int c, int v) {
            if (e == null || e.isEmpty()
                    || r == null || r.isEmpty()
                    || b == null || !b.matches("[A-Z0-9]{3}")
                    || c < 1 || c > 9999
                    || v < 1 || v > 9999) {
                throw new IllegalArgumentException("Invalid reference");
            }
            edition = e;
            revision = r;
            book = b;
            chapter = c;
            verse = v;
        }

        String[] args() {
            return new String[] {
                edition, revision, book,
                String.valueOf(chapter),
                String.valueOf(verse)
            };
        }

        String label() {
            return book + " " + chapter + ":" + verse;
        }
    }

    static final class Entry {
        final Anchor anchor;
        final boolean bookmark;
        final String note;
        final long version;

        Entry(Anchor a, boolean b, String n, long v) {
            anchor = a;
            bookmark = b;
            note = n;
            version = v;
        }
    }

    private static final String WHERE =
        "edition=? AND revision=? AND book=? AND chapter=? AND verse=?";

    AnnotationDb(Context context, String name) {
        super(context, name, null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
            "CREATE TABLE annotations (" +
            "edition TEXT NOT NULL," +
            "revision TEXT NOT NULL," +
            "book TEXT NOT NULL," +
            "chapter INTEGER NOT NULL CHECK(chapter>0)," +
            "verse INTEGER NOT NULL CHECK(verse>0)," +
            "bookmark INTEGER NOT NULL CHECK(bookmark IN(0,1))," +
            "note TEXT," +
            "version INTEGER NOT NULL CHECK(version>0)," +
            "PRIMARY KEY(edition,revision,book,chapter,verse))"
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        throw new IllegalStateException(
            "Explicit annotation migration required"
        );
    }

    private Entry read(SQLiteDatabase db, Anchor a) {
        try (Cursor c = db.query(
                "annotations",
                new String[]{"bookmark", "note", "version"},
                WHERE, a.args(), null, null, null)) {

            if (!c.moveToFirst()) {
                return new Entry(a, false, null, 0);
            }

            return new Entry(
                a, c.getInt(0) == 1,
                c.isNull(1) ? null : c.getString(1),
                c.getLong(2)
            );
        }
    }

    Entry get(Anchor a) {
        return read(getReadableDatabase(), a);
    }

    Entry save(Anchor a, long expectedVersion,
               boolean bookmark, String note) {
        if (note != null && note.length() > MAX_NOTE) {
            throw new IllegalArgumentException("Note too long");
        }

        if (note != null && note.trim().isEmpty()) {
            note = null;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {
            Entry old = read(db, a);

            if (old.version != expectedVersion) {
                throw new IllegalStateException("Edit conflict");
            }

            long next = old.version + 1;

            ContentValues values = new ContentValues();
            values.put("bookmark", bookmark ? 1 : 0);

            if (note == null) {
                values.putNull("note");
            } else {
                values.put("note", note);
            }

            values.put("version", next);

            if (old.version == 0) {
                values.put("edition", a.edition);
                values.put("revision", a.revision);
                values.put("book", a.book);
                values.put("chapter", a.chapter);
                values.put("verse", a.verse);

                db.insertOrThrow("annotations", null, values);
            } else {
                int changed = db.update(
                    "annotations", values, WHERE, a.args()
                );

                if (changed != 1) {
                    throw new IllegalStateException("Update incomplete");
                }
            }

            db.setTransactionSuccessful();
            return new Entry(a, bookmark, note, next);
        } finally {
            db.endTransaction();
        }
    }

    List<Entry> saved() {
        List<Entry> result = new ArrayList<Entry>();

        try (Cursor c = getReadableDatabase().query(
                "annotations",
                new String[] {
                    "edition", "revision", "book",
                    "chapter", "verse", "bookmark", "note", "version"
                },
                "bookmark=1 OR note IS NOT NULL",
                null, null, null,
                "edition,revision,book,chapter,verse")) {

            while (c.moveToNext()) {
                Anchor a = new Anchor(
                    c.getString(0), c.getString(1), c.getString(2),
                    c.getInt(3), c.getInt(4)
                );

                result.add(new Entry(
                    a, c.getInt(5) == 1,
                    c.isNull(6) ? null : c.getString(6),
                    c.getLong(7)
                ));
            }
        }

        return result;
    }
}