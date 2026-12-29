package ug.co.parakletos.reader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

final class ReaderDisplay {

    static final String PREFS_NAME =
        "reader-display-settings";

    static final int[] SIZES = {
        0, 16, 18, 20, 24, 28, 32
    };

    static final class Settings {
        final int fontSp;
        final boolean highContrast;

        Settings(int font, boolean contrast) {
            fontSp = font;
            highContrast = contrast;
        }
    }

    static boolean validSize(int size) {
        for (int accepted : SIZES) {
            if (accepted == size) {
                return true;
            }
        }
        return false;
    }

    static Settings read(SharedPreferences preferences) {
        int size = 0;
        boolean highContrast = false;

        try {
            int stored = preferences.getInt(
                "font_sp", 0
            );

            size = validSize(stored) ? stored : 0;

        } catch (ClassCastException ignored) {
            size = 0;
        }

        try {
            highContrast = preferences.getBoolean(
                "high_contrast", false
            );
        } catch (ClassCastException ignored) {
            highContrast = false;
        }

        return new Settings(size, highContrast);
    }

    static boolean save(
            SharedPreferences preferences,
            int size,
            boolean contrast,
            boolean synchronous) {

        if (!validSize(size)) {
            throw new IllegalArgumentException(
                "Unsupported reading font size"
            );
        }

        SharedPreferences.Editor editor =
            preferences.edit()
                .putInt("font_sp", size)
                .putBoolean("high_contrast", contrast);

        if (synchronous) {
            return editor.commit();
        }

        editor.apply();
        return true;
    }

    private final Activity activity;
    private final TextView body;
    private final SharedPreferences preferences;

    private final float originalTextSize;
    private final ColorStateList originalTextColor;
    private final Drawable originalBackground;

    private ReaderDisplay(
            Activity a,
            TextView content) {

        activity = a;
        body = content;

        preferences = activity.getSharedPreferences(
            PREFS_NAME, 0
        );

        originalTextSize = body.getTextSize();
        originalTextColor = body.getTextColors();
        originalBackground = body.getBackground();
    }

    private int dp(float value) {
        return (int)(
            value * activity.getResources()
                .getDisplayMetrics().density + 0.5f
        );
    }

    private void apply(Settings settings) {
        if (settings.fontSp == 0) {
            body.setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                originalTextSize
            );
        } else {
            body.setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                settings.fontSp
            );
        }

        if (settings.highContrast) {
            body.setTextColor(Color.BLACK);
            body.setBackgroundColor(Color.WHITE);
        } else {
            if (preferences.getBoolean("night",false)) {
                body.setTextColor(Color.rgb(250,247,237));
                body.setBackgroundColor(Color.rgb(16,31,54));
                return;
            }
            body.setTextColor(originalTextColor);
            body.setBackground(originalBackground);
        }
    }

    private void showSettings() {
        Settings current = read(preferences);

        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);

        int padding = dp(16);

        layout.setPadding(
            padding, padding, padding, padding
        );

        TextView label = new TextView(activity);

        label.setText("Scripture font size");
        label.setTextSize(16);

        final Spinner sizes = new Spinner(activity);

        sizes.setMinimumHeight(dp(48));

        String[] descriptions = {
            "Original reading size",
            "16 sp",
            "18 sp",
            "20 sp",
            "24 sp",
            "28 sp",
            "32 sp"
        };

        ArrayAdapter<String> adapter =
            new ArrayAdapter<String>(
                activity,
                android.R.layout.simple_spinner_item,
                descriptions
            );

        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );

        sizes.setAdapter(adapter);

        if (Build.VERSION.SDK_INT >= 17) {
            sizes.setId(View.generateViewId());
            label.setLabelFor(sizes.getId());
        }

        for (int i = 0; i < SIZES.length; i++) {
            if (SIZES[i] == current.fontSp) {
                sizes.setSelection(i);
                break;
            }
        }

        final CheckBox contrast =
            new CheckBox(activity);

        contrast.setText(
            "High-contrast Scripture text"
        );

        contrast.setChecked(
            current.highContrast
        );

        contrast.setMinHeight(dp(48));

        layout.addView(label);
        layout.addView(sizes);
        layout.addView(contrast);
        final CheckBox night = new CheckBox(activity);
        night.setText("Night mode for Scripture");
        night.setMinHeight(dp(48));
        night.setChecked(preferences.getBoolean("night",false));
        night.setEnabled(!contrast.isChecked());
        contrast.setOnCheckedChangeListener((button, checked) -> night.setEnabled(!checked));
        layout.addView(night);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(layout);

        new AlertDialog.Builder(activity)
            .setTitle("Reading settings")
            .setView(scroll)
            .setPositiveButton(
                "Apply",
                new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(
                            DialogInterface dialog,
                            int which) {

                        int selected =
                            sizes.getSelectedItemPosition();

                        if (selected < 0 ||
                                selected >= SIZES.length) {
                            return;
                        }

                        preferences.edit().putBoolean("night",night.isChecked()).apply();
                        save(
                            preferences,
                            SIZES[selected],
                            contrast.isChecked(),
                            false
                        );

                        apply(read(preferences));
                    }
                }
            )
            .setNeutralButton(
                "Restore defaults",
                new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(
                            DialogInterface dialog,
                            int which) {

                        preferences.edit().remove("night").apply();
                        save(
                            preferences, 0, false, false
                        );

                        apply(read(preferences));
                    }
                }
            )
            .setNegativeButton("Cancel", null)
            .show();
    }

    private static void improveButtons(
            View view,
            int minimum) {

        if (view instanceof Button) {
            Button button = (Button)view;

            button.setMinHeight(
                Math.max(button.getMinHeight(), minimum)
            );

            button.setMinimumHeight(minimum);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;

            for (int i = 0; i < group.getChildCount(); i++) {
                improveButtons(
                    group.getChildAt(i), minimum
                );
            }
        }
    }

    static void attach(
            Activity activity,
            LinearLayout container,
            TextView body,
            TextView heading) {

        if (body == null) {
            throw new IllegalStateException(
                "Reader Scripture view unavailable"
            );
        }

        final ReaderDisplay display =
            new ReaderDisplay(activity, body);

        if (heading != null &&
                Build.VERSION.SDK_INT >= 28) {

            heading.setAccessibilityHeading(true);
        }

        int minimum = display.dp(48);

        improveButtons(container, minimum);

        Button settings = new Button(activity);

        settings.setText("Reading settings");
        settings.setMinHeight(minimum);
        settings.setMinimumHeight(minimum);

        settings.setOnClickListener(
            new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    display.showSettings();
                }
            }
        );

        // Preserve the accepted content view and its weight.
        // Insert the settings action above the reading content.

        container.addView(
            settings,
            Math.max(0, container.getChildCount() - 1),
            new LinearLayout.LayoutParams(-1, -2)
        );

        display.apply(
            read(display.preferences)
        );
    }
}