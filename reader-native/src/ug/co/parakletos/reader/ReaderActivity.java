package ug.co.parakletos.reader;

import android.app.*;
import android.os.Bundle;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import ug.co.parakletos.scripture.ScriptureCorpus;
import ug.co.parakletos.scripture.ScriptureCorpus.*;
import ug.co.parakletos.storage.ScriptureStore;
import ug.co.parakletos.pack.CorpusPackInstaller;

public final class ReaderActivity extends Activity {

    private static final String HASH =
        "8324d8b8a00bb420ae0aeba1e0fe803f22d906d3980f9a5a0af867cac23cbfe6";

    private static final String EMPTY_HASH =
        "354fbec372f548bcde94cb85c22d07f2be29d615301b9aff28941968af4429d1";

    private static final String REV =
        "sha256-8324d8b8a00bb420ae0aeba1";

    private static final int RECORDS = 31098;

    private static final int NAVY = Color.rgb(16, 31, 54);
    private static final int CREAM = Color.rgb(250, 247, 237);
    private static final int GOLD = Color.rgb(212, 175, 85);

    private static final String[] BOOKS = (
        "GEN EXO LEV NUM DEU JOS JDG RUT " +
        "1SA 2SA 1KI 2KI 1CH 2CH EZR NEH EST JOB " +
        "PSA PRO ECC SNG ISA JER LAM EZK DAN HOS JOL " +
        "AMO OBA JON MIC NAM HAB ZEP HAG ZEC MAL " +
        "MAT MRK LUK JHN ACT ROM 1CO 2CO GAL EPH PHP COL " +
        "1TH 2TH 1TI 2TI TIT PHM HEB JAS 1PE 2PE " +
        "1JN 2JN 3JN JUD REV"
    ).split(" ");

    private static final String[] NAMES = (
        "Genesis|Exodus|Leviticus|Numbers|Deuteronomy|" +
        "Joshua|Judges|Ruth|1 Samuel|2 Samuel|" +
        "1 Kings|2 Kings|1 Chronicles|2 Chronicles|" +
        "Ezra|Nehemiah|Esther|Job|Psalms|Proverbs|" +
        "Ecclesiastes|Song of Solomon|Isaiah|Jeremiah|" +
        "Lamentations|Ezekiel|Daniel|Hosea|Joel|Amos|" +
        "Obadiah|Jonah|Micah|Nahum|Habakkuk|Zephaniah|" +
        "Haggai|Zechariah|Malachi|Matthew|Mark|Luke|" +
        "John|Acts|Romans|1 Corinthians|2 Corinthians|" +
        "Galatians|Ephesians|Philippians|Colossians|" +
        "1 Thessalonians|2 Thessalonians|1 Timothy|" +
        "2 Timothy|Titus|Philemon|Hebrews|James|" +
        "1 Peter|2 Peter|1 John|2 John|3 John|Jude|Revelation"
    ).split("\\|");

    private final Manifest edition = new Manifest(
        "engwebp", REV, "en", "protestant-66",
        "engwebp-vpl", "ebible-org-engwebp",
        "ebible-public-domain-local-review",
        HASH, RECORDS
    );

    /*
     * Local development entitlement pinned to the
     * owner-approved public-domain edition.
     * Not an authenticated production rights registry.
     */

    private final ReadAuthority authority = new ReadAuthority() {

        @Override
        public boolean permitsLocalRead(Manifest m) {

            return edition.editionId.equals(m.editionId) &&
                edition.revision.equals(m.revision) &&
                edition.language.equals(m.language) &&
                edition.canonId.equals(m.canonId) &&
                edition.versificationId.equals(m.versificationId) &&
                edition.sourceId.equals(m.sourceId) &&
                edition.rightsRecordId.equals(m.rightsRecordId) &&
                edition.sha256.equals(m.sha256) &&
                edition.expectedRecords == m.expectedRecords;
        }
    };

    private final ExecutorService worker =
        Executors.newSingleThreadExecutor();

    private final Map<String,Integer> chapterCounts =
        new HashMap<String,Integer>();

    private final Set<Reference> emptyRefs =
        new HashSet<Reference>();

    private ScriptureStore store;

