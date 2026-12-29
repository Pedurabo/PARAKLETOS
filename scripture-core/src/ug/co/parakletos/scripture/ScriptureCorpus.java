package ug.co.parakletos.scripture;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

public final class ScriptureCorpus {

    private static final int MAX_BYTES = 32 * 1024 * 1024;
    private static final int MAX_RECORDS = 100000;

    /*
     * Production must supply an independently authenticated
     * rights authority. Pack metadata cannot authorize itself.
     */
    public interface ReadAuthority {
        boolean permitsLocalRead(Manifest manifest);
    }

    public static final class Manifest {

        public final String editionId;
        public final String revision;
        public final String language;
        public final String canonId;
        public final String versificationId;
        public final String sourceId;
        public final String rightsRecordId;
        public final String sha256;
        public final int expectedRecords;

        public Manifest(
                String editionId,
                String revision,
                String language,
                String canonId,
                String versificationId,
                String sourceId,
                String rightsRecordId,
                String sha256,
                int expectedRecords) {

            this.editionId = identifier(editionId);
            this.revision = identifier(revision);
            this.language = identifier(language);
            this.canonId = identifier(canonId);
            this.versificationId = identifier(versificationId);
            this.sourceId = identifier(sourceId);
            this.rightsRecordId = identifier(rightsRecordId);

            if (sha256 == null ||
                    !sha256.matches("[0-9a-fA-F]{64}")) {
                throw new IllegalArgumentException("Invalid SHA256");
            }

            if (expectedRecords < 1 ||
                    expectedRecords > MAX_RECORDS) {
                throw new IllegalArgumentException(
                    "Invalid record count");
            }

            this.sha256 = sha256.toLowerCase(Locale.ROOT);
            this.expectedRecords = expectedRecords;
        }
    }

    public static final class Reference
            implements Comparable<Reference> {

        public final String bookId;
        public final int chapter;
        public final int verse;

        public Reference(String bookId, int chapter, int verse) {

            this.bookId = identifier(bookId);

            if (chapter < 1 || chapter > 9999 ||
                    verse < 1 || verse > 9999) {
                throw new IllegalArgumentException(
                    "Invalid reference");
            }

            this.chapter = chapter;
            this.verse = verse;
        }

        @Override
        public int compareTo(Reference other) {

            int result = bookId.compareTo(other.bookId);

            if (result != 0) return result;

            result = Integer.compare(chapter, other.chapter);

            if (result != 0) return result;

            return Integer.compare(verse, other.verse);
        }

        @Override
        public boolean equals(Object other) {

            return other instanceof Reference &&
                compareTo((Reference) other) == 0;
        }

        @Override
        public int hashCode() {
            return Objects.hash(bookId, chapter, verse);
        }
    }

    public static final class Verse {

        public final Manifest edition;
        public final Reference reference;
        public final String exactText;

        private Verse(
                Manifest edition,
                Reference reference,
                String exactText) {

            this.edition = edition;
            this.reference = reference;
            this.exactText = exactText;
        }
    }

    private final Manifest manifest;
    private final ReadAuthority authority;
    private final NavigableMap<Reference, Verse> verses;

    private ScriptureCorpus(
            Manifest manifest,
            ReadAuthority authority,
            NavigableMap<Reference, Verse> verses) {

        this.manifest = manifest;
        this.authority = authority;

        this.verses = Collections.unmodifiableNavigableMap(
            new TreeMap<Reference, Verse>(verses));
    }

    private static String identifier(String value) {

        if (value == null ||
                !value.matches("[A-Za-z0-9._-]{1,100}")) {
            throw new IllegalArgumentException(
                "Invalid identifier");
        }

        return value;
    }

    private static void authorize(
            Manifest manifest,
            ReadAuthority authority) {

        if (authority == null ||
                !authority.permitsLocalRead(manifest)) {
            throw new SecurityException(
                "Local reading permission unavailable");
        }
    }

