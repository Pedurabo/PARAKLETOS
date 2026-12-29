package ug.co.parakletos.reader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;

import ug.co.parakletos.scripture.ScriptureCorpus.Manifest;
import ug.co.parakletos.scripture.ScriptureCorpus.Reference;
import ug.co.parakletos.storage.ScriptureStore;

final class SearchPanel {
    interface Navigation {
        void open(String book, int chapter);
    }

    private final Activity activity;
    private final ExecutorService worker;
    private final ScriptureStore store;
    private final Manifest edition;
    private final Navigation navigation;

    SearchPanel(
            Activity a,
            ExecutorService w,
            ScriptureStore s,
            Manifest e,
            Navigation n) {
        activity = a;
        worker = w;
        store = s;
        edition = e;
        navigation = n;
    }

    private boolean active() {
        return !activity.isFinishing() &&
            !activity.isDestroyed();
    }

    private void message(String message) {
        if (active()) {
            Toast.makeText(
                activity, message, Toast.LENGTH_LONG
            ).show();
        }
    }

    void open() {
        if (store == null || edition == null) {
            message("Wait for the Bible to finish loading.");
            return;
        }

        final EditText query = new EditText(activity);

        query.setHint("Search Scripture words or phrases");
        query.setSingleLine(true);
        query.setFilters(new InputFilter[] {
            new InputFilter.LengthFilter(
                OfflineSearch.MAX_QUERY
            )
        });

        final AlertDialog dialog =
            new AlertDialog.Builder(activity)
                .setTitle("Search Bible")
                .setMessage(
                    "World English Bible Updated | Offline search"
                )
                .setView(query)
                .setPositiveButton("Search", null)
                .setNegativeButton("Cancel", null)
                .create();

        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String text = query.getText().toString();

                    if (OfflineSearch.normalize(text).isEmpty()) {
                        query.setError("Enter a word or phrase");
                        return;
                    }

                    dialog.dismiss();
                    search(text);
                }
            });
    }

    private void search(final String query) {
        final AlertDialog progress =
            new AlertDialog.Builder(activity)
                .setTitle("Searching Scripture")
                .setMessage("Searching the verified local Bible.")
                .setNegativeButton("Cancel", null)
                .create();

        progress.show();

        final java.util.concurrent.atomic.AtomicBoolean cancelled =
            new java.util.concurrent.atomic.AtomicBoolean(false);

        progress.setOnCancelListener(
            new DialogInterface.OnCancelListener() {
                @Override
                public void onCancel(DialogInterface dialog) {
                    cancelled.set(true);
                }
            }
        );

        progress.getButton(AlertDialog.BUTTON_NEGATIVE)
            .setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    cancelled.set(true);
                    progress.dismiss();
                }
            });

        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (cancelled.get()) {
                        return;
                    }

                    final OfflineSearch.Results results =
                        PersistentSearch.run(
                            activity.getApplicationContext(),
                            store,
                            edition,
                            query
                        );

                    if (cancelled.get()) {
                        return;
                    }

                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (active() && !cancelled.get()) {
                                progress.dismiss();
                                show(results);
                            }
                        }
                    });

                } catch (Exception ex) {
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (active() && !cancelled.get()) {
                                progress.dismiss();
                                message(
                                    "Search unavailable. Try again after Bible initialization."
                                );
                            }
                        }
                    });
                }
            }
        });
    }

    private void show(final OfflineSearch.Results results) {
        if (results.hits.isEmpty()) {
            new AlertDialog.Builder(activity)
                .setTitle("No matching verses")
                .setMessage(
                    "Try different words or a shorter phrase."
                )
                .setPositiveButton(
                    "Search again",
                    new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(
                                DialogInterface d, int which) {
                            open();
                        }
                    }
                )
                .setNegativeButton("Close", null)
                .show();

            return;
        }

        String[] labels = new String[results.hits.size()];

        for (int i = 0; i < labels.length; i++) {
            OfflineSearch.Record record =
                results.hits.get(i).record;

            Reference r = record.reference;

            labels[i] =
                r.bookId + " " + r.chapter + ":" + r.verse +
                "\n" + record.text;
        }

        new AlertDialog.Builder(activity)
            .setTitle(
                results.total + " matching verses | Showing " +
                results.hits.size()
            )
            .setItems(
                labels,
                new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(
                            DialogInterface d, int which) {

                        Reference r = results.hits.get(which)
                            .record.reference;

                        navigation.open(r.bookId, r.chapter);
                    }
                }
            )
            .setPositiveButton(
                "Search again",
                new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(
                            DialogInterface d, int which) {
                        open();
                    }
                }
            )
            .setNegativeButton("Close", null)
            .show();
    }
}