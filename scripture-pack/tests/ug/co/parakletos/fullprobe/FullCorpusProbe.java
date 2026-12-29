package ug.co.parakletos.fullprobe;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import ug.co.parakletos.scripture.ScriptureCorpus;
import ug.co.parakletos.scripture.ScriptureCorpus.*;
import ug.co.parakletos.storage.ScriptureStore;
import ug.co.parakletos.pack.CorpusPackInstaller;

public final class FullCorpusProbe extends Instrumentation {

    private static final String HASH =
        "8324d8b8a00bb420ae0aeba1e0fe803f22d906d3980f9a5a0af867cac23cbfe6";

    private static final String EMPTY_HASH =
        "354fbec372f548bcde94cb85c22d07f2be29d615301b9aff28941968af4429d1";

    private static final String REV =
        "sha256-8324d8b8a00bb420ae0aeba1";

    private static final int COUNT = 31098;

    private boolean allowed = true;
    private int passed;
    private int compared;

    private final StringBuilder results = new StringBuilder();

    private final Manifest manifest = new Manifest(
        "engwebp", REV, "en", "protestant-66",
        "engwebp-vpl", "ebible-org-engwebp",
        "ebible-public-domain-local-review",
        HASH, COUNT
    );

    // This narrow grant is only for the owner-approved
    // isolated development test package.

    private final ReadAuthority authority = new ReadAuthority() {

        @Override
        public boolean permitsLocalRead(Manifest m) {

            return allowed &&
                manifest.editionId.equals(m.editionId) &&
                manifest.revision.equals(m.revision) &&
                manifest.language.equals(m.language) &&
                manifest.canonId.equals(m.canonId) &&
                manifest.versificationId.equals(m.versificationId) &&
                manifest.sourceId.equals(m.sourceId) &&
                manifest.rightsRecordId.equals(m.rightsRecordId) &&
                manifest.sha256.equals(m.sha256) &&
                m.expectedRecords == COUNT;
        }
    };

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    private void check(String name, boolean condition) {

        if (!condition) {
            throw new AssertionError(name);
        }

        passed++;
        results.append("PASS: ").append(name).append('\n');
    }

    private void copyAsset(String asset, File destination)
            throws IOException {

        try (InputStream input =
                getTargetContext().getAssets().open(asset);
             OutputStream output =
                Files.newOutputStream(
                    destination.toPath(),
                    StandardOpenOption.CREATE_NEW)) {

            byte[] buffer = new byte[8192];
            int total = 0;
            int n;

            while ((n = input.read(buffer)) != -1) {

                total += n;

                if (total > 32 * 1024 * 1024) {
                    throw new IOException("Asset limit exceeded");
                }

                output.write(buffer, 0, n);
            }
        }
    }

