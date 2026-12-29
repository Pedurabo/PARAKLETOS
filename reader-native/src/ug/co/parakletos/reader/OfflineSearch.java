package ug.co.parakletos.reader;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

import ug.co.parakletos.scripture.ScriptureCorpus.Manifest;
import ug.co.parakletos.scripture.ScriptureCorpus.Reference;
import ug.co.parakletos.storage.ScriptureStore;

final class OfflineSearch {
    static final int MAX_RESULTS = 50;
    static final int MAX_QUERY = 160;

    private static final Pattern NON_WORD =
        Pattern.compile("[^\\p{L}\\p{N}]+");

    static String normalize(String value) {
        return NON_WORD.matcher(
            value.toLowerCase(Locale.ROOT)
        ).replaceAll(" ").trim();
    }

    static boolean containsWord(String normalized, String word) {
        return (" " + normalized + " ").contains(
            " " + word + " "
        );
    }

    static final class Record {
        final Reference reference;
        final String text;
        final String normalized;
        final int order;

        Record(Reference r, String value, int position) {
            reference = r;
            text = value;
            normalized = normalize(value);
            order = position;
        }
    }

    static final class Hit {
        final Record record;
        final int score;

        Hit(Record r, int s) {
            record = r;
            score = s;
        }
    }

    static final class Results {
        final int total;
        final List<Hit> hits;

        Results(int count, List<Hit> values) {
            total = count;
            hits = Collections.unmodifiableList(values);
        }
    }

    private final List<Record> records;
    final int chapters;

    private OfflineSearch(List<Record> r, int c) {
        records = Collections.unmodifiableList(r);
        chapters = c;
    }

    List<Record> recordsForIndex() {
        return records;
    }

    int size() {
        return records.size();
    }

    boolean hasReference(String book, int chapter, int verse) {
        Reference target = new Reference(book, chapter, verse);

        for (Record record : records) {
            if (record.reference.equals(target)) {
                return true;
            }
        }
        return false;
    }

    static OfflineSearch load(
            Context context,
            ScriptureStore store,
            Manifest edition) throws Exception {

        // Asset supplies chapter identities only.
        // All indexed Scripture text comes from the accepted store.
        LinkedHashMap<String, Integer> counts =
            new LinkedHashMap<String, Integer>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                    context.getAssets().open("engwebp.tsv"),
                    StandardCharsets.UTF_8))) {

            String line;

            while ((line = reader.readLine()) != null) {
                String[] fields = line.split("\t", 4);

                if (fields.length != 4) {
                    throw new IllegalStateException(
                        "Unexpected corpus structure"
                    );
                }

                if ("book_id".equals(fields[0]) ||
                        "book".equals(fields[0]) ||
                        "bookId".equals(fields[0])) {
                    continue;
                }

                int chapter = Integer.parseInt(fields[1]);

                Integer largest = counts.get(fields[0]);

                if (largest == null || chapter > largest) {
                    counts.put(fields[0], chapter);
                }
            }
        }

        if (counts.size() != 66) {
            throw new IllegalStateException(
                "Canonical book count mismatch"
            );
        }

        String[] canonical = (
            "GEN EXO LEV NUM DEU JOS JDG RUT 1SA 2SA " +
            "1KI 2KI 1CH 2CH EZR NEH EST JOB PSA PRO ECC SNG " +
            "ISA JER LAM EZK DAN HOS JOL AMO OBA JON MIC " +
            "NAM HAB ZEP HAG ZEC MAL MAT MRK LUK JHN ACT " +
            "ROM 1CO 2CO GAL EPH PHP COL 1TH 2TH 1TI 2TI " +
            "TIT PHM HEB JAS 1PE 2PE 1JN 2JN 3JN JUD REV"
        ).split(" ");

        List<Record> result = new ArrayList<Record>(31098);
        Set<Reference> seen = new HashSet<Reference>();
        int chapterTotal = 0;

        for (String book : canonical) {
            Integer count = counts.get(book);

            if (count == null) {
                throw new IllegalStateException(
                    "Canonical reference unavailable"
                );
            }

            for (int chapter = 1; chapter <= count; chapter++) {
                List<ScriptureStore.StoredVerse> verses =
                    store.chapter(
                        edition.editionId,
                        edition.revision,
                        book,
                        chapter
                    );

                if (verses.isEmpty()) {
                    throw new IllegalStateException(
                        "Authorized chapter unavailable"
                    );
                }

                chapterTotal++;

                for (ScriptureStore.StoredVerse stored : verses) {
                    if (!seen.add(stored.reference)) {
                        throw new IllegalStateException(
                            "Duplicate Scripture reference"
                        );
                    }

                    result.add(new Record(
                        stored.reference,
                        stored.exactText,
                        result.size()
                    ));
                }
            }
        }

        if (chapterTotal != 1189 || result.size() != 31098) {
            throw new IllegalStateException(
                "Accepted Scripture coverage unavailable"
            );
        }

        return new OfflineSearch(result, chapterTotal);
    }

    Results search(String query) {
        if (query == null || query.length() > MAX_QUERY) {
            throw new IllegalArgumentException(
                "Invalid search query"
            );
        }

        String phrase = normalize(query);

        if (phrase.isEmpty()) {
            throw new IllegalArgumentException(
                "Enter a search word"
            );
        }

        Set<String> terms = new LinkedHashSet<String>(
            Arrays.asList(phrase.split(" "))
        );

        if (terms.size() > 12) {
            throw new IllegalArgumentException(
                "Enter no more than twelve different words"
            );
        }

        List<Hit> matches = new ArrayList<Hit>();

        for (Record record : records) {
            String normalized = record.normalized;
            boolean allFound = true;

            for (String term : terms) {
                if (!containsWord(normalized, term)) {
                    allFound = false;
                    break;
                }
            }

            if (!allFound) {
                continue;
            }

            int score = containsWord(normalized, phrase)
                ? 100
                : 10;

            matches.add(new Hit(record, score));
        }

        Collections.sort(matches, new Comparator<Hit>() {
            @Override
            public int compare(Hit a, Hit b) {
                int score = Integer.compare(b.score, a.score);

                return score != 0
                    ? score
                    : Integer.compare(
                        a.record.order,
                        b.record.order
                    );
            }
        });

        return new Results(
            matches.size(),
            new ArrayList<Hit>(
                matches.subList(
                    0, Math.min(MAX_RESULTS, matches.size())
                )
            )
        );
    }

    static void verifyResults(
            Results results,
            ScriptureStore store,
            Manifest edition) {

        for (Hit hit : results.hits) {
            Optional<ScriptureStore.StoredVerse> verse =
                store.lookup(
                    edition.editionId,
                    edition.revision,
                    hit.record.reference
                );

            if (!verse.isPresent() ||
                    !verse.get().exactText.equals(hit.record.text)) {
                throw new IllegalStateException(
                    "Search result no longer authorized or available"
                );
            }
        }
    }
}