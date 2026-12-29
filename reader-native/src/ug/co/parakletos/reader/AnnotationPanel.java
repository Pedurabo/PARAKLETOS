package ug.co.parakletos.reader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

import ug.co.parakletos.scripture.ScriptureCorpus.Manifest;
import ug.co.parakletos.scripture.ScriptureCorpus.Reference;
import ug.co.parakletos.storage.ScriptureStore;

final class AnnotationPanel {
    private final Activity activity;
    private final ExecutorService worker;
    private final ScriptureStore scripture;
    private final Manifest edition;
    private final String[] books;
    private final String[] names;

    AnnotationPanel(
            Activity a, ExecutorService w, ScriptureStore s,
            Manifest e, String[] b, String[] n) {
        activity = a;
        worker = w;
        scripture = s;
        edition = e;
        books = b;
        names = n;
    }

    private boolean active() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    private void message(String value) {
        if (active()) {
            Toast.makeText(
                activity, value, Toast.LENGTH_LONG
            ).show();
        }
    }

    private void ui(final Runnable task) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (active()) {
                    task.run();
                }
            }
        });
    }

    private AnnotationDb database() {
        return new AnnotationDb(
            activity.getApplicationContext(),
            "reader-annotations.db"
        );
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * activity.getResources()
            .getDisplayMetrics().density);
        layout.setPadding(p, p, p, p);
        return layout;
    }

    private void secure(AlertDialog dialog) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SECURE
            );
        }
    }

    void open() {
        if (scripture == null || edition == null) {
            message("Please wait for the Bible reader to finish loading.");
            return;
        }

        new AlertDialog.Builder(activity)
            .setTitle("My study")
            .setItems(
                new String[]{"Choose a verse", "Bookmarks and notes"},
                new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            chooseVerse();
                        } else {
                            showSaved();
                        }
                    }
                }
            )
            .setNegativeButton("Close", null)
            .show();
    }

    private void chooseVerse() {
        final LinearLayout layout = column();

        final Spinner book = new Spinner(activity);

        ArrayAdapter<String> adapter =
            new ArrayAdapter<String>(
                activity,
                android.R.layout.simple_spinner_item,
                names
            );

        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );

        book.setAdapter(adapter);

        final EditText chapter = new EditText(activity);
        chapter.setHint("Chapter");
        chapter.setInputType(InputType.TYPE_CLASS_NUMBER);

        final EditText verse = new EditText(activity);
        verse.setHint("Verse");
        verse.setInputType(InputType.TYPE_CLASS_NUMBER);

        int bookIndex = 0;
        int chapterNumber = 1;

        SharedPreferences position = activity.getSharedPreferences(
            "reader-position", 0
        );

        Map<String, ?> saved = position.getAll();

        Object storedBook = saved.get("book");
        Object storedChapter = saved.get("chapter");

        if (storedBook instanceof Number) {
            int candidate = ((Number) storedBook).intValue();

            if (candidate >= 0 && candidate < books.length) {
                bookIndex = candidate;
            }
        } else if (storedBook instanceof String) {
            for (int i = 0; i < books.length; i++) {
                if (books[i].equals(storedBook)) {
                    bookIndex = i;
                    break;
                }
            }
        }

        if (storedChapter instanceof Number) {
            chapterNumber = Math.max(
                1, ((Number) storedChapter).intValue()
            );
        }

        book.setSelection(bookIndex);
        chapter.setText(String.valueOf(chapterNumber));
        verse.setText("1");

        layout.addView(book);
        layout.addView(chapter);
        layout.addView(verse);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle("Choose Scripture reference")
            .setView(layout)
            .setPositiveButton("Open", null)
            .setNegativeButton("Cancel", null)
            .create();

        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        AnnotationDb.Anchor anchor =
                            new AnnotationDb.Anchor(
                                edition.editionId,
                                edition.revision,
                                books[book.getSelectedItemPosition()],
                                Integer.parseInt(chapter.getText().toString()),
                                Integer.parseInt(verse.getText().toString())
                            );

                        dialog.dismiss();
                        loadEditor(anchor, false);
                    } catch (RuntimeException ex) {
                        message("Enter a valid chapter and verse.");
                    }
                }
            });
    }

    private void loadEditor(
            final AnnotationDb.Anchor anchor,
            final boolean existing) {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try (AnnotationDb db = database()) {
                    String exact = null;

                    if (edition.editionId.equals(anchor.edition)
                            && edition.revision.equals(anchor.revision)) {
                        Optional<ScriptureStore.StoredVerse> found =
                            scripture.lookup(
                                anchor.edition,
                                anchor.revision,
                                new Reference(
                                    anchor.book, anchor.chapter, anchor.verse
                                )
                            );

                        if (found.isPresent()) {
                            exact = found.get().exactText;
                        }
                    }

                    AnnotationDb.Entry entry = db.get(anchor);

                    if (exact == null &&
                            (!existing || entry.version == 0)) {
                        ui(new Runnable() {
                            @Override
                            public void run() {
                                message(
                                    "Verse unavailable in this edition."
                                );
                            }
                        });
                        return;
                    }

                    final AnnotationDb.Entry loaded = entry;
                    final String text = exact;

                    ui(new Runnable() {
                        @Override
                        public void run() {
                            edit(loaded, text);
                        }
                    });
                } catch (RuntimeException ex) {
                    ui(new Runnable() {
                        @Override
                        public void run() {
                            message("Study entry could not be opened.");
                        }
                    });
                }
            }
        });
    }

    private void edit(
            final AnnotationDb.Entry old,
            String scriptureText) {
        final LinearLayout layout = column();

        TextView reference = new TextView(activity);
        reference.setText(
            old.anchor.label() + "\n" +
            old.anchor.edition + "\n" +
            (scriptureText == null
                ? "Scripture unavailable; your note is retained."
                : scriptureText)
        );
        reference.setTextSize(16);
        layout.addView(reference);

        final CheckBox bookmark = new CheckBox(activity);
        bookmark.setText("Bookmark this verse");
        bookmark.setChecked(old.bookmark);
        layout.addView(bookmark);

        final EditText note = new EditText(activity);
        note.setHint("Private study note");
        note.setInputType(
            InputType.TYPE_CLASS_TEXT |
            InputType.TYPE_TEXT_FLAG_MULTI_LINE |
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );
        note.setImportantForAutofill(
            View.IMPORTANT_FOR_AUTOFILL_NO
        );
        note.setMinLines(3);
        note.setMaxLines(6);
        note.setFilters(new InputFilter[]{
            new InputFilter.LengthFilter(AnnotationDb.MAX_NOTE)
        });

        if (old.note != null) {
            note.setText(old.note);
        }

        layout.addView(note);

        TextView privacy = new TextView(activity);
        privacy.setText(
            "Stored on this device. No account or cloud sync."
        );
        layout.addView(privacy);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(layout);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle("Bookmark and note")
            .setView(scroll)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create();

        dialog.show();
        secure(dialog);

        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    final String value = note.getText().toString();
                    final boolean marked = bookmark.isChecked();

                    if ((old.note != null && value.trim().isEmpty())
                            || (old.bookmark && !marked)) {
                        AlertDialog confirmation =
                            new AlertDialog.Builder(activity)
                                .setTitle("Remove saved information?")
                                .setMessage(
                                    "The selected note or bookmark will be removed."
                                )
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton(
                                    "Confirm",
                                    new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(
                                                DialogInterface d, int which) {
                                            persist(
                                                dialog, old, marked, value
                                            );
                                        }
                                    }
                                )
                                .create();

                        confirmation.show();
                        secure(confirmation);
                    } else {
                        persist(dialog, old, marked, value);
                    }
                }
            });
    }

    private void persist(
            final AlertDialog dialog,
            final AnnotationDb.Entry old,
            final boolean bookmark,
            final String note) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setEnabled(false);

        worker.execute(new Runnable() {
            @Override
            public void run() {
                try (AnnotationDb db = database()) {
                    db.save(old.anchor, old.version, bookmark, note);

                    ui(new Runnable() {
                        @Override
                        public void run() {
                            dialog.dismiss();
                            message("Study entry saved.");
                        }
                    });
                } catch (RuntimeException ex) {
                    ui(new Runnable() {
                        @Override
                        public void run() {
                            dialog.getButton(
                                AlertDialog.BUTTON_POSITIVE
                            ).setEnabled(true);

                            message(
                                "Save failed. Reopen the entry before retrying."
                            );
                        }
                    });
                }
            }
        });
    }

    private void showSaved() {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try (AnnotationDb db = database()) {
                    final List<AnnotationDb.Entry> rows = db.saved();

                    ui(new Runnable() {
                        @Override
                        public void run() {
                            if (rows.isEmpty()) {
                                message("No saved bookmarks or notes.");
                                return;
                            }

                            String[] labels = new String[rows.size()];

                            for (int i = 0; i < rows.size(); i++) {
                                AnnotationDb.Entry e = rows.get(i);

                                labels[i] =
                                    e.anchor.label() +
                                    " - " + e.anchor.edition +
                                    (e.bookmark ? " | Bookmark" : "") +
                                    (e.note != null ? " | Note" : "");
                            }

                            AlertDialog dialog =
                                new AlertDialog.Builder(activity)
                                    .setTitle("Bookmarks and notes")
                                    .setItems(
                                        labels,
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(
                                                    DialogInterface d, int i) {
                                                loadEditor(
                                                    rows.get(i).anchor, true
                                                );
                                            }
                                        }
                                    )
                                    .setNegativeButton("Close", null)
                                    .create();

                            dialog.show();
                            secure(dialog);
                        }
                    });
                } catch (RuntimeException ex) {
                    ui(new Runnable() {
                        @Override
                        public void run() {
                            message("Saved entries could not be loaded.");
                        }
                    });
                }
            }
        });
    }
}