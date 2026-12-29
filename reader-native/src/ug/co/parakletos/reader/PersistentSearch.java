package ug.co.parakletos.reader;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

import ug.co.parakletos.scripture.ScriptureCorpus.Manifest;
import ug.co.parakletos.scripture.ScriptureCorpus.Reference;
import ug.co.parakletos.storage.ScriptureStore;

final class PersistentSearch implements AutoCloseable {

    private static final int COUNT = 31098;
    private static final String SCHEMA = "btree-hex-v1";

    private final SQLiteDatabase db;
    private final ScriptureStore store;
    private final Manifest edition;

    final String backend = "SQLITE_BTREE";
    final boolean rebuilt;

    private PersistentSearch(
            SQLiteDatabase d,
            ScriptureStore s,
            Manifest e,
            boolean r) {
        db = d;
        store = s;
        edition = e;
        rebuilt = r;
    }

    private static void authorize(
            ScriptureStore store,
            Manifest edition) {

        if (!store.lookup(
                edition.editionId,
                edition.revision,
                new Reference("GEN", 1, 1)
            ).isPresent()) {

            throw new SecurityException(
                "Authorized Scripture unavailable"
            );
        }
    }

    private static String identity(Manifest e) {
        return SCHEMA + "|" +
            e.editionId + "|" +
            e.revision + "|" +
            e.sha256 + "|" +
            e.rightsRecordId;
    }

    private static String encodeWord(String word) {
        byte[] bytes =
            word.getBytes(StandardCharsets.UTF_8);

        char[] digits =
            "0123456789abcdef".toCharArray();

        StringBuilder out = new StringBuilder();

        out.append('x');

        for (byte b : bytes) {
            int value = b & 255;

            out.append(digits[value >>> 4]);
            out.append(digits[value & 15]);
        }

        return out.toString();
    }

    private static String encodedPhrase(
            String normalized) {

        StringBuilder out = new StringBuilder(" ");

        if (!normalized.isEmpty()) {
            for (String word : normalized.split(" ")) {
                out.append(encodeWord(word)).append(' ');
            }
        }

        return out.toString();
    }

    private static long scalar(
            SQLiteDatabase db,
            String sql,
            String[] args) {

        try (Cursor c = db.rawQuery(sql, args)) {
            if (!c.moveToFirst()) {
                throw new IllegalStateException(
                    "Missing scalar result"
                );
            }

            return c.getLong(0);
        }
    }

    private static String meta(
            SQLiteDatabase db,
            String key) {

        try (Cursor c = db.rawQuery(
                "SELECT value FROM metadata WHERE key=?",
                new String[]{key})) {

            return c.moveToFirst()
                ? c.getString(0)
                : null;
        }
    }

    private static void putMeta(
            SQLiteDatabase db,
            String key,
            String value) {

        db.execSQL(
            "INSERT INTO metadata(key,value) VALUES(?,?)",
            new Object[]{key, value}
        );
    }

    private static boolean valid(
            SQLiteDatabase db,
            Manifest edition) {

        try {
            return identity(edition).equals(
                    meta(db, "identity")
                )
                && "SQLITE_BTREE".equals(
                    meta(db, "backend")
                )
                && "31098".equals(
                    meta(db, "records")
                )
                && scalar(
                    db,
                    "SELECT count(*) FROM refs",
                    null
                ) == COUNT;

        } catch (SQLiteException e) {
            return false;
        }
    }

