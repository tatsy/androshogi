package org.androshogi.ui.main;

import android.content.Intent;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.androshogi.R;
import org.androshogi.game.GameRecord;
import org.androshogi.opening.Book;
import org.androshogi.ui.settings.SettingsActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class BookDialog {
    private final MainActivity activity;
    private final MainViewModel model;
    private int request;

    BookDialog(MainActivity activity, MainViewModel model) {
        this.activity = activity;
        this.model = model;
    }

    private boolean alive() { return !activity.isFinishing() && !activity.isDestroyed(); }

    private void toast(String msg) {
        activity.runOnUiThread(() -> {
            if (alive()) Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
        });
    }

    private void showMissingBook() {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.book_missing_title)
                .setMessage(R.string.book_missing_message)
                .setPositiveButton(R.string.book_open_settings, (d, i) ->
                        activity.startActivity(new Intent(activity, SettingsActivity.class)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    void open(boolean flipped) {
        int token = ++request;
        GameRecord source = model.game.record();
        GameRecord copy = new GameRecord(source);
        Book.IO.execute(() -> {
            long start = android.os.SystemClock.elapsedRealtime();
            try (Book book = new Book(activity)) {
                Book.Result result = book.hasEntries() ? book.lookup(copy) : null;
                android.util.Log.i("Book", "lookup ms=" + (android.os.SystemClock.elapsedRealtime() - start)
                        + " heap=" + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()));
                activity.runOnUiThread(() -> {
                    if (!alive() || token != request || model.game.record() != source
                            || source.currentNodeId() != copy.currentNodeId()) return;
                    if (result == null) showMissingBook();
                    else display(source, copy, result, flipped);
                });
            } catch (Exception e) { toast("定跡を読み込めませんでした"); }
        });
    }

    private void display(GameRecord source, GameRecord copy, Book.Result result, boolean flipped) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(panel);
        int pad = (int)(14 * activity.getResources().getDisplayMetrics().density);
        panel.setPadding(pad, 0, pad, pad);
        TextView summary = new TextView(activity);
        summary.setText(result.summary);
        panel.addView(summary);
        BoardView preview = new BoardView(activity);
        preview.setRecord(copy);
        preview.setInputLocked(true);
        if (flipped) preview.flipUpsideDown();
        preview.showCandidates(result.arrows);
        panel.addView(preview);
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.book_dialog_title)
                .setView(scroll).setNegativeButton("閉じる", null).create();
        for (int i = 0; i < result.labels.size(); i++) {
            Button choice = new Button(activity);
            choice.setText(result.labels.get(i));
            int selected = i;
            choice.setOnClickListener(v -> {
                dialog.dismiss();
                if (model.game.record() != source || source.currentNodeId() != copy.currentNodeId()
                        || !copy.startSfen().equals(model.game.record().startSfen())) return;
                List<List<String>> lines = new ArrayList<>(result.lines);
                Collections.swap(lines, selected, 0);
                activity.openVariation(lines);
            });
            panel.addView(choice);
        }
        dialog.setOnDismissListener(d -> preview.release());
        dialog.show();
    }
}
