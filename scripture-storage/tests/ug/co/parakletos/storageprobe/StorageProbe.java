package ug.co.parakletos.storageprobe;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

import ug.co.parakletos.scripture.ScriptureCorpus;
import ug.co.parakletos.scripture.ScriptureCorpus.*;
import ug.co.parakletos.storage.ScriptureStore;

public final class StorageProbe extends Instrumentation {

    private int passed;
    private final StringBuilder results = new StringBuilder();

    private boolean allowed = true;
    private boolean withdrawBeforeCommit = false;
    private int withdrawalChecks;

    private final ReadAuthority sourceAuthority =
        new ReadAuthority() {
            @Override
            public boolean permitsLocalRead(Manifest manifest) {
                return true;
            }
        };

    private final ReadAuthority storeAuthority =
        new ReadAuthority() {
            @Override
            public boolean permitsLocalRead(Manifest manifest) {

                if (!allowed) return false;

                if (withdrawBeforeCommit) {
                    return ++withdrawalChecks == 1;
                }

                return true;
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

    private ScriptureCorpus fixture(
            File file, String revision, String suffix)
            throws IOException {

        byte[] raw = (
            "TEST-A\t1\t2\tSynthetic two " + suffix + "\n" +
            "TEST-A\t1\t1\tSynthetic one " + suffix + "  \n"
        ).getBytes(StandardCharsets.UTF_8);

        Files.write(file.toPath(), raw);

        Manifest manifest = new Manifest(
            "synthetic", revision, "en",
            "test-canon", "test-versification",
            "test-source", "test-rights",
            ScriptureCorpus.sha256(raw), 2);

        return ScriptureCorpus.load(
            file.toPath(), manifest, sourceAuthority);
    }

    @Override
    public void onStart() {

        Bundle result = new Bundle();

        File directory = new File(
            getTargetContext().getCacheDir(),
            "storage-" + UUID.randomUUID().toString());

        File database = new File(directory, "synthetic.db");
        File source = new File(directory, "synthetic.tsv");

        ScriptureStore store = null;
        int code = Activity.RESULT_CANCELED;

        try {
            if (!directory.mkdir()) {
                throw new IOException("Fixture directory unavailable");
            }

            Reference first = new Reference("TEST-A", 1, 1);
            Reference second = new Reference("TEST-A", 1, 2);

            List<Reference> refs = Arrays.asList(first, second);

            ScriptureCorpus one = fixture(source, "1", "A");
            Manifest m1 = one.lookup(first).get().edition;

            store = new ScriptureStore(database, storeAuthority);

            store.install(one, m1, refs);

            check("SQLite exact lookup",
                store.lookup("synthetic", "1", first)
                    .get().exactText.equals("Synthetic one A  "));

            List<ScriptureStore.StoredVerse> chapter =
                store.chapter("synthetic", "1", "TEST-A", 1);

            check("SQLite chapter ordering",
                chapter.size() == 2 &&
                chapter.get(0).reference.verse == 1 &&
                chapter.get(1).reference.verse == 2);

            check("Missing reference returns empty",
                !store.lookup("synthetic", "1",
                    new Reference("TEST-A", 1, 9)).isPresent());

            ScriptureCorpus two = fixture(source, "2", "B");
            Manifest m2 = two.lookup(first).get().edition;

            store.install(two, m2, refs);

            check("Revision isolation",
                store.lookup("synthetic", "1", first)
                    .get().exactText.equals("Synthetic one A  ") &&
                store.lookup("synthetic", "2", first)
                    .get().exactText.equals("Synthetic one B  "));

            boolean duplicateRejected = false;

            try {
                store.install(one, m1, refs);
            } catch (SQLiteConstraintException expected) {
                duplicateRejected = true;
            }

            check("Immutable revision rejects duplicate installation",
                duplicateRejected);

            check("Duplicate installation preserves accepted data",
                store.lookup("synthetic", "1", first).isPresent());

            ScriptureCorpus three = fixture(source, "3", "C");
            Manifest m3 = three.lookup(first).get().edition;

            boolean invalidRejected = false;

            try {
                store.install(three, m3, Arrays.asList(
                    first, new Reference("TEST-A", 1, 9)));
            } catch (IllegalArgumentException expected) {
                invalidRejected = true;
            }

            check("Invalid import rejected after transaction starts",
                invalidRejected);

            check("Failed transaction leaves no partial edition",
                !store.lookup("synthetic", "3", first).isPresent());

            withdrawBeforeCommit = true;
            withdrawalChecks = 0;

            boolean withdrawn = false;

            try {
                store.install(three, m3, refs);
            } catch (SecurityException expected) {
                withdrawn = true;
            }

            withdrawBeforeCommit = false;

            check("Rights withdrawal rolls back pending import",
                withdrawn &&
                !store.lookup("synthetic", "3", first).isPresent());

            allowed = false;

            boolean deniedLookup = false;

            try {
                store.lookup("synthetic", "1", first);
            } catch (SecurityException expected) {
                deniedLookup = true;
            }

            check("Revocation blocks SQLite verse lookup",
                deniedLookup);

            boolean deniedChapter = false;

            try {
                store.chapter("synthetic", "1", "TEST-A", 1);
            } catch (SecurityException expected) {
                deniedChapter = true;
            }

            check("Revocation blocks SQLite chapter retrieval",
                deniedChapter);

            allowed = true;

            store.close();
            store = new ScriptureStore(database, storeAuthority);

            check("SQLite data persists across close and reopen",
                store.lookup("synthetic", "1", first)
                    .get().exactText.equals("Synthetic one A  ") &&
                store.lookup("synthetic", "2", first).isPresent());

            code = Activity.RESULT_OK;

        } catch (Throwable error) {

            results.append("FAIL: ")
                .append(error.toString()).append('\n');

        } finally {

            if (store != null) {
                try {
                    store.close();
                } catch (RuntimeException ignored) {
                    code = Activity.RESULT_CANCELED;
                }
            }

            try {
                SQLiteDatabase.deleteDatabase(database);
                Files.deleteIfExists(source.toPath());
                Files.deleteIfExists(directory.toPath());
            } catch (Exception cleanupError) {
                results.append("Cleanup failure\n");
                code = Activity.RESULT_CANCELED;
            }

            result.putInt("passed", passed);
            result.putString("stream", "\n" + results.toString());

            finish(code, result);
        }
    }
}