    static PersistentSearch open(
            Context context,
            ScriptureStore store,
            Manifest edition,
            File file) throws Exception {

        authorize(store, edition);

        SQLiteDatabase db =
            SQLiteDatabase.openOrCreateDatabase(
                file, null
            );

        boolean success = false;

        try {
            if (valid(db, edition)) {
                authorize(store, edition);

                success = true;

                return new PersistentSearch(
                    db, store, edition, false
                );
            }

            OfflineSearch baseline = OfflineSearch.load(
                context, store, edition
            );

            db.beginTransaction();

            try {
                // Only derived index tables are replaced.
                // The Bible and private notes databases
                // are never modified by this operation.

                db.execSQL(
                    "DROP TABLE IF EXISTS postings"
                );

                db.execSQL(
                    "DROP TABLE IF EXISTS refs"
                );

                db.execSQL(
                    "DROP TABLE IF EXISTS metadata"
                );

                db.execSQL(
                    "CREATE TABLE metadata(" +
                    "key TEXT PRIMARY KEY," +
                    "value TEXT NOT NULL)"
                );

                db.execSQL(
                    "CREATE TABLE refs(" +
                    "id INTEGER PRIMARY KEY," +
                    "book TEXT NOT NULL," +
                    "chapter INTEGER NOT NULL," +
                    "verse INTEGER NOT NULL," +
                    "words TEXT NOT NULL," +
                    "UNIQUE(book,chapter,verse))"
                );

                db.execSQL(
                    "CREATE TABLE postings(" +
                    "term TEXT NOT NULL," +
                    "id INTEGER NOT NULL," +
                    "PRIMARY KEY(term,id)) WITHOUT ROWID"
                );

                SQLiteStatement insertRef =
                    db.compileStatement(
                        "INSERT INTO refs" +
                        "(id,book,chapter,verse,words)" +
                        " VALUES(?,?,?,?,?)"
                    );

                SQLiteStatement insertPosting =
                    db.compileStatement(
                        "INSERT INTO postings(term,id)" +
                        " VALUES(?,?)"
                    );

                long postingCount = 0;

                try {
                    for (OfflineSearch.Record record :
                            baseline.recordsForIndex()) {

                        long id = record.order + 1L;

                        Reference ref = record.reference;

                        insertRef.clearBindings();
                        insertRef.bindLong(1, id);

                        insertRef.bindString(
                            2, ref.bookId
                        );

                        insertRef.bindLong(
                            3, ref.chapter
                        );

                        insertRef.bindLong(
                            4, ref.verse
                        );

                        insertRef.bindString(
                            5,
                            encodedPhrase(record.normalized)
                        );

                        insertRef.executeInsert();

                        if (record.normalized.isEmpty()) {
                            continue;
                        }

                        Set<String> terms =
                            new LinkedHashSet<String>(
                                Arrays.asList(
                                    record.normalized.split(" ")
                                )
                            );

                        for (String term : terms) {
                            insertPosting.clearBindings();

                            insertPosting.bindString(
                                1, encodeWord(term)
                            );

                            insertPosting.bindLong(2, id);

                            insertPosting.execute();

                            postingCount++;
                        }
                    }

                } finally {
                    insertPosting.close();
                    insertRef.close();
                }

                if (scalar(
                        db,
                        "SELECT count(*) FROM refs",
                        null
                    ) != COUNT) {

                    throw new IllegalStateException(
                        "Incomplete reference index"
                    );
                }

                if (scalar(
                        db,
                        "SELECT count(*) FROM postings",
                        null
                    ) != postingCount) {

                    throw new IllegalStateException(
                        "Incomplete postings index"
                    );
                }

                putMeta(
                    db, "identity", identity(edition)
                );

                putMeta(
                    db, "backend", "SQLITE_BTREE"
                );

                putMeta(
                    db, "records", String.valueOf(COUNT)
                );

                putMeta(
                    db, "postings",
                    String.valueOf(postingCount)
                );

                authorize(store, edition);

                db.setTransactionSuccessful();

            } finally {
                db.endTransaction();
            }

            success = true;

            return new PersistentSearch(
                db, store, edition, true
            );

        } finally {
            if (!success) {
                db.close();
            }
        }
    }

    int count() {
        authorize(store, edition);

        return (int)scalar(
            db,
            "SELECT count(*) FROM refs",
            null
        );
    }

    private OfflineSearch.Hit hit(
            long id,
            String book,
            int chapter,
            int verseNumber,
            Set<String> terms,
            String phrase,
            int score) {

        Reference reference = new Reference(
            book, chapter, verseNumber
        );

        Optional<ScriptureStore.StoredVerse> verse =
            store.lookup(
                edition.editionId,
                edition.revision,
                reference
            );

        if (!verse.isPresent()) {
            throw new SecurityException(
                "Indexed Scripture unavailable"
            );
        }

        OfflineSearch.Record record =
            new OfflineSearch.Record(
                reference,
                verse.get().exactText,
                (int)id - 1
            );

        for (String term : terms) {
            if (!OfflineSearch.containsWord(
                    record.normalized, term)) {

                throw new IllegalStateException(
                    "Posting does not match exact source"
                );
            }
        }

        int actualScore =
            OfflineSearch.containsWord(
                record.normalized, phrase
            ) ? 100 : 10;

        if (actualScore != score) {
            throw new IllegalStateException(
                "Phrase score mismatch"
            );
        }

        return new OfflineSearch.Hit(record, score);
    }