    private ReaderChrome chrome;
    private TextView heading;

    @Override public void onBackPressed() {
        if (chrome != null && chrome.reading()) chrome.showHome();
        else super.onBackPressed();
    }
    private TextView body;
    private TextView status;

    private Button bookButton;
    private Button chapterButton;
    private Button previousButton;
    private Button nextButton;

    private ScrollView scroll;

    private int bookIndex;
    private int chapterNumber = 1;
    private int generation;
    private boolean ready;

    private volatile boolean closed;

    private int dp(float value) {

        return (int)(
            value * getResources()
                .getDisplayMetrics().density + 0.5f);
    }

    private TextView text(
            String content, int size, int color) {

        TextView view = new TextView(this);

        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(dp(8), dp(8), dp(8), dp(8));

        return view;
    }

    private Button button(String label) {

        Button button = new Button(this);

        button.setText(label);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setTextColor(NAVY);

        return button;
    }

    @Override
    public void onCreate(Bundle savedState) {

        super.onCreate(savedState);

        buildInterface();

        worker.execute(new Runnable() {

            @Override
            public void run() {

                try {
                    initializeReader();

                } catch (final Exception error) {

                    runOnUiThread(new Runnable() {

                        @Override
                        public void run() {

                            if (closed) return;

                            status.setText(
                                "Scripture unavailable. " +
                                "Local data validation failed.");

                            body.setText(
                                error.getClass().getSimpleName());

                            chrome.reference("Scripture unavailable");
                            setNavigationEnabled(false);
                        }
                    });
                }
            }
        });
    }

    private void buildInterface() {

        LinearLayout root = new LinearLayout(this);

        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);

        getWindow().setStatusBarColor(NAVY);
        getWindow().setNavigationBarColor(NAVY);
        scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout selection = new LinearLayout(this);

        selection.setOrientation(LinearLayout.HORIZONTAL);

        bookButton = button("Book");
        chapterButton = button("Chapter");

        selection.addView(bookButton,
            new LinearLayout.LayoutParams(0, -2, 1));

        selection.addView(chapterButton,
            new LinearLayout.LayoutParams(0, -2, 1));

