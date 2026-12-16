package org.androshogi.ui.main;

import android.content.Context;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.androshogi.R;
import org.androshogi.engine.EngineInfo;
import org.androshogi.engine.EngineSession;
import org.androshogi.game.GameRecord;
import org.androshogi.settings.AppSettings;
import org.androshogi.shogi.Board;
import org.androshogi.shogi.Move;
import org.androshogi.shogi.Position;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Owns a temporary board. No autosave, no persistent ID, one shared engine. */
final class VariationDialog {
    private final Context context;
    private final String start;
    private final BoardView board;
    private final TextView status;
    private final EngineView reading;
    private final EngineSession engine;
    private final AlertDialog dialog;
    private final Button play;
    private final Button search;
    private boolean playing;
    private boolean searching;
    private boolean closed;
    private int generation;
    private List<List<String>> lines;
    private final Runnable tick = this::advance;

    VariationDialog(Context context, String start, boolean flipped, EngineSession engine,
                    List<List<String>> lines, Consumer<List<Integer>> commit, Runnable dismissed) {
        this.context = context;
        this.start = start;
        this.lines = lines;
        this.engine = engine;
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(panel);
        int pad = (int)(10 * context.getResources().getDisplayMetrics().density);
        panel.setPadding(pad, 0, pad, pad);
        status = new TextView(context);
        panel.addView(status);
        board = new BoardView(context);
        if (flipped) board.flipUpsideDown();
        panel.addView(board);
        LinearLayout bar = new LinearLayout(context);
        panel.addView(bar);
        add(bar, "リセット", () -> load(java.util.Collections.emptyList()));
        add(bar, "戻る", () -> { pause(); board.backwardBoard(); });
        add(bar, "進む", () -> { pause(); board.forwardBoard(); });
        play = add(bar, "再生", () -> {
            if (playing) pause();
            else {
                if (board.getRecord().isAtEnd()) board.setStartBoard();
                playing = true;
                playLabel();
                advance();
            }
        });
        LinearLayout tools = new LinearLayout(context);
        panel.addView(tools);
        add(tools, "候補切替", this::choose);
        search = add(tools, "検討", this::search);
        reading = new EngineView(context);
        reading.setScoreFromBlack(AppSettings.scoreFromBlack(context));
        panel.addView(reading);
        dialog = new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Androshogi_AlertDialog)
                .setTitle("継ぎ盤").setView(scroll)
                .setPositiveButton("分岐に追加", (d,w) -> {
                    GameRecord temp = board.getRecord();
                    commit.accept(new ArrayList<>(temp.moves().subList(0, temp.currentPly())));
                })
                .setNegativeButton("閉じる", null).create();
        dialog.setOnDismissListener(d -> {
            closed = true;
            pause();
            cancelSearch();
            board.release();
            dismissed.run();
        });
        board.setOnPositionChangedListener(new BoardView.OnPositionChangedListener() {
            @Override public void onRecordChanged() { pause(); }
            @Override public void onPositionChanged() {
                cancelSearch();
                reading.setText("");
                GameRecord r = board.getRecord();
                status.setText(r.currentPly() + " / " + r.length() + " 手　"
                        + (r.isAtStart() ? "開始局面" : new Move(r.lastMove()).toString()));
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!r.isAtStart());
            }
        });
    }

    void show(int selected) {
        dialog.show();
        load(lines.isEmpty() ? java.util.Collections.emptyList() : lines.get(Math.max(0, selected)));
        if (selected >= 0 && !board.getRecord().isAtEnd()) board.forwardBoard();
    }

    void close() { dialog.dismiss(); }

    private void load(List<String> pv) {
        pause();
        GameRecord temp = new GameRecord(start, "", "");
        for (int move : Position.line(start, pv)) temp.playVariation(move);
        temp.seekStart();
        board.setRecord(temp);
    }

    private void choose() {
        pause();
        if (lines.isEmpty()) {
            Toast.makeText(context, "開始局面の候補がありません", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] titles = new String[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            List<Integer> moves = Position.line(start, lines.get(i));
            StringBuilder text = new StringBuilder();
            for (int j = 0; j < Math.min(5, moves.size()); j++) text.append(new Move(moves.get(j))).append(" ");
            titles[i] = text.toString();
        }
        new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Androshogi_AlertDialog)
                .setTitle("開始局面の候補")
                .setItems(titles, (d,i) -> load(lines.get(i))).show();
    }

    private Button add(LinearLayout bar, String label, Runnable action) {
        Button button = new Button(context);
        button.setText(label);
        button.setPadding(0, 0, 0, 0);
        button.setOnClickListener(v -> action.run());
        bar.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        return button;
    }

    private void playLabel() {
        play.setText(playing ? "停止" : "再生");
        board.setInputLocked(playing);
    }

    private void pause() {
        playing = false;
        board.removeCallbacks(tick);
        playLabel();
    }

    private void advance() {
        if (closed || !playing) return;
        if (!board.getRecord().isAtEnd()) board.forwardBoard();
        if (board.getRecord().isAtEnd()) pause();
        else board.postDelayed(tick, 950);
    }

    private void cancelSearch() {
        generation++;
        if (searching) engine.stopSearch();
        searching = false;
        search.setText("検討");
    }

    private void search() {
        pause();
        if (searching) { cancelSearch(); return; }
        int token = ++generation;
        String sfen = board.getSFEN();
        searching = engine.startSearch(sfen, AppSettings.thinkTimeMs(context), result -> {
            if (closed || token != generation) return;
            searching = false;
            search.setText("検討");
            if (result != null && result.completedNormally() && sfen.equals(result.sfen)) {
                update(result.infos);
                if (board.getRecord().isAtStart()) {
                    lines = new ArrayList<>();
                    for (EngineInfo info : result.infos) if (info.hasPv()) lines.add(info.pv());
                }
            }
        });
        if (searching) search.setText("停止");
        else Toast.makeText(context, "エンジンの準備と評価関数を確認してください", Toast.LENGTH_SHORT).show();
    }

    void update(List<EngineInfo> infos) {
        if (closed) return;
        Board position = new Board(board.getSFEN());
        try {
            board.onEngineUpdated(position, infos);
            reading.setPreviousMove(board.getRecord().lastMove());
            reading.onEngineUpdated(position, infos);
        } finally {
            position.cleanup();
        }
    }

    void onInfo(Board position, List<EngineInfo> infos) {
        if (!closed && searching && position.getSFEN().equals(board.getSFEN())) update(infos);
    }
}
