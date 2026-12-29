import ug.co.parakletos.scripture.ScriptureCorpus;
import ug.co.parakletos.scripture.ScriptureCorpus.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CharacterCodingException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;

public final class ScriptureCorpusTest {

    private static int passed = 0;
    private static int fixtureId = 0;

    private static Path root;

    private static final String SAMPLE =
        "TEST-A\t1\t2\tSynthetic record two.\n" +
        "TEST-A\t1\t1\tSynthetic record one.  \n" +
        "TEST-A\t2\t1\tSynthetic record three.\n" +
        "TEST-B\t1\t1\tSynthetic record four.\n";

    interface Action {
        void run() throws Exception;
    }

    static void check(String name, boolean result) {

        if (!result) {
            throw new AssertionError(name);
        }

        passed++;
        System.out.println("PASS: " + name);
    }

    static void rejects(
            String name,
            Class<? extends Exception> type,
            Action action) throws Exception {

        try {
            action.run();
        } catch (Exception error) {

            if (!type.isInstance(error)) {
                throw error;
            }

            check(name, true);
            return;
        }

        throw new AssertionError("Expected rejection: " + name);
    }

    static Manifest manifest(byte[] raw, int count) {

        return new Manifest(
            "synthetic-edition", "1", "en",
            "synthetic-canon", "synthetic-versification",
            "synthetic-source", "test-rights",
            ScriptureCorpus.sha256(raw), count);
    }

    static byte[] bytes(String text) {

        return text.getBytes(StandardCharsets.UTF_8);
    }

    static Path fixture(byte[] raw) throws IOException {

        Path path = root.resolve(
            "synthetic-" + (++fixtureId) + ".tsv");

        Files.write(path, raw);

        return path;
    }

    static ScriptureCorpus load(byte[] raw, int count)
            throws IOException {

        return ScriptureCorpus.load(
            fixture(raw), manifest(raw, count), m -> true);
    }

    public static void main(String[] args) throws Exception {

        root = Paths.get(args[0]);

        byte[] raw = bytes(SAMPLE);
        Path path = fixture(raw);
        Manifest manifest = manifest(raw, 4);

        AtomicBoolean allowed = new AtomicBoolean(true);

        ScriptureCorpus corpus = ScriptureCorpus.load(
            path, manifest, m -> allowed.get());

        Reference first = new Reference("TEST-A", 1, 1);

        check("Expected record count",
            corpus.count() == 4);

        check("Exact reference lookup",
            corpus.lookup(first).isPresent());

        check("Exact text whitespace preserved",
            corpus.lookup(first).get().exactText.equals(
                "Synthetic record one.  "));

        check("Missing reference returns empty",
            !corpus.lookup(
                new Reference("TEST-A", 1, 9)).isPresent());

        check("Chapter ordering",
            corpus.chapter("TEST-A", 1)
                .get(0).reference.verse == 1 &&
            corpus.chapter("TEST-A", 1)
                .get(1).reference.verse == 2);

        check("Chapter isolation",
            corpus.chapter("TEST-A", 1).size() == 2);

        check("Book isolation",
            corpus.chapter("TEST-B", 1).size() == 1);

        check("Missing chapter is empty",
            corpus.chapter("TEST-A", 9).isEmpty());

        check("Edition identity retained",
            corpus.lookup(first).get().edition == manifest);

        check("Reference value equality",
            first.equals(new Reference("TEST-A", 1, 1)));

        rejects("Immutable chapter result",
            UnsupportedOperationException.class,
            () -> corpus.chapter("TEST-A", 1).clear());

        rejects("Invalid verse number",
            IllegalArgumentException.class,
            () -> new Reference("TEST-A", 1, 0));

        rejects("Denied rights block import",
            SecurityException.class,
            () -> ScriptureCorpus.load(
                path, manifest, m -> false));

        rejects("Absent rights authority blocks import",
            SecurityException.class,
            () -> ScriptureCorpus.load(
                path, manifest, null));

        byte[] altered = bytes(SAMPLE + "Changed");

        rejects("Modified corpus checksum rejected",
            IOException.class,
            () -> ScriptureCorpus.load(
                fixture(altered), manifest, m -> true));

        rejects("Duplicate references rejected",
            IOException.class,
            () -> load(bytes(
                "TEST-A\t1\t1\tSynthetic A\n" +
                "TEST-A\t1\t1\tSynthetic B\n"), 2));

        rejects("Missing expected records rejected",
            IOException.class,
            () -> load(raw, 5));

        rejects("Surplus records rejected",
            IOException.class,
            () -> load(raw, 3));

        rejects("Malformed record rejected",
            IOException.class,
            () -> load(bytes("TEST-A\t1\t1"), 1));

        rejects("Noncanonical numeric reference rejected",
            IOException.class,
            () -> load(bytes("TEST-A\t01\t1\tSynthetic"), 1));

        rejects("Empty verse rejected",
            IOException.class,
            () -> load(bytes("TEST-A\t1\t1\t   "), 1));

        rejects("Invalid UTF-8 rejected",
            CharacterCodingException.class,
            () -> load(new byte[] {
                (byte)0xc3, (byte)0x28
            }, 1));

        ScriptureCorpus unicode = load(
            bytes("TEST-A\t1\t1\tSynthetic \u03b1\u05d0\n"), 1);

        check("Unicode text preserved",
            unicode.lookup(first).get().exactText.equals(
                "Synthetic \u03b1\u05d0"));

        AtomicInteger decisions = new AtomicInteger();

        rejects("Rights rechecked before import exposure",
            SecurityException.class,
            () -> ScriptureCorpus.load(
                path, manifest,
                m -> decisions.incrementAndGet() == 1));

        allowed.set(false);

        rejects("Revocation blocks exact lookup",
            SecurityException.class,
            () -> corpus.lookup(first));

        rejects("Revocation blocks chapter retrieval",
            SecurityException.class,
            () -> corpus.chapter("TEST-A", 1));

        rejects("Revocation blocks corpus count",
            SecurityException.class,
            () -> corpus.count());

        allowed.set(true);

        rejects("Invalid replacement remains isolated",
            IOException.class,
            () -> load(bytes("invalid"), 1));

        check("Accepted corpus remains unchanged",
            corpus.count() == 4 &&
            corpus.lookup(first).isPresent());

        System.out.println("TESTS_PASSED=" + passed);
    }
}