    OfflineSearch.Results search(String input) {
        authorize(store, edition);

        if (input == null ||
                input.length() > OfflineSearch.MAX_QUERY) {

            throw new IllegalArgumentException(
                "Invalid query"
            );
        }

        String normalized =
            OfflineSearch.normalize(input);

        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(
                "Empty normalized query"
            );
        }

        Set<String> terms =
            new LinkedHashSet<String>(
                Arrays.asList(normalized.split(" "))
            );

        if (terms.size() > 12) {
            throw new IllegalArgumentException(
                "Too many search terms"
            );
        }

        List<OfflineSearch.Hit> hits =
            new ArrayList<OfflineSearch.Hit>();

        int total;

        // Fast path for an ordinary single-word query.
        if (terms.size() == 1 &&
                normalized.indexOf(' ') < 0) {

            String term = encodeWord(
                terms.iterator().next()
            );

            total = (int)scalar(
                db,
                "SELECT count(*) FROM postings WHERE term=?",
                new String[]{term}
            );

            try (Cursor c = db.rawQuery(
                    "SELECT r.id,r.book,r.chapter,r.verse " +
                    "FROM postings p JOIN refs r ON r.id=p.id " +
                    "WHERE p.term=? " +
                    "ORDER BY p.id LIMIT 50",
                    new String[]{term})) {

                while (c.moveToNext()) {
                    hits.add(hit(
                        c.getLong(0),
                        c.getString(1),
                        c.getInt(2),
                        c.getInt(3),
                        terms,
                        normalized,
                        100
                    ));
                }
            }

        } else {
            // Exact term intersection followed by phrase ranking.

            StringBuilder placeholders =
                new StringBuilder();

            List<String> arguments =
                new ArrayList<String>();

            for (String term : terms) {
                if (placeholders.length() > 0) {
                    placeholders.append(',');
                }

                placeholders.append('?');

                arguments.add(
                    encodeWord(term)
                );
            }

            arguments.add(
                String.valueOf(terms.size())
            );

            String intersection =
                "SELECT id FROM postings WHERE term IN(" +
                placeholders.toString() +
                ") GROUP BY id " +
                "HAVING count(*)=CAST(? AS INTEGER)";

            String[] countArgs =
                arguments.toArray(new String[0]);

            total = (int)scalar(
                db,
                "SELECT count(*) FROM (" +
                intersection + ")",
                countArgs
            );

            List<String> rankedArgs =
                new ArrayList<String>();

            rankedArgs.add(
                encodedPhrase(normalized)
            );

            rankedArgs.addAll(arguments);

            String rankedSql =
                "SELECT r.id,r.book,r.chapter,r.verse," +
                "CASE WHEN instr(r.words,?)>0 " +
                "THEN 100 ELSE 10 END AS score " +
                "FROM refs r JOIN (" +
                intersection +
                ") m ON r.id=m.id " +
                "ORDER BY score DESC,r.id ASC LIMIT 50";

            try (Cursor c = db.rawQuery(
                    rankedSql,
                    rankedArgs.toArray(new String[0]))) {

                while (c.moveToNext()) {
                    hits.add(hit(
                        c.getLong(0),
                        c.getString(1),
                        c.getInt(2),
                        c.getInt(3),
                        terms,
                        normalized,
                        c.getInt(4)
                    ));
                }
            }
        }

        if (hits.size() != Math.min(
                total, OfflineSearch.MAX_RESULTS)) {

            throw new IllegalStateException(
                "Incomplete search result window"
            );
        }

        authorize(store, edition);

        return new OfflineSearch.Results(total, hits);
    }

    static OfflineSearch.Results run(
            Context context,
            ScriptureStore store,
            Manifest edition,
            String query) throws Exception {

        File file = new File(
            context.getFilesDir(),
            "scripture-search-btree-v1.db"
        );

        try (PersistentSearch index =
                open(context, store, edition, file)) {

            return index.search(query);

        } catch (SQLiteException storageFailure) {
            // Fail safely to the accepted lexical search.
            // Rights checks remain mandatory.

            OfflineSearch baseline = OfflineSearch.load(
                context, store, edition
            );

            OfflineSearch.Results results =
                baseline.search(query);

            OfflineSearch.verifyResults(
                results, store, edition
            );

            return results;
        }
    }

    @Override
    public void close() {
        db.close();
    }
}