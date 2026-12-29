package ug.co.parakletos.reader;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import java.util.UUID;

public final class AnnotationProbe extends Instrumentation {
    private int passed = 0;
    private final StringBuilder log = new StringBuilder();

    private void check(boolean condition, String label) {
        if (!condition) {
            throw new AssertionError(label);
        }

        passed++;
        log.append("PASS: ").append(label).append("\n");
    }

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        Context context = getTargetContext();

        String name = "annotation-test-" +
            UUID.randomUUID().toString() + ".db";

        AnnotationDb db = null;
        boolean success = false;

        try {
            db = new AnnotationDb(context, name);

            AnnotationDb.Anchor a =
                new AnnotationDb.Anchor(
                    "fixture", "revision-1", "JHN", 3, 16
                );

            AnnotationDb.Anchor b =
                new AnnotationDb.Anchor(
                    "fixture", "revision-2", "JHN", 3, 16
                );

            check(
                db.saved().isEmpty(),
                "New annotation database empty"
            );

            AnnotationDb.Entry first =
                db.save(a, 0, true, "Fixture note");

            check(
                first.version == 1 && db.get(a).bookmark,
                "Bookmark persisted"
            );

            check(
                "Fixture note".equals(db.get(a).note),
                "Note persisted exactly"
            );

            check(
                db.get(b).version == 0,
                "Edition revision isolation"
            );

            AnnotationDb.Entry edited =
                db.save(a, 1, true, "Updated fixture \u03A0");

            check(
                edited.version == 2 &&
                "Updated fixture \u03A0".equals(db.get(a).note),
                "Unicode note editing"
            );

            boolean conflict = false;

            try {
                db.save(a, 1, false, "Stale edit");
            } catch (IllegalStateException expected) {
                conflict = true;
            }

            check(conflict, "Stale edit rejected");

            check(
                db.get(a).bookmark && db.get(a).version == 2,
                "Rejected edit preserved existing entry"
            );

            boolean tooLong = false;

            try {
                db.save(a, 2, true, new String(new char[2001]));
            } catch (IllegalArgumentException expected) {
                tooLong = true;
            }

            check(tooLong, "Oversized note rejected");

            check(
                db.saved().size() == 1,
                "Bookmark and note share one stable anchor"
            );

            db.close();
            db = new AnnotationDb(context, name);

            check(
                db.get(a).version == 2 &&
                "Updated fixture \u03A0".equals(db.get(a).note),
                "Database reopen preserves exact note"
            );

            db.save(a, 2, true, null);

            check(
                db.get(a).note == null && db.get(a).bookmark,
                "Note removal preserves bookmark"
            );

            db.save(a, 3, false, null);

            check(
                db.saved().isEmpty() && db.get(a).version == 4,
                "Bookmark removed without version reset"
            );

            success = true;
        } catch (Throwable error) {
            log.append("FAIL: ")
               .append(error.getClass().getSimpleName())
               .append("\n");
        } finally {
            if (db != null) {
                db.close();
            }

            boolean removed = context.deleteDatabase(name);

            result.putInt("passed", passed);
            result.putString("stream", log.toString());
            result.putString(
                "fixture_removed",
                removed ? "true" : "false"
            );

            finish(
                success && removed
                    ? Activity.RESULT_OK
                    : Activity.RESULT_CANCELED,
                result
            );
        }
    }
}