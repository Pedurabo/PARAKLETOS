package ug.co.parakletos.importer;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

import ug.co.parakletos.scripture.ScriptureCorpus;
import ug.co.parakletos.scripture.ScriptureCorpus.*;

public final class WebPackImporter {

    private static int tests;
    private static final int MAX_BYTES = 32 * 1024 * 1024;

    private static final String[] BOOKS = (
        "GEN EXO LEV NUM DEU JOS JDG RUT " +
        "1SA 2SA 1KI 2KI 1CH 2CH EZR NEH EST JOB " +
        "PSA PRO ECC SNG ISA JER LAM EZK DAN HOS JOL " +
        "AMO OBA JON MIC NAM HAB ZEP HAG ZEC MAL " +
        "MAT MRK LUK JHN ACT ROM 1CO 2CO GAL EPH PHP COL " +
        "1TH 2TH 1TI 2TI TIT PHM HEB JAS 1PE 2PE " +
        "1JN 2JN 3JN JUD REV"
    ).split(" ");

    private static final int[] CHAPTER_COUNTS = {
        50,40,27,36,34,24,21,4,
        31,24,22,25,29,36,10,13,10,42,
        150,31,12,8,66,52,5,48,12,14,3,
        9,1,4,7,3,3,3,2,14,4,
        28,16,24,21,28,16,16,13,6,6,4,4,
        5,3,6,4,3,1,13,5,5,3,
        5,1,1,1,22
    };

    private static final Map<String,String> ALIASES =
        new HashMap<String,String>();

    static {
        for (String book : BOOKS) {
            ALIASES.put(book, book);
        }

        alias("EXOD", "EXO");
        alias("DEUT", "DEU");
        alias("JOSH", "JOS");
        alias("JUDG", "JDG");
        alias("RUTH", "RUT");
        alias("1SAM", "1SA");
        alias("2SAM", "2SA");
        alias("1KGS", "1KI");
        alias("2KGS", "2KI");
        alias("1CHR", "1CH");
        alias("2CHR", "2CH");
        alias("ESTH", "EST");
        alias("PS", "PSA");
        alias("PSALM", "PSA");
        alias("PSALMS", "PSA");
        alias("PROV", "PRO");
        alias("ECCL", "ECC");
        alias("SOL", "SNG");
        alias("SONG", "SNG");
        alias("SOS", "SNG");
        alias("EZE", "EZK");
        alias("EZEK", "EZK");
        alias("JOE", "JOL");
        alias("JOEL", "JOL");
        alias("OBAD", "OBA");
        alias("JNH", "JON");
        alias("JONAH", "JON");
        alias("NAH", "NAM");
        alias("ZEPH", "ZEP");
        alias("ZECH", "ZEC");
        alias("MATT", "MAT");
        alias("MAR", "MRK");
        alias("MARK", "MRK");
        alias("LUKE", "LUK");
        alias("JOH", "JHN");
        alias("JOHN", "JHN");
        alias("ACTS", "ACT");
        alias("1COR", "1CO");
        alias("2COR", "2CO");
        alias("PHI", "PHP");
        alias("PHIL", "PHP");
        alias("1THESS", "1TH");
        alias("2THESS", "2TH");
        alias("1TIM", "1TI");
        alias("2TIM", "2TI");
        alias("PHILEM", "PHM");
        alias("PHLM", "PHM");
        alias("JAM", "JAS");
        alias("JAMES", "JAS");
        alias("1PET", "1PE");
        alias("2PET", "2PE");
        alias("1JO", "1JN");
        alias("2JO", "2JN");
        alias("3JO", "3JN");
        alias("1JOHN", "1JN");
        alias("2JOHN", "2JN");
        alias("3JOHN", "3JN");
        alias("JUDE", "JUD");
    }

    private static void alias(String from, String to) {
        ALIASES.put(from, to);
    }

