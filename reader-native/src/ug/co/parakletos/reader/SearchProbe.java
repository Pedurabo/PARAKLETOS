package ug.co.parakletos.reader;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;

import java.io.File;
import java.util.List;

import ug.co.parakletos.scripture.ScriptureCorpus.Manifest;
import ug.co.parakletos.scripture.ScriptureCorpus.Reference;
import ug.co.parakletos.scripture.ScriptureCorpus.ReadAuthority;
import ug.co.parakletos.storage.ScriptureStore;

public final class SearchProbe extends Instrumentation {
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

    private static boolean includes(
            OfflineSearch.Results results,
            String book, int chapter, int verse) {

        Reference expected =
            new Reference(book, chapter, verse);

        for (OfflineSearch.Hit hit : results.hits) {
            if (hit.record.reference.equals(expected)) {
                return true;
            }
        }

        return false;
    }

    private static boolean sameOrder(
            OfflineSearch.Results a,
            OfflineSearch.Results b) {

        if (a.total != b.total ||
                a.hits.size() != b.hits.size()) {
            return false;
        }

        for (int i = 0; i < a.hits.size(); i++) {
            if (!a.hits.get(i).record.reference.equals(
                    b.hits.get(i).record.reference)) {
                return false;
            }
        }

        return true;
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        boolean success = false;
        long indexMs = -1;
        ScriptureStore store = null;

        try {
            Context context = getTargetContext();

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

            File database = new File(
                context.getFilesDir(), "webp-reader.db"
            );

            if (!database.isFile()) {
                throw new IllegalStateException(
                    "Accepted persistent Bible unavailable"
                );
            }

            store = new ScriptureStore(
                database,
                new ReadAuthority() {
                    @Override
                    public boolean permitsLocalRead(Manifest m) {
                        return edition.editionId.equals(m.editionId)
                            && edition.revision.equals(m.revision)
                            && edition.sha256.equals(m.sha256)
                            && edition.rightsRecordId.equals(
                                m.rightsRecordId
                            );
                    }
                }
            );

            long started = System.nanoTime();

            OfflineSearch index = OfflineSearch.load(
                context, store, edition
            );

            indexMs = (
                System.nanoTime() - started
            ) / 1000000L;

            check(index.size() == 31098,
                "Complete verified verse coverage");

            check(index.chapters == 1189,
                "Complete verified chapter coverage");

            check(!index.hasReference("LUK", 17, 36),
                "Explicit empty verse excluded");

            OfflineSearch.Results phrase =
                index.search("God so loved the world");

            check(includes(phrase, "JHN", 3, 16),
                "John 3:16 phrase retrieval");

            OfflineSearch.Results uppercase =
                index.search("GOD SO LOVED THE WORLD");

            check(sameOrder(phrase, uppercase),
                "Case-insensitive result equivalence");

            check(
                !OfflineSearch.containsWord(
                    "spiritual spirits", "spirit"
                ),
                "Whole-word boundary enforced"
            );

            OfflineSearch.Results holy =
                index.search("holy spirit");

            check(includes(holy, "ACT", 2, 4),
                "Acts 2:4 multiword retrieval");

            check(
                sameOrder(holy, index.search("holy spirit")),
                "Deterministic repeated search"
            );

            OfflineSearch.Results common =
                index.search("the");

            check(
                common.total > 50 &&
                common.hits.size() == 50,
                "Bounded result window"
            );

            check(
                index.search(
                    "zqxvnonexistentscriptureterm"
                ).total == 0,
                "Absent term returns no result"
            );

            OfflineSearch.verifyResults(
                phrase, store, edition
            );

            OfflineSearch.verifyResults(
                holy, store, edition
            );

            check(true,
                "Search results exactly reverified against SQLite");

            ScriptureStore denied = null;
            boolean blocked = false;

            try {
                denied = new ScriptureStore(
                    database,
                    new ReadAuthority() {
                        @Override
                        public boolean permitsLocalRead(
                                Manifest ignored) {
                            return false;
                        }
                    }
                );

                OfflineSearch.load(
                    context, denied, edition
                );

            } catch (Exception expected) {
                blocked = true;

            } finally {
                if (denied != null) {
                    denied.close();
                }
            }

            check(blocked,
                "Denied Scripture access blocks index construction");

            success = true;

        } catch (Throwable error) {
            log.append("FAIL: ")
               .append(error.getClass().getSimpleName())
               .append("\n");

            if (error instanceof AssertionError) {
                log.append(error.getMessage()).append("\n");
            }

        } finally {
            if (store != null) {
                store.close();
            }

            result.putInt("passed", passed);
            result.putString("stream", log.toString());
            result.putString(
                "index_ms", String.valueOf(indexMs)
            );

            finish(
                success
                    ? Activity.RESULT_OK
                    : Activity.RESULT_CANCELED,
                result
            );
        }
    }
}