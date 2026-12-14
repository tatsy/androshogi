package org.androshogi.ui.main;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.androshogi.R;

/** Edits KIF game information in side order regardless of the board's orientation. */
final class PlayerNamesDialog {
    interface Callback {
        void onSave(String event, String black, String white, String title, String opening);
    }

    static void show(Context context, org.androshogi.game.GameRecord record,
                     Callback callback) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_player_names, null);
        EditText event = view.findViewById(R.id.event_name);
        EditText black = view.findViewById(R.id.black_player_name);
        EditText white = view.findViewById(R.id.white_player_name);
        EditText title = view.findViewById(R.id.record_title);
        EditText opening = view.findViewById(R.id.opening);
        title.setText(record.title());
        opening.setText(record.opening());
        view.findViewById(R.id.detect_opening).setOnClickListener(v -> {
            org.androshogi.opening.Opening result =
                    org.androshogi.opening.Opening.classify(record, record.length());
            if (!result.label().isEmpty()) opening.setText(result.label());
            android.widget.TextView details = view.findViewById(R.id.opening_result);
            details.setText(result.details() + (result.label().isEmpty() ? "。手動で入力してください。" : ""));
        });
        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.addView(view);
        event.setText(record.eventName());
        black.setText(record.blackName());
        white.setText(record.whiteName());
        new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Androshogi_AlertDialog)
                .setTitle(R.string.edit_player_names)
                .setView(scroll)
                .setPositiveButton(R.string.save_player_names, (dialog, which) -> callback.onSave(
                        normalize(event.getText(), ""),
                        normalize(black.getText(), context.getString(R.string.default_black_name)),
                        normalize(white.getText(), context.getString(R.string.default_white_name)),
                        normalize(title.getText(), ""), normalize(opening.getText(), "")))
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
