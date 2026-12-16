package org.androshogi.ui.main;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import org.androshogi.R;
import org.androshogi.game.PositionAnalysis;
import org.androshogi.shogi.Move;
import org.androshogi.shogi.Position;

import java.util.Collections;
import java.util.List;

final class MistakeListAdapter extends ArrayAdapter<MistakeListAdapter.Entry> {
    record Entry(int ply, boolean blunder, String played, String best) {}

    private int blunders;

    MistakeListAdapter(Context context) {
        super(context, R.layout.mistake_row);
    }

    void addMove(int ply, int severity, String played, PositionAnalysis before) {
        String usi = before.bestMoveUsi();
        List<Integer> line = usi == null ? Collections.emptyList()
                : Position.line(before.sfen(), Collections.singletonList(usi));
        String player = PositionAnalysis.isWhiteToMove(before.sfen()) ? "☖" : "☗";
        String best = line.isEmpty() ? "" : "最善手　" + player + new Move(line.get(0));
        if (severity == 2) blunders++;
        add(new Entry(ply, severity == 2, ply + "手目 " + played, best));
    }

    View header() {
        View header = LayoutInflater.from(getContext()).inflate(R.layout.mistake_header, null);
        TextView red = header.findViewById(R.id.blunder_count);
        TextView yellow = header.findViewById(R.id.inaccuracy_count);
        red.setText("悪手 " + blunders + "件");
        yellow.setText("疑問手 " + (getCount() - blunders) + "件");
        return header;
    }

    @Override public View getView(int position, View row, ViewGroup parent) {
        if (row == null) {
            row = LayoutInflater.from(getContext()).inflate(R.layout.mistake_row, parent, false);
        }
        Entry entry = getItem(position);
        TextView played = row.findViewById(R.id.mistake_move);
        TextView label = row.findViewById(R.id.mistake_label);
        TextView best = row.findViewById(R.id.mistake_best);
        played.setText(entry.played());
        played.setCompoundDrawableTintList(ColorStateList.valueOf(getContext().getColor(
                entry.blunder() ? R.color.blunder_marker : R.color.inaccuracy_marker)));
        label.setText(entry.blunder() ? "悪手" : "疑問手");
        label.setTextColor(getContext().getColor(
                entry.blunder() ? R.color.blunder_label : R.color.inaccuracy_label));
        best.setText(entry.best());
        best.setVisibility(entry.best().isEmpty() ? View.GONE : View.VISIBLE);
        return row;
    }
}
