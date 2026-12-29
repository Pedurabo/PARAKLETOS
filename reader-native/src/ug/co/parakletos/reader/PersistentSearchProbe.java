package ug.co.parakletos.reader;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;

import java.io.File;
import java.util.*;

import ug.co.parakletos.scripture.ScriptureCorpus.Manifest;
import ug.co.parakletos.scripture.ScriptureCorpus.ReadAuthority;
import ug.co.parakletos.storage.ScriptureStore;

public final class PersistentSearchProbe extends Instrumentation {

    private int passed;
    private final StringBuilder log = new StringBuilder();

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    private void check(boolean value, String label) {
        if (!value) {
            throw new AssertionError(label);
        }

        passed++;
        log.append("PASS: ").append(label).append("\n");
    }

    private static long ms(long start) {
        return (System.nanoTime() - start) / 1000000L;
    }

    private static long p95(List<Long> values) {
        Collections.sort(values);

        int position = Math.max(
            0,
            (int)Math.ceil(values.size() * 0.95) - 1
        );

        return values.get(position);
    }

    private static boolean identical(
            OfflineSearch.Results a,
            OfflineSearch.Results b) {

        if (a.total != b.total ||
                a.hits.size() != b.hits.size()) {
            return false;
        }

        for (int i = 0; i < a.hits.size(); i++) {
            OfflineSearch.Hit x = a.hits.get(i);
            OfflineSearch.Hit y = b.hits.get(i);

            if (!x.record.reference.equals(y.record.reference)
                    || !x.record.text.equals(y.record.text)
                    || x.score != y.score
                    || x.record.order != y.record.order) {

                return false;
            }
        }

        return true;
    }

