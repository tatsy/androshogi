package org.androshogi.ui.main;

import android.net.Uri;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.androshogi.game.GameRecord;
import org.androshogi.opening.Book;
import org.androshogi.shogi.Move;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class BookDialog {
    private final MainActivity activity;
    private final MainViewModel model;
    private final ActivityResultLauncher<String[]> picker;
    private boolean flipped;
    private int request;

    BookDialog(MainActivity activity, MainViewModel model) {
        this.activity = activity;
        this.model = model;
        picker = activity.registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::replace);
    }

    private boolean alive() { return !activity.isFinishing() && !activity.isDestroyed(); }

    private void toast(String msg) {
        activity.runOnUiThread(() -> {
            if (alive()) Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
        });
    }

    void open(boolean flipped) {
        this.flipped = flipped;
        GameRecord record = model.game.record();
        String[] options = {"現在局面の定跡", "個人定跡・保存済みの採用手", "棋譜の次の手を個人定跡に登録",
                "定跡ファイルを取り込む"};
        new MaterialAlertDialogBuilder(activity).setTitle("戦型・定跡")
                .setItems(options, (d,i) -> {
                    if (record != model.game.record()) return;
                    if (i < 2) lookup(i == 1);
                    else if (i == 2) register(record);
                    else new MaterialAlertDialogBuilder(activity).setTitle("定跡の入れ替え")
                            .setMessage("やねうら王のテキスト定跡（.db）を選んでください。個人定跡は保持します。")
                            .setPositiveButton("選択", (a,b) -> picker.launch(new String[]{"*/*"}))
                            .setNegativeButton(android.R.string.cancel, null).show();
                }).show();
    }

    private void register(GameRecord r) {
        if (r.isAtEnd()) { toast("登録したい手の直前に移動してください"); return; }
        String sfen = ((BoardView)activity.findViewById(org.androshogi.R.id.board_view)).getSFEN();
        int next = r.nextMove();
        EditText note = new EditText(activity);
        note.setHint("メモ（任意）");
        new MaterialAlertDialogBuilder(activity).setTitle(new Move(next) + "を登録・更新")
                .setView(note).setPositiveButton("保存", (d,i) -> {
                    String text = note.getText().toString();
                    model.io.execute(() -> {
                        try (Book book = new Book(activity)) {
                            book.register(sfen, Move.toUSI(next), text);
                            toast("個人定跡に登録しました");
                        } catch (Exception e) { toast("保存できませんでした"); }
                    });
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void replace(Uri uri) {
        if (uri == null) return;
        toast("定跡を取り込んでいます");
        model.io.execute(() -> {
            long start = android.os.SystemClock.elapsedRealtime();
            try (Book book = new Book(activity)) {
                int count = book.replace(activity.getContentResolver().openInputStream(uri));
                toast(count + "手を取り込みました");
                android.util.Log.i("Book", "import ms=" + (android.os.SystemClock.elapsedRealtime() - start));
                activity.runOnUiThread(() -> { if (alive()) lookup(false); });
            } catch (Exception e) {
                toast("取り込めませんでした。定跡の形式と空き容量を確認してください。");
            }
        });
    }

    void lookup(boolean personal) {
        int token = ++request;
        GameRecord source = model.game.record();
        GameRecord copy = new GameRecord(source);
        model.io.execute(() -> {
            long start = android.os.SystemClock.elapsedRealtime();
            try (Book book = new Book(activity)) {
                Book.Result result = book.lookup(copy, personal ? model.store : null);
                android.util.Log.i("Book", "lookup ms=" + (android.os.SystemClock.elapsedRealtime() - start)
                        + " heap=" + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()));
                activity.runOnUiThread(() -> {
                    if (alive() && token == request && model.game.record() == source
                            && source.currentNodeId() == copy.currentNodeId()) display(source, copy, result, personal);
                });
            } catch (Exception e) { toast("定跡を読み込めませんでした"); }
        });
    }

    private void display(GameRecord source, GameRecord copy, Book.Result result, boolean personal) {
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
                .setTitle(personal ? "個人定跡" : "定跡（赤い矢印）")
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