    @Override
    public void onStart() {

        Bundle result = new Bundle();

        File directory = new File(
            getTargetContext().getCacheDir(),
            "full-corpus-" + UUID.randomUUID().toString());

        File corpusFile = new File(directory, "engwebp.tsv");
        File auditFile = new File(directory, "empty.tsv");
        File database = new File(directory, "scripture.db");

        ScriptureStore store = null;

        int code = Activity.RESULT_CANCELED;

        try {
            if (!directory.mkdir()) {
                throw new IOException("Test directory unavailable");
            }

            copyAsset("engwebp.tsv", corpusFile);
            copyAsset("ExplicitEmptyReferences.tsv", auditFile);

            check("Exact corpus asset verified",
                ScriptureCorpus.sha256(
                    Files.readAllBytes(corpusFile.toPath()))
                    .equals(HASH));

            check("Empty-reference audit verified",
                ScriptureCorpus.sha256(
                    Files.readAllBytes(auditFile.toPath()))
                    .equals(EMPTY_HASH));

            CorpusPackInstaller.Prepared pack =
                CorpusPackInstaller.prepare(
                    corpusFile.toPath(), manifest, authority);

            Set<String> books = new HashSet<String>();

            Set<String> chapters = new TreeSet<String>();

            for (Reference ref : pack.references) {

                books.add(ref.bookId);

                chapters.add(
                    ref.bookId + "\t" + ref.chapter);
            }

            check("Complete 66-book corpus prepared",
                pack.references.size() == COUNT &&
                books.size() == 66 &&
                chapters.size() == 1189);

            boolean denied = false;

            try {
                CorpusPackInstaller.prepare(
                    corpusFile.toPath(), manifest, null);
            } catch (SecurityException expected) {
                denied = true;
            }

            check("Unauthorized full-corpus import blocked",
                denied);

            store = new ScriptureStore(database, authority);

            long started = System.nanoTime();

            CorpusPackInstaller.install(store, pack);

            long importMs =
                (System.nanoTime() - started) / 1000000L;

            results.append("IMPORT_MS=")
                .append(importMs).append('\n');

            Reference first = new Reference("GEN", 1, 1);

            check("Real Bible transaction committed",
                store.lookup("engwebp", REV, first)
                    .get().exactText.equals(
                        pack.corpus.lookup(first).get().exactText));

            store.close();
            store = null;

            SQLiteDatabase inspection =
                SQLiteDatabase.openDatabase(
                    database.getAbsolutePath(),
                    null,
                    SQLiteDatabase.OPEN_READONLY);

            try {
                try (Cursor cursor = inspection.rawQuery(
                        "SELECT COUNT(*) FROM verses", null)) {

                    check("Exactly 31098 persisted SQLite verses",
                        cursor.moveToFirst() &&
                        cursor.getInt(0) == COUNT);
                }

                try (Cursor cursor = inspection.rawQuery(
                        "PRAGMA integrity_check", null)) {

                    check("SQLite integrity check passed",
                        cursor.moveToFirst() &&
                        "ok".equals(cursor.getString(0)) &&
                        !cursor.moveToNext());
                }

                try (Cursor cursor = inspection.rawQuery(
                        "PRAGMA foreign_key_check", null)) {

                    check("No SQLite foreign key violations",
                        !cursor.moveToFirst());
                }
            } finally {
                inspection.close();
            }

            store = new ScriptureStore(database, authority);

            long verificationStart = System.nanoTime();

            for (String key : chapters) {

                String[] fields = key.split("\t");

                String book = fields[0];
                int chapter = Integer.parseInt(fields[1]);

                List<Verse> expected =
                    pack.corpus.chapter(book, chapter);

                List<ScriptureStore.StoredVerse> actual =
                    store.chapter(
                        "engwebp", REV, book, chapter);

                if (expected.size() != actual.size()) {
                    throw new AssertionError(
                        "Chapter record count mismatch");
                }

                for (int i = 0; i < expected.size(); i++) {

                    Verse e = expected.get(i);
                    ScriptureStore.StoredVerse a = actual.get(i);

                    if (!e.reference.equals(a.reference) ||
                            !e.exactText.equals(a.exactText)) {

                        throw new AssertionError(
                            "Persisted corpus text mismatch");
                    }

                    compared++;
                }
            }

            results.append("VERIFY_MS=")
                .append((System.nanoTime() - verificationStart)
                        / 1000000L)
                .append('\n');

            check("Every persisted verse matches its exact source",
                compared == COUNT);

            List<String> emptyRows = Files.readAllLines(
                auditFile.toPath(), StandardCharsets.UTF_8);

            boolean emptyVerified = emptyRows.size() == 6 &&
                emptyRows.get(0).equals(
                    "book_id\tchapter\tverse\toriginal_source_row");

            for (int i = 1; i < emptyRows.size(); i++) {

                String[] fields = emptyRows.get(i).split("\t");

                if (fields.length != 4) {
                    emptyVerified = false;
                    break;
                }

                Reference ref = new Reference(
                    fields[0],
                    Integer.parseInt(fields[1]),
                    Integer.parseInt(fields[2]));

                if (store.lookup("engwebp", REV, ref).isPresent()) {
                    emptyVerified = false;
                }
            }

            check("All five empty references remain unavailable",
                emptyVerified);

            check("Uninstalled revision cannot expose Scripture",
                !store.lookup(
                    "engwebp", "unknown-revision", first)
                    .isPresent());

            allowed = false;

            boolean revoked = false;

            try {
                store.lookup("engwebp", REV, first);
            } catch (SecurityException expected) {
                revoked = true;
            }

            check("Revocation blocks persisted Bible access",
                revoked);

            allowed = true;

            code = Activity.RESULT_OK;

        } catch (Throwable error) {

            results.append("FAIL: ")
                .append(error.toString()).append('\n');

        } finally {

            try {
                if (store != null) store.close();

                SQLiteDatabase.deleteDatabase(database);

                Files.deleteIfExists(corpusFile.toPath());
                Files.deleteIfExists(auditFile.toPath());
                Files.deleteIfExists(directory.toPath());

            } catch (Exception cleanup) {

                results.append("FAIL: Cleanup incomplete\n");
                code = Activity.RESULT_CANCELED;
            }

            result.putInt("passed", passed);
            result.putInt("verses_compared", compared);
            result.putString("stream", "\n" + results.toString());

            finish(code, result);
        }
    }
}