    @Override
    public void onStart() {
        Context context = getTargetContext();
        Bundle output = new Bundle();

        String name = "fts-probe-" +
            UUID.randomUUID().toString() + ".db";

        File indexFile = new File(context.getFilesDir(), name);

        ScriptureStore store = null;
        PersistentSearch index = null;

        boolean success = false;
        boolean removed = false;

        String backend = "UNKNOWN";

        long buildMs = -1;
        long coldMs = -1;
        long baselineP95 = -1;
        long warmP95 = -1;
        long bytes = -1;

        final boolean[] allowed = new boolean[]{true};

        final Manifest edition = new Manifest(
            "engwebp",
            "sha256-8324d8b8a00bb420ae0aeba1",
            "en",
            "protestant-66",
            "engwebp-vpl",
            "ebible-org-engwebp",
            "ebible-public-domain-local-review",
            "8324d8b8a00bb420ae0aeba1e0fe803f22d906d3980f9a5a0af867cac23cbfe6",
            31098
        );

        String[] queries = {
            "God so loved the world",
            "holy spirit",
            "HOLY SPIRIT",
            "faith",
            "Jesus Christ",
            "love",
            "grace",
            "the",
            "spirit",
            "God and man",
            "God so loved, the world",
            "zqxvnonexistentscriptureterm"
        };

        try {
            File bible = new File(
                context.getFilesDir(),
                "webp-reader.db"
            );

            if (!bible.isFile()) {
                throw new IllegalStateException(
                    "Persistent Bible unavailable"
                );
            }

            store = new ScriptureStore(
                bible,
                new ReadAuthority() {
                    @Override
                    public boolean permitsLocalRead(
                            Manifest value) {

                        return allowed[0] &&
                            edition.editionId.equals(value.editionId)
                            && edition.revision.equals(value.revision)
                            && edition.sha256.equals(value.sha256)
                            && edition.rightsRecordId.equals(
                                value.rightsRecordId
                            );
                    }
                }
            );

            OfflineSearch baseline = OfflineSearch.load(
                context, store, edition
            );

            List<Long> baselineTimes = new ArrayList<Long>();
            List<Long> candidateTimes = new ArrayList<Long>();

            long start = System.nanoTime();

            index = PersistentSearch.open(
                context, store, edition, indexFile
            );

            buildMs = ms(start);
            backend = index.backend;

            check(
                "SQLITE_BTREE".equals(backend),
                "Physical SQLite B-tree backend available"
            );

            check(index.rebuilt,
                "First index construction performed");

            check(index.count() == 31098,
                "Persistent index contains all accepted verses");

            // Compare exact results for a fixed query suite.
            for (String query : queries) {
                OfflineSearch.Results expected =
                    baseline.search(query);

                OfflineSearch.verifyResults(
                    expected, store, edition
                );

                OfflineSearch.Results actual =
                    index.search(query);

                if (!identical(expected, actual)) {
                    throw new AssertionError(
                        "Baseline and candidate retrieval differ"
                    );
                }
            }

            check(true,
                "All twelve representative query results identical");

            check(
                index.search(
                    "zqxvnonexistentscriptureterm"
                ).total == 0,
                "No-match query remains empty"
            );

            boolean invalidBlocked = false;

            try {
                index.search("!!");
            } catch (IllegalArgumentException expected) {
                invalidBlocked = true;
            }

            check(invalidBlocked,
                "Invalid normalized query rejected");

            // Interleave benchmark order to reduce order bias.
            for (int round = 0; round < 3; round++) {
                for (int q = 0; q < queries.length; q++) {
                    String query = queries[q];

                    OfflineSearch.Results expected;
                    OfflineSearch.Results actual;

                    if ((round + q) % 2 == 0) {
                        start = System.nanoTime();

                        expected = baseline.search(query);

                        OfflineSearch.verifyResults(
                            expected, store, edition
                        );

                        baselineTimes.add(ms(start));

                        start = System.nanoTime();
                        actual = index.search(query);
                        candidateTimes.add(ms(start));

                    } else {
                        start = System.nanoTime();
                        actual = index.search(query);
                        candidateTimes.add(ms(start));

                        start = System.nanoTime();
                        expected = baseline.search(query);

                        OfflineSearch.verifyResults(
                            expected, store, edition
                        );

                        baselineTimes.add(ms(start));
                    }

                    if (!identical(expected, actual)) {
                        throw new AssertionError(
                            "Benchmark result mismatch"
                        );
                    }
                }
            }

            baselineP95 = p95(baselineTimes);
            warmP95 = p95(candidateTimes);

            check(candidateTimes.size() == 36 &&
                    baselineTimes.size() == 36,
                "Thirty-six paired benchmark samples completed");

            index.close();
            index = null;

            bytes = indexFile.length();

            start = System.nanoTime();

            index = PersistentSearch.open(
                context, store, edition, indexFile
            );

            index.search("holy spirit");
            coldMs = ms(start);

            check(!index.rebuilt,
                "Persistent index reopened without reconstruction");

            check(identical(
                    baseline.search("holy spirit"),
                    index.search("holy spirit")),
                "Reopened index preserves exact result ordering");

            allowed[0] = false;

            boolean blocked = false;

            try {
                index.search("faith");
            } catch (RuntimeException expected) {
                blocked = true;
            }

            check(blocked,
                "Rights withdrawal blocks existing open index");

            index.close();
            index = null;

            blocked = false;

            try {
                index = PersistentSearch.open(
                    context, store, edition, indexFile
                );
            } catch (RuntimeException expected) {
                blocked = true;
            }

            check(blocked,
                "Rights withdrawal blocks persistent index reopening");

            allowed[0] = true;

            SQLiteDatabase isolated =
                SQLiteDatabase.openDatabase(
                    indexFile.getAbsolutePath(),
                    null,
                    SQLiteDatabase.OPEN_READWRITE
                );

            try {
                isolated.beginTransaction();

                try {
                    isolated.execSQL(
                        "DELETE FROM metadata"
                    );

                    // Deliberately do not commit.
                } finally {
                    isolated.endTransaction();
                }
            } finally {
                isolated.close();
            }

            index = PersistentSearch.open(
                context, store, edition, indexFile
            );

            check(!index.rebuilt &&
                    index.count() == 31098,
                "Interrupted metadata update rolled back");

            index.close();
            index = null;

            isolated = SQLiteDatabase.openDatabase(
                indexFile.getAbsolutePath(),
                null,
                SQLiteDatabase.OPEN_READWRITE
            );

            try {
                isolated.execSQL(
                    "UPDATE metadata SET value='stale-fixture' " +
                    "WHERE key='identity'"
                );
            } finally {
                isolated.close();
            }

            index = PersistentSearch.open(
                context, store, edition, indexFile
            );

            check(index.rebuilt &&
                    index.count() == 31098,
                "Stale identity triggers transactional rebuild");

            check(identical(
                    baseline.search("faith"),
                    index.search("faith")),
                "Rebuilt index preserves accepted retrieval");

            success = true;

        } catch (Throwable error) {
            log.append("FAIL: ")
               .append(error.getClass().getSimpleName())
               .append("\n");

            if (error instanceof AssertionError) {
                log.append(error.getMessage()).append("\n");
            }

        } finally {
            if (index != null) {
                index.close();
            }

            if (store != null) {
                store.close();
            }

            SQLiteDatabase.deleteDatabase(indexFile);

            removed = !indexFile.exists() &&
                !new File(
                    indexFile.getAbsolutePath() + "-journal"
                ).exists() &&
                !new File(
                    indexFile.getAbsolutePath() + "-wal"
                ).exists() &&
                !new File(
                    indexFile.getAbsolutePath() + "-shm"
                ).exists();

            output.putInt("passed", passed);
            output.putString("stream", log.toString());
            output.putString("backend", backend);
            output.putString("build_ms", String.valueOf(buildMs));
            output.putString("cold_ms", String.valueOf(coldMs));
            output.putString(
                "baseline_p95_ms",
                String.valueOf(baselineP95)
            );
            output.putString(
                "warm_p95_ms",
                String.valueOf(warmP95)
            );
            output.putString(
                "index_bytes",
                String.valueOf(bytes)
            );
            output.putString(
                "fixture_removed",
                String.valueOf(removed)
            );

            finish(
                success && removed
                    ? Activity.RESULT_OK
                    : Activity.RESULT_CANCELED,
                output
            );
        }
    }
}