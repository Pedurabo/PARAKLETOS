package ug.co.parakletos.reader;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.util.UUID;

public final class ReaderDisplayProbe extends Instrumentation {

    private int passed;

    private final StringBuilder log =
        new StringBuilder();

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

        log.append("PASS: ")
           .append(label)
           .append("\n");
    }

    @Override
    public void onStart() {
        Context context = getTargetContext();

        String fixture =
            "reader-display-probe-" +
            UUID.randomUUID().toString();

        Bundle output = new Bundle();

        boolean success = false;
        boolean removed = false;

        try {
            SharedPreferences preferences =
                context.getSharedPreferences(fixture, 0);

            ReaderDisplay.Settings defaults =
                ReaderDisplay.read(preferences);

            check(defaults.fontSp == 0,
                "Original reader font preserved by default");

            check(!defaults.highContrast,
                "Original colors preserved by default");

            check(
                ReaderDisplay.save(
                    preferences, 24, true, true
                ),
                "Display preferences committed"
            );

            ReaderDisplay.Settings selected =
                ReaderDisplay.read(preferences);

            check(selected.fontSp == 24,
                "Selected scalable font size retained");

            check(selected.highContrast,
                "High-contrast preference retained");

            boolean rejected = false;

            try {
                ReaderDisplay.save(
                    preferences, 1000, false, true
                );
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }

            check(
                rejected &&
                    ReaderDisplay.read(preferences)
                        .fontSp == 24,
                "Invalid size rejected without overwriting settings"
            );

            preferences.edit()
                .putInt("font_sp", -1)
                .putString("high_contrast", "invalid")
                .commit();

            ReaderDisplay.Settings recovered =
                ReaderDisplay.read(preferences);

            check(
                recovered.fontSp == 0 &&
                    !recovered.highContrast,
                "Invalid stored preferences safely defaulted"
            );

            ReaderDisplay.save(
                preferences, 0, false, true
            );

            ReaderDisplay.Settings reset =
                ReaderDisplay.read(
                    context.getSharedPreferences(
                        fixture, 0
                    )
                );

            check(
                reset.fontSp == 0 &&
                    !reset.highContrast,
                "Explicit default restoration retained"
            );

            success = true;

        } catch (Throwable error) {
            log.append("FAIL: ")
               .append(error.getClass().getSimpleName())
               .append("\n");

            if (error instanceof AssertionError) {
                log.append(error.getMessage()).append("\n");
            }

        } finally {
            removed = context.deleteSharedPreferences(
                fixture
            );

            output.putInt("passed", passed);

            output.putString(
                "stream", log.toString()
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