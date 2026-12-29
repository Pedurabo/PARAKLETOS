package ug.co.parakletos.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.*;

import ug.co.parakletos.scripture.ScriptureCorpus;
import ug.co.parakletos.scripture.ScriptureCorpus.*;

public final class ScriptureStore implements AutoCloseable {

    private final SQLiteDatabase db;
    private final ReadAuthority authority;

    public ScriptureStore(File file, ReadAuthority authority) {

        this.authority = authority;
        this.db = SQLiteDatabase.openOrCreateDatabase(file, null);

        try {
            db.setForeignKeyConstraintsEnabled(true);

            if (db.getVersion() == 0) {
                createSchema();
            } else if (db.getVersion() != 1) {
                throw new IllegalStateException(
                    "Unsupported database schema");
            }
        } catch (RuntimeException error) {
            db.close();
            throw error;
        }
    }

    private void createSchema() {

        db.beginTransaction();

        try {
            db.execSQL(
                "CREATE TABLE editions (" +
                "edition_id TEXT NOT NULL," +
                "revision TEXT NOT NULL," +
                "language TEXT NOT NULL," +
                "canon_id TEXT NOT NULL," +
                "versification_id TEXT NOT NULL," +
                "source_id TEXT NOT NULL," +
                "rights_id TEXT NOT NULL," +
                "sha256 TEXT NOT NULL," +
                "record_count INTEGER NOT NULL CHECK(record_count > 0)," +
                "PRIMARY KEY(edition_id, revision))"
            );

            db.execSQL(
                "CREATE TABLE verses (" +
                "edition_id TEXT NOT NULL," +
                "revision TEXT NOT NULL," +
                "book_id TEXT NOT NULL," +
                "chapter INTEGER NOT NULL CHECK(chapter > 0)," +
                "verse INTEGER NOT NULL CHECK(verse > 0)," +
                "exact_text TEXT NOT NULL," +
                "PRIMARY KEY(edition_id, revision, book_id, chapter, verse)," +
                "FOREIGN KEY(edition_id, revision) REFERENCES editions" +
                "(edition_id, revision) ON DELETE CASCADE)"
            );

            db.setVersion(1);
            db.setTransactionSuccessful();

        } finally {
            db.endTransaction();
        }
    }

    private void authorize(Manifest manifest) {

        if (authority == null ||
                !authority.permitsLocalRead(manifest)) {

            throw new SecurityException(
                "Local reading permission unavailable");
        }
    }

    public synchronized void install(
            ScriptureCorpus corpus,
            Manifest manifest,
            List<Reference> references) {

        authorize(manifest);

        List<Reference> refs =
            new ArrayList<Reference>(references);

        if (refs.size() != manifest.expectedRecords ||
                corpus.count() != manifest.expectedRecords ||
                new HashSet<Reference>(refs).size() != refs.size()) {

            throw new IllegalArgumentException(
                "Incomplete or duplicate reference index");
        }

        db.beginTransaction();

        try {
            ContentValues edition = new ContentValues();

            edition.put("edition_id", manifest.editionId);
            edition.put("revision", manifest.revision);
            edition.put("language", manifest.language);
            edition.put("canon_id", manifest.canonId);
            edition.put("versification_id", manifest.versificationId);
            edition.put("source_id", manifest.sourceId);
            edition.put("rights_id", manifest.rightsRecordId);
            edition.put("sha256", manifest.sha256);
            edition.put("record_count", manifest.expectedRecords);

            db.insertOrThrow("editions", null, edition);

            for (Reference reference : refs) {

                Optional<Verse> candidate =
                    corpus.lookup(reference);

                if (!candidate.isPresent()) {
                    throw new IllegalArgumentException(
                        "Reference missing from validated corpus");
                }

                Verse verse = candidate.get();

                if (verse.edition != manifest) {
                    throw new IllegalArgumentException(
                        "Manifest identity mismatch");
                }

                ContentValues values = new ContentValues();

                values.put("edition_id", manifest.editionId);
                values.put("revision", manifest.revision);
                values.put("book_id", reference.bookId);
                values.put("chapter", reference.chapter);
                values.put("verse", reference.verse);
                values.put("exact_text", verse.exactText);

                db.insertOrThrow("verses", null, values);
            }

            // Refuse to commit if permission was withdrawn.
            authorize(manifest);

            if (corpus.count() != manifest.expectedRecords) {
                throw new IllegalStateException(
                    "Corpus changed unexpectedly");
            }

            db.setTransactionSuccessful();

        } finally {
            db.endTransaction();
        }
    }

    private Manifest manifest(String edition, String revision) {

        try (Cursor cursor = db.query(
                "editions", null,
                "edition_id=? AND revision=?",
                new String[] { edition, revision },
                null, null, null)) {

            if (!cursor.moveToFirst()) {
                return null;
            }

            return new Manifest(
                edition,
                revision,
                text(cursor, "language"),
                text(cursor, "canon_id"),
                text(cursor, "versification_id"),
                text(cursor, "source_id"),
                text(cursor, "rights_id"),
                text(cursor, "sha256"),
                cursor.getInt(
                    cursor.getColumnIndexOrThrow("record_count")));
        }
    }

    private static String text(Cursor cursor, String column) {
        return cursor.getString(
            cursor.getColumnIndexOrThrow(column));
    }

    public static final class StoredVerse {

        public final Manifest edition;
        public final Reference reference;
        public final String exactText;

        private StoredVerse(
                Manifest edition,
                Reference reference,
                String exactText) {

            this.edition = edition;
            this.reference = reference;
            this.exactText = exactText;
        }
    }

    public synchronized Optional<StoredVerse> lookup(
            String edition,
            String revision,
            Reference reference) {

        Manifest manifest = manifest(edition, revision);

        if (manifest == null) {
            return Optional.empty();
        }

        authorize(manifest);

        try (Cursor cursor = db.query(
                "verses",
                new String[] { "exact_text" },
                "edition_id=? AND revision=? AND book_id=?" +
                    " AND chapter=? AND verse=?",
                new String[] {
                    edition, revision, reference.bookId,
                    Integer.toString(reference.chapter),
                    Integer.toString(reference.verse)
                },
                null, null, null)) {

            if (!cursor.moveToFirst()) {
                return Optional.empty();
            }

            authorize(manifest);

            return Optional.of(new StoredVerse(
                manifest, reference, cursor.getString(0)));
        }
    }

    public synchronized List<StoredVerse> chapter(
            String edition,
            String revision,
            String book,
            int chapter) {

        new Reference(book, chapter, 1);

        Manifest manifest = manifest(edition, revision);

        if (manifest == null) {
            return Collections.emptyList();
        }

        authorize(manifest);

        List<StoredVerse> result =
            new ArrayList<StoredVerse>();

        try (Cursor cursor = db.query(
                "verses",
                new String[] { "verse", "exact_text" },
                "edition_id=? AND revision=? AND book_id=?" +
                    " AND chapter=?",
                new String[] {
                    edition, revision, book,
                    Integer.toString(chapter)
                },
                null, null, "verse ASC")) {

            while (cursor.moveToNext()) {

                result.add(new StoredVerse(
                    manifest,
                    new Reference(book, chapter, cursor.getInt(0)),
                    cursor.getString(1)));
            }
        }

        authorize(manifest);

        return Collections.unmodifiableList(result);
    }

    @Override
    public synchronized void close() {
        db.close();
    }
}