                Button editionInfo = button("WEBP");
        editionInfo.setContentDescription("World English Bible Updated. Edition details");
        editionInfo.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("World English Bible Updated")
            .setMessage("WEBP is the only edition available offline.\n\nPublic-domain text from eBible.org.")
            .setPositiveButton("Close",null).show());
        Button settings = button("Aa");
        settings.setContentDescription("Reading settings");
        settings.setOnClickListener(v -> chrome.openSettings());
        LinearLayout tools = new LinearLayout(this);
        tools.addView(editionInfo,new LinearLayout.LayoutParams(0,-2,1));
        tools.addView(settings,new LinearLayout.LayoutParams(0,-2,1));
        page.addView(selection);
        page.addView(tools);

        heading = text("Preparing your Bible", 24, NAVY);

        heading.setTypeface(android.graphics.Typeface.SERIF);
        heading.setGravity(Gravity.CENTER);
        page.addView(heading);

        status = text(
            "Validating local Scripture database...", 13, NAVY);

        page.addView(status);

        body = text("", 19, NAVY);

        body.setTextIsSelectable(true);
        body.setLineSpacing(dp(5), 1.0f);

        body.setPadding(dp(18), dp(8), dp(18), dp(20));

        body.setTypeface(android.graphics.Typeface.SERIF);
        page.addView(body);
        LinearLayout navigation = new LinearLayout(this);

        previousButton = button("Previous chapter");
        nextButton = button("Next chapter");

        navigation.addView(previousButton,
            new LinearLayout.LayoutParams(0, -2, 1));

        navigation.addView(nextButton,
            new LinearLayout.LayoutParams(0, -2, 1));

        page.addView(navigation);

        TextView attribution = text(
            "WEBP | Public-domain text from eBible.org",
            12, NAVY);

        attribution.setGravity(Gravity.CENTER);

        page.addView(attribution);

        setContentView(root);

        setNavigationEnabled(false);

        bookButton.setOnClickListener(
            new View.OnClickListener() {

                @Override
                public void onClick(View view) {

                    if (!ready) return;

                    new AlertDialog.Builder(ReaderActivity.this)
                        .setTitle("Choose a book")
                        .setItems(NAMES,
                            new DialogInterface.OnClickListener() {

                                @Override
                                public void onClick(
                                        DialogInterface dialog,
                                        int which) {

                                    navigate(which, 1);
                                }
                            })
                        .show();
                }
            });

        chapterButton.setOnClickListener(
            new View.OnClickListener() {

                @Override
                public void onClick(View view) {

                    if (!ready) return;

                    int count = chapterCounts.get(
                        BOOKS[bookIndex]);

                    String[] labels = new String[count];

                    for (int i = 0; i < count; i++) {
                        labels[i] = "Chapter " + (i + 1);
                    }

                    new AlertDialog.Builder(ReaderActivity.this)
                        .setTitle(NAMES[bookIndex])
                        .setItems(labels,
                            new DialogInterface.OnClickListener() {

                                @Override
                                public void onClick(
                                        DialogInterface dialog,
                                        int which) {

                                    navigate(bookIndex, which + 1);
                                }
                            })
                        .show();
                }
            });

        previousButton.setOnClickListener(
            new View.OnClickListener() {

                @Override
                public void onClick(View view) {

                    if (!ready) return;

                    if (chapterNumber > 1) {

                        navigate(bookIndex, chapterNumber - 1);

                    } else if (bookIndex > 0) {

                        int b = bookIndex - 1;

                        navigate(b, chapterCounts.get(BOOKS[b]));
                    }
                }
            });

        nextButton.setOnClickListener(
            new View.OnClickListener() {

                @Override
                public void onClick(View view) {

                    if (!ready) return;

                    if (chapterNumber <
                            chapterCounts.get(BOOKS[bookIndex])) {

                        navigate(bookIndex, chapterNumber + 1);

                    } else if (bookIndex < BOOKS.length - 1) {

                        navigate(bookIndex + 1, 1);
                    }
                }
            });
    }

    private void setNavigationEnabled(boolean value) {

        bookButton.setEnabled(value);
        chapterButton.setEnabled(value);
        previousButton.setEnabled(value);
        nextButton.setEnabled(value);
    }

    private void copyAsset(String name, File destination)
            throws IOException {

        try (InputStream input = getAssets().open(name);
             OutputStream output = Files.newOutputStream(
                destination.toPath(),
                StandardOpenOption.CREATE_NEW)) {

            byte[] buffer = new byte[8192];
            int n;
            int total = 0;

            while ((n = input.read(buffer)) != -1) {

                total += n;

                if (total > 32 * 1024 * 1024) {
                    throw new IOException("Corpus size exceeded");
                }

                output.write(buffer, 0, n);
            }
        }
    }

    private void initializeReader() throws Exception {

        File readyFile = new File(
            getFilesDir(), "reader-ready.txt");

        Files.deleteIfExists(readyFile.toPath());

        File temporary = Files.createTempFile(
            getCacheDir().toPath(), "corpus-", ".tmp").toFile();

        Files.delete(temporary.toPath());

        File empty = Files.createTempFile(
            getCacheDir().toPath(), "empty-", ".tmp").toFile();

        Files.delete(empty.toPath());

        try {
            copyAsset("engwebp.tsv", temporary);

            copyAsset("ExplicitEmptyReferences.tsv", empty);

            if (!ScriptureCorpus.sha256(
                    Files.readAllBytes(empty.toPath()))
                    .equals(EMPTY_HASH)) {

                throw new IOException(
                    "Empty-reference audit mismatch");
            }

            CorpusPackInstaller.Prepared pack =
                CorpusPackInstaller.prepare(
                    temporary.toPath(), edition, authority);

            if (pack.references.size() != RECORDS ||
                    BOOKS.length != NAMES.length) {

                throw new IOException("Corpus identity mismatch");
            }

            Set<String> chapters = new HashSet<String>();

            for (Reference ref : pack.references) {

                Integer old = chapterCounts.get(ref.bookId);

                if (old == null || ref.chapter > old) {
                    chapterCounts.put(ref.bookId, ref.chapter);
                }

                chapters.add(
                    ref.bookId + "\t" + ref.chapter);
            }

            if (chapterCounts.size() != 66 ||
                    chapters.size() != 1189) {

                throw new IOException("Book or chapter mismatch");
            }

            List<String> audit = Files.readAllLines(
                empty.toPath(), StandardCharsets.UTF_8);

            if (audit.size() != 6 ||
                    !audit.get(0).equals(
                        "book_id\tchapter\tverse\toriginal_source_row")) {

                throw new IOException("Invalid empty-reference audit");
            }

            for (int i = 1; i < audit.size(); i++) {

                String[] fields = audit.get(i).split("\t");

                if (fields.length != 4) {
                    throw new IOException("Malformed audit entry");
                }

                Reference absent = new Reference(
                    fields[0],
                    Integer.parseInt(fields[1]),
                    Integer.parseInt(fields[2]));

                if (!emptyRefs.add(absent) ||
                        pack.corpus.lookup(absent).isPresent()) {

                    throw new IOException(
                        "Empty-reference integrity mismatch");
                }
            }

            File database = new File(
                getFilesDir(), "webp-reader.db");

            boolean existing = database.exists();

            store = new ScriptureStore(database, authority);

            if (!existing) {

                CorpusPackInstaller.install(store, pack);
            }

            // Revalidate all persisted text before exposing it.

            int compared = 0;

            for (String key : chapters) {

                String[] fields = key.split("\t");

                String book = fields[0];
                int chapter = Integer.parseInt(fields[1]);

                List<Verse> expected =
                    pack.corpus.chapter(book, chapter);

                List<ScriptureStore.StoredVerse> actual =
                    store.chapter("engwebp", REV, book, chapter);

                if (expected.size() != actual.size()) {
                    throw new IOException(
                        "Persisted chapter mismatch");
                }

                for (int i = 0; i < expected.size(); i++) {

                    Verse e = expected.get(i);
                    ScriptureStore.StoredVerse a = actual.get(i);

                    if (!e.reference.equals(a.reference) ||
                            !e.exactText.equals(a.exactText)) {

                        throw new IOException(
                            "Persisted Scripture text mismatch");
                    }

                    compared++;
                }
            }

            if (compared != RECORDS) {
                throw new IOException("Corpus verification incomplete");
            }

            String marker =
                "pid=" + android.os.Process.myPid() + "\n" +
                "mode=" + (existing ? "REOPENED" : "IMPORTED") + "\n" +
                "records=" + compared + "\n" +
                "chapters=" + chapters.size() + "\n" +
                "sha256=" + HASH + "\n";

            Files.write(
                readyFile.toPath(),
                marker.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE_NEW
            );

            runOnUiThread(new Runnable() {

                @Override
                public void run() {

                    if (closed) return;

                    ready = true;

                    status.setVisibility(View.GONE);
                    chrome.enabled(true);

                    setNavigationEnabled(true);

                    SharedPreferences preferences =
                        getSharedPreferences("reader-position", 0);

                    int savedBook =
                        preferences.getInt("book", 0);

                    int savedChapter =
                        preferences.getInt("chapter", 1);

                    if (savedBook < 0 ||
                            savedBook >= BOOKS.length) {
                        savedBook = 0;
                    }

                    if (savedChapter < 1 ||
                            savedChapter >
                            chapterCounts.get(BOOKS[savedBook])) {

                        savedChapter = 1;
                    }

                    navigate(savedBook, savedChapter);
                }
            });

        } finally {

            Files.deleteIfExists(temporary.toPath());
            Files.deleteIfExists(empty.toPath());
        }
    }

    private void navigate(int book, int chapter) {

        if (!ready || closed) return;

        bookIndex = book;
        chapterNumber = chapter;

        final int request = ++generation;
        final int selectedBook = book;
        final int selectedChapter = chapter;

        bookButton.setText(NAMES[book]);

        chapterButton.setText("Chapter " + chapter);

        heading.setText(NAMES[book] + " " + chapter);

        body.setText("Loading chapter...");

        previousButton.setEnabled(book > 0 || chapter > 1);

        nextButton.setEnabled(
            book < BOOKS.length - 1 ||
            chapter < chapterCounts.get(BOOKS[book]));

        worker.execute(new Runnable() {

            @Override
            public void run() {

                try {
                    List<ScriptureStore.StoredVerse> verses =
                        store.chapter(
                            "engwebp", REV,
                            BOOKS[selectedBook],
                            selectedChapter);

                    TreeMap<Integer,String> display =
                        new TreeMap<Integer,String>();

                    for (ScriptureStore.StoredVerse verse : verses) {

                        display.put(
                            verse.reference.verse,
                            verse.exactText);
                    }

                    for (Reference absent : emptyRefs) {

                        if (absent.bookId.equals(BOOKS[selectedBook]) &&
                                absent.chapter == selectedChapter) {

                            display.put(
                                absent.verse,
                                "[Verse text unavailable in this edition]");
                        }
                    }

                    if (display.isEmpty()) {
                        throw new IOException("Chapter unavailable");
                    }

                    StringBuilder text = new StringBuilder();

                    for (Map.Entry<Integer,String> entry :
                            display.entrySet()) {

                        text.append(entry.getKey()).append("  ")
                            .append(entry.getValue())
                            .append("\n\n");
                    }

                    final String rendered = text.toString();

                    runOnUiThread(new Runnable() {

                        @Override
                        public void run() {

                            if (closed || request != generation) {
                                return;
                            }

                            body.setText(rendered);
                            chrome.reference(heading.getText()+" · WEBP");
                            scroll.scrollTo(0, 0);

                            getSharedPreferences(
                                "reader-position", 0)
                                .edit()
                                .putInt("book", selectedBook)
                                .putInt("chapter", selectedChapter)
                                .apply();
                        }
                    });

                } catch (Exception error) {

                    runOnUiThread(new Runnable() {

                        @Override
                        public void run() {

                            if (closed || request != generation) {
                                return;
                            }

                            body.setText(
                                "Chapter unavailable. " +
                                "Scripture validation or access failed.");
                        }
                    });
                }
            }
        });
    }

    @Override
    protected void onDestroy() {

        closed = true;

        worker.execute(new Runnable() {

            @Override
            public void run() {

                if (store != null) {
                    store.close();
                    store = null;
                }
            }
        });

        worker.shutdown();

        super.onDestroy();
    }

    @Override
    public void setContentView(android.view.View original) {
        android.widget.LinearLayout container =
            new android.widget.LinearLayout(this);

        container.setOrientation(
            android.widget.LinearLayout.VERTICAL
        );

        android.widget.Button study =
            new android.widget.Button(this);

        study.setText("Bookmarks & Notes");

        study.setOnClickListener(
            new android.view.View.OnClickListener() {
                @Override
                public void onClick(android.view.View view) {
                    new AnnotationPanel(
                        ReaderActivity.this,
                        worker, store, edition, BOOKS, NAMES
                    ).open();
                }
            }
        );

        container.addView(
            study,
            new android.widget.LinearLayout.LayoutParams(
                -1, -2
            )
        );


        android.widget.Button search =
            new android.widget.Button(this);

        search.setText("Search Bible");

        search.setOnClickListener(
            new android.view.View.OnClickListener() {
                @Override
                public void onClick(android.view.View view) {
                    new SearchPanel(
                        ReaderActivity.this,
                        worker,
                        store,
                        edition,
                        new SearchPanel.Navigation() {
                            @Override
                            public void open(String book, int chapter) {
                                for (int i = 0; i < BOOKS.length; i++) {
                                    if (BOOKS[i].equals(book)) {
                                        navigate(i, chapter);
                                        return;
                                    }
                                }
                            }
                        }
                    ).open();
                }
            }
        );

        container.addView(
            search,
            new android.widget.LinearLayout.LayoutParams(-1, -2)
        );
        container.addView(
            original,
            new android.widget.LinearLayout.LayoutParams(
                -1, 0, 1f
            )
        );

        ReaderDisplay.attach(
            this,
            container,
            body,
            heading
        );

        Button settings = (Button)container.getChildAt(container.indexOfChild(original)-1);
        chrome = new ReaderChrome(this, container, original, heading, search, study, settings);
        chrome.mount();
        super.setContentView(container);
    }
}