    private static void check(String name, boolean condition) {
        if (!condition) {
            throw new AssertionError(name);
        }

        tests++;
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) throws Exception {

        Path input = Paths.get(args[0]);
        Path output = Paths.get(args[1]);

        if (Files.size(input) > MAX_BYTES) {
            throw new IOException("Input size limit exceeded");
        }

        byte[] raw = Files.readAllBytes(input);

        String content = StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(raw))
            .toString();

        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }

        Pattern pattern = Pattern.compile(
            "^([1-3]?[A-Za-z]+)[\\t ]+" +
            "([1-9][0-9]{0,3}):" +
            "([1-9][0-9]{0,3})[\\t ]+(.+)$", Pattern.DOTALL
        );

        Map<Reference,String> verses =
            new LinkedHashMap<Reference,String>();

        Map<String,Set<Integer>> chapters =
            new HashMap<String,Set<Integer>>();

        StringBuilder tsv = new StringBuilder();

        Map<Reference,Integer> emptyReferences =
            new TreeMap<Reference,Integer>();

        Pattern emptyPattern = Pattern.compile(
            "^([1-3]?[A-Za-z]+)[\\t ]+" +
            "([1-9][0-9]{0,3}):" +
            "([1-9][0-9]{0,3})[\\t ]*$"
        );

        int rowNumber = 0;

        try (BufferedReader reader =
                new BufferedReader(new StringReader(content))) {

            String line;

            while ((line = reader.readLine()) != null) {

                rowNumber++;

                if (line.isEmpty()) continue;

                Matcher empty = emptyPattern.matcher(line);

                if (empty.matches()) {

                    String emptyBook = ALIASES.get(
                        empty.group(1).toUpperCase(Locale.ROOT));

                    if (emptyBook == null) {
                        throw new IOException(
                            "Unknown empty reference at row " +
                            rowNumber);
                    }

                    Reference absent = new Reference(
                        emptyBook,
                        Integer.parseInt(empty.group(2)),
                        Integer.parseInt(empty.group(3)));

                    if (verses.containsKey(absent) ||
                            emptyReferences.containsKey(absent)) {

                        throw new IOException(
                            "Duplicate empty reference at row " +
                            rowNumber);
                    }

                    emptyReferences.put(absent, rowNumber);

                    // Preserve evidence of unavailable verse text.
                    // Do not fabricate, substitute or normalize it.
                    continue;
                }

                Matcher match = pattern.matcher(line);

                if (!match.matches()) {
                    throw new IOException(
                        "Unsupported publisher format at row " +
                        rowNumber);
                }

                String book = ALIASES.get(
                    match.group(1).toUpperCase(Locale.ROOT));

                if (book == null) {
                    throw new IOException(
                        "Unrecognized book at row " + rowNumber);
                }

                int chapter = Integer.parseInt(match.group(2));
                int verse = Integer.parseInt(match.group(3));

                String exactText = match.group(4);

                if (exactText.trim().isEmpty() ||
                        exactText.indexOf('\t') >= 0) {
                    throw new IOException(
                        "Invalid verse text at row " + rowNumber);
                }

                Reference ref = new Reference(
                    book, chapter, verse);

                if (verses.containsKey(ref) || emptyReferences.containsKey(ref)) {
                    throw new IOException(
                        "Duplicate reference at row " + rowNumber);
                }

                verses.put(ref, exactText);

                if (!chapters.containsKey(book)) {
                    chapters.put(book, new HashSet<Integer>());
                }

                chapters.get(book).add(chapter);

                tsv.append(book).append('\t')
                    .append(chapter).append('\t')
                    .append(verse).append('\t')
                    .append(exactText).append('\n');

                if (verses.size() > 100000) {
                    throw new IOException("Record limit exceeded");
                }
            }
        }

        check("All 66 canonical books present",
            booksComplete(chapters));

        int chapterTotal = 0;

        for (Set<Integer> values : chapters.values()) {
            chapterTotal += values.size();
        }

        check("All expected chapters represented",
            chaptersComplete(chapters) &&
            chapterTotal == 1189);

        check("Corpus record count within plausible bounds",
            verses.size() >= 30000 &&
            verses.size() <= 33000);

        byte[] normalized = tsv.toString()
            .getBytes(StandardCharsets.UTF_8);

        if (normalized.length > MAX_BYTES) {
            throw new IOException("Converted size limit exceeded");
        }

        Files.write(
            output, normalized, StandardOpenOption.CREATE_NEW);

        String hash = ScriptureCorpus.sha256(normalized);

        String revision =
            "sha256-" + hash.substring(0, 24);

        Manifest manifest = new Manifest(
            "engwebp",
            revision,
            "en",
            "protestant-66",
            "engwebp-vpl",
            "ebible-org-engwebp",
            "ebible-public-domain-local-review",
            hash,
            verses.size()
        );

        // Narrow import-session permission.
        // Not an authenticated production rights registry.

        ReadAuthority localGrant = new ReadAuthority() {
            @Override
            public boolean permitsLocalRead(Manifest m) {
                return m == manifest;
            }
        };

        ScriptureCorpus corpus = ScriptureCorpus.load(
            output, manifest, localGrant);

        check("Accepted Scripture engine loads full corpus",
            corpus.count() == verses.size());

        boolean exact = true;

        for (Map.Entry<Reference,String> entry :
                verses.entrySet()) {

            Optional<Verse> found =
                corpus.lookup(entry.getKey());

            if (!found.isPresent() ||
                    !found.get().exactText.equals(
                        entry.getValue())) {

                exact = false;
                break;
            }
        }

        check("Every imported verse preserves source text",
            exact);

        check("Genesis, John, Acts and Revelation anchors resolve",
            corpus.lookup(new Reference("GEN",1,1)).isPresent() &&
            corpus.lookup(new Reference("JHN",3,16)).isPresent() &&
            corpus.lookup(new Reference("ACT",2,4)).isPresent() &&
            corpus.lookup(new Reference("REV",22,21)).isPresent());

        List<Verse> acts = corpus.chapter("ACT",2);

        boolean ordered = !acts.isEmpty();
        int previous = 0;

        for (Verse verse : acts) {

            if (verse.reference.verse <= previous) {
                ordered = false;
            }

            previous = verse.reference.verse;
        }

        check("Numeric chapter ordering preserved", ordered);

        check("Missing verse remains unavailable",
            !corpus.lookup(
                new Reference("GEN",1,9999)).isPresent());

        boolean denied = false;

        try {
            ScriptureCorpus.load(
                output, manifest, null);

        } catch (SecurityException expected) {
            denied = true;
        }

        check("Unapproved import remains blocked", denied);

        StringBuilder emptyAudit = new StringBuilder();

        emptyAudit.append(
            "book_id\tchapter\tverse\toriginal_source_row\n");

        boolean absentVerified = true;

        for (Map.Entry<Reference,Integer> item :
                emptyReferences.entrySet()) {

            Reference ref = item.getKey();

            if (!chapters.containsKey(ref.bookId) ||
                    !chapters.get(ref.bookId).contains(ref.chapter) ||
                    corpus.lookup(ref).isPresent()) {

                absentVerified = false;
            }

            emptyAudit.append(ref.bookId).append('\t')
                .append(ref.chapter).append('\t')
                .append(ref.verse).append('\t')
                .append(item.getValue()).append('\n');
        }

        check(
            "Explicit empty source references remain unavailable",
            absentVerified
        );

        Files.write(
            Paths.get(args[2]),
            emptyAudit.toString().getBytes(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE_NEW
        );

        System.out.println(
            "EMPTY_REFERENCES=" + emptyReferences.size());

        System.out.println("BOOKS=" + chapters.size());
        System.out.println("CHAPTERS=" + chapterTotal);
        System.out.println("RECORDS=" + verses.size());
        System.out.println("SHA256=" + hash);
        System.out.println("REVISION=" + revision);
        System.out.println("TESTS_PASSED=" + tests);
    }

    private static boolean booksComplete(
            Map<String,Set<Integer>> chapters) {

        return chapters.size() == BOOKS.length &&
            chapters.keySet().containsAll(
                Arrays.asList(BOOKS));
    }

    private static boolean chaptersComplete(
            Map<String,Set<Integer>> chapters) {

        for (int i = 0; i < BOOKS.length; i++) {

            Set<Integer> actual = chapters.get(BOOKS[i]);

            if (actual == null ||
                    actual.size() != CHAPTER_COUNTS[i]) {
                return false;
            }

            for (int n = 1; n <= CHAPTER_COUNTS[i]; n++) {

                if (!actual.contains(n)) {
                    return false;
                }
            }
        }

        return true;
    }
}