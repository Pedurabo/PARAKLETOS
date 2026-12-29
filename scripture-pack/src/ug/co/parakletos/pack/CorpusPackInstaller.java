package ug.co.parakletos.pack;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import ug.co.parakletos.scripture.ScriptureCorpus;
import ug.co.parakletos.scripture.ScriptureCorpus.*;
import ug.co.parakletos.storage.ScriptureStore;

public final class CorpusPackInstaller {

    private CorpusPackInstaller() {}

    public static final class Prepared {

        public final ScriptureCorpus corpus;
        public final Manifest manifest;
        public final List<Reference> references;

        private Prepared(
                ScriptureCorpus corpus,
                Manifest manifest,
                List<Reference> refs) {

            this.corpus = corpus;
            this.manifest = manifest;

            this.references = Collections.unmodifiableList(
                new ArrayList<Reference>(refs));
        }
    }

    public static Prepared prepare(
            Path source,
            Manifest manifest,
            ReadAuthority authority) throws IOException {

        ScriptureCorpus corpus = ScriptureCorpus.load(
            source, manifest, authority);

        if (Files.size(source) > 32L * 1024 * 1024) {
            throw new IOException("Pack size limit exceeded");
        }

        byte[] raw = Files.readAllBytes(source);

        if (raw.length > 32 * 1024 * 1024 ||
                !ScriptureCorpus.sha256(raw).equals(
                    manifest.sha256)) {

            throw new IOException(
                "Reference index source integrity mismatch");
        }

        List<Reference> refs = new ArrayList<Reference>();

        Set<Reference> unique = new HashSet<Reference>();

        try (BufferedReader reader =
                new BufferedReader(
                    new StringReader(
                        new String(raw, StandardCharsets.UTF_8)))) {

            String line;

            while ((line = reader.readLine()) != null) {

                String[] fields = line.split("\t", -1);

                if (fields.length != 4) {
                    throw new IOException("Malformed pack row");
                }

                Reference ref = new Reference(
                    fields[0],
                    Integer.parseInt(fields[1]),
                    Integer.parseInt(fields[2]));

                Optional<Verse> verse = corpus.lookup(ref);

                if (!unique.add(ref) ||
                        !verse.isPresent() ||
                        !verse.get().exactText.equals(fields[3])) {

                    throw new IOException(
                        "Reference index or text mismatch");
                }

                refs.add(ref);
            }
        }

        if (refs.size() != manifest.expectedRecords) {
            throw new IOException("Pack record count mismatch");
        }

        return new Prepared(corpus, manifest, refs);
    }

    public static void install(
            ScriptureStore store,
            Prepared pack) {

        store.install(
            pack.corpus,
            pack.manifest,
            pack.references);
    }
}