    public static String sha256(byte[] data) {

        try {
            byte[] digest = MessageDigest
                .getInstance("SHA-256").digest(data);

            StringBuilder result = new StringBuilder(64);

            for (byte value : digest) {
                int n = value & 0xff;
                result.append(Character.forDigit(n >>> 4, 16));
                result.append(Character.forDigit(n & 15, 16));
            }

            return result.toString();

        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static byte[] readBounded(Path path)
            throws IOException {

        try (InputStream input = Files.newInputStream(path);
             ByteArrayOutputStream output =
                new ByteArrayOutputStream()) {

            byte[] buffer = new byte[8192];
            int count;
            int total = 0;

            while ((count = input.read(buffer)) != -1) {

                total += count;

                if (total > MAX_BYTES) {
                    throw new IOException(
                        "Corpus size limit exceeded");
                }

                output.write(buffer, 0, count);
            }

            return output.toByteArray();
        }
    }

    public static ScriptureCorpus load(
            Path source,
            Manifest manifest,
            ReadAuthority authority) throws IOException {

        Objects.requireNonNull(source, "Source");
        Objects.requireNonNull(manifest, "Manifest");

        authorize(manifest, authority);

        byte[] raw = readBounded(source);

        if (!sha256(raw).equals(manifest.sha256)) {
            throw new IOException("Corpus integrity mismatch");
        }

        String content = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(raw))
            .toString();

        NavigableMap<Reference, Verse> staged =
            new TreeMap<Reference, Verse>();

        try (BufferedReader reader =
                new BufferedReader(new StringReader(content))) {

            String line;
            int row = 0;

            while ((line = reader.readLine()) != null) {

                row++;

                if (row > manifest.expectedRecords) {
                    throw new IOException(
                        "Unexpected additional records");
                }

                String[] fields = line.split("\t", -1);

                if (fields.length != 4) {
                    throw new IOException("Malformed row " + row);
                }

                Reference reference;

                try {
                    if (!fields[1].matches("[1-9][0-9]{0,3}") ||
                        !fields[2].matches("[1-9][0-9]{0,3}")) {

                        throw new IllegalArgumentException();
                    }

                    reference = new Reference(
                        fields[0],
                        Integer.parseInt(fields[1]),
                        Integer.parseInt(fields[2]));

                } catch (IllegalArgumentException error) {
                    throw new IOException(
                        "Invalid reference at row " + row);
                }

                String exactText = fields[3];

                if (exactText.trim().isEmpty() ||
                        exactText.length() > 20000) {

                    throw new IOException(
                        "Invalid text at row " + row);
                }

                for (int i = 0; i < exactText.length(); i++) {

                    if (Character.isISOControl(
                            exactText.charAt(i))) {

                        throw new IOException(
                            "Control character in verse text");
                    }
                }

                if (staged.containsKey(reference)) {
                    throw new IOException("Duplicate reference");
                }

                staged.put(reference,
                    new Verse(manifest, reference, exactText));
            }
        }

        if (staged.size() != manifest.expectedRecords) {
            throw new IOException("Record count mismatch");
        }

        // Recheck admission before exposing any loaded text.
        authorize(manifest, authority);

        return new ScriptureCorpus(
            manifest, authority, staged);
    }

    public Optional<Verse> lookup(Reference reference) {

        authorize(manifest, authority);

        return Optional.ofNullable(
            verses.get(Objects.requireNonNull(reference)));
    }

    public List<Verse> chapter(String book, int chapter) {

        authorize(manifest, authority);

        Reference first = new Reference(book, chapter, 1);
        Reference last = new Reference(book, chapter, 9999);

        return Collections.unmodifiableList(
            new ArrayList<Verse>(
                verses.subMap(first, true, last, true).values()));
    }

    public int count() {

        authorize(manifest, authority);

        return verses.size();
    }
}