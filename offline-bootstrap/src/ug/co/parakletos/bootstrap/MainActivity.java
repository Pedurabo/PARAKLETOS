package ug.co.parakletos.bootstrap;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {

    private String route = ReaderState.LIBRARY;
    private TextView body;
    private Button library;
    private Button study;

    private int dp(int value) {
        return Math.round(
            value * getResources().getDisplayMetrics().density
        );
    }

    @Override
    public void onCreate(Bundle savedState) {
        super.onCreate(savedState);

        if (savedState != null) {
            route = ReaderState.restore(
                savedState.getString("route")
            );
        }

        getWindow().setStatusBarColor(Color.rgb(20,36,61));
        getWindow().setNavigationBarColor(Color.rgb(20,36,61));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(24), dp(24), dp(24));
        root.setBackgroundColor(Color.rgb(250,248,243));

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(28);
        title.setTextColor(Color.rgb(20,36,61));
        title.setGravity(Gravity.START);

        if (android.os.Build.VERSION.SDK_INT >= 28) {
            title.setAccessibilityHeading(true);
        }

        root.addView(title);

        library = new Button(this);
        library.setText(R.string.library);
        library.setMinHeight(dp(48));
        library.setOnClickListener(
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(ReaderState.LIBRARY);
                }
            }
        );

        study = new Button(this);
        study.setText(R.string.study);
        study.setMinHeight(dp(48));
        study.setOnClickListener(
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(ReaderState.STUDY);
                }
            }
        );

        root.addView(library);
        root.addView(study);

        body = new TextView(this);
        body.setTextSize(18);
        body.setTextColor(Color.rgb(20,36,61));
        body.setPadding(0, dp(24), 0, 0);

        root.addView(body);
        scroll.addView(root);

        setContentView(scroll);
        open(route);
    }

    private void open(String destination) {
        route = ReaderState.restore(destination);

        boolean studySelected =
            ReaderState.STUDY.equals(route);

        library.setSelected(!studySelected);
        study.setSelected(studySelected);

        body.setText(studySelected
            ? R.string.study_empty
            : R.string.library_empty);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString("route", route);
        super.onSaveInstanceState(outState);
    }
}