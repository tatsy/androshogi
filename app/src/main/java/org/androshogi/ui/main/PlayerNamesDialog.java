package org.androshogi.ui.main;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ScrollView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.androshogi.R;
import org.androshogi.game.GameRecord;
import org.androshogi.opening.Opening;

/** Edits KIF game information in side order regardless of the board's orientation. */
final class PlayerNamesDialog {
    interface Callback {
        void onSave(String event, String black, String white, String opening);
    }

    static void show(Context context, GameRecord record, Callback callback) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        View view = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_player_names, null);
        EditText event = view.findViewById(R.id.event_name);
        EditText black = view.findViewById(R.id.black_player_name);
        EditText white = view.findViewById(R.id.white_player_name);
        EditText opening = view.findViewById(R.id.opening);
        event.setText(record.eventName());
        black.setText(record.blackName());
        white.setText(record.whiteName());
        String label = normalize(record.opening(), "");
        opening.setText(label.isEmpty() ? Opening.classify(record, record.length()).label() : label);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(view);
        builder.setTitle(R.string.edit_player_names)
                .setView(scroll)
                .setPositiveButton(R.string.save_player_names, (dialog, which) -> callback.onSave(
                        normalize(event.getText(), ""),
                        normalize(black.getText(), context.getString(R.string.default_black_name)),
                        normalize(white.getText(), context.getString(R.string.default_white_name)),
                        normalize(opening.getText(), "")))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String normalize(CharSequence input, String fallback) {
        // Pasted line breaks must not create extra KIF header lines.
        String name = input.toString().replace('\r', ' ').replace('\n', ' ');
        int start = 0;
        int end = name.length();
        while (start < end && isSpace(name.charAt(start))) start++;
        while (end > start && isSpace(name.charAt(end - 1))) end--;
        return start == end ? fallback : name.substring(start, end);
    }

    private static boolean isSpace(char ch) {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch);
    }
}
