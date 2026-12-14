package org.androshogi.ui.main;

import org.androshogi.shogi.Board;
import org.androshogi.shogi.Move;
import org.androshogi.shogi.Shogi;
import org.androshogi.R;
import org.androshogi.ui.games.GameListActivity;

import org.androshogi.engine.EngineInfo;
import org.androshogi.engine.AnalysisController;
import org.androshogi.engine.EngineSession;
import org.androshogi.engine.EngineKind;
import org.androshogi.engine.EvaluationFileStore;

import org.androshogi.kifu.KifParser;
import org.androshogi.kifu.KifTextCodec;
import org.androshogi.kifu.KifWriter;
import org.androshogi.kifu.MoveNotation;
import org.androshogi.kifu.SfenParser;

import org.androshogi.settings.AppSettings;
import org.androshogi.ui.settings.SettingsActivity;

import org.androshogi.storage.GameStore;
import org.androshogi.storage.SavedGame;

import org.androshogi.game.GameRecord;
import org.androshogi.game.GameNode;
import org.androshogi.game.GameSession;
import org.androshogi.game.PositionAnalysis;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.MenuCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";

    private BoardView boardView;
    private VariationDialog variation;
    private BookDialog books;
    private TextView blackInfoView;
    private TextView whiteInfoView;
    private TextView blackScoreView;
    private TextView whiteScoreView;
    private TextView currentMoveView;
    /** Evaluation currently shown in the player rows; null when there is none. */
    @Nullable
    private PositionAnalysis shownEvaluation;
    private EngineView engineView;
    private View readingPanel;
    private View readingScroll;
    private View pinReadingButton;
    private View pinnedPanel;
    private TextView pinnedReadingView;
    private View commentPanel;
    private TextView commentView;
    private RecyclerView moveListView;
    private MoveListAdapter moveListAdapter;
    private WinRateGraphView graphView;
    private MaterialButtonToggleGroup infoTabs;
    private MaterialButton hintButton;
    private ClipboardManager clipboard;
    private MoveSoundPlayer moveSoundPlayer;
    private EngineSession engine;
    /** Revision of the evaluation data loaded by this process. */
    private long engineEvaluationRevision;
    /** Architecture loaded by the current process; settings can change while it runs. */
    private EngineKind engineKind;

    /** Non-null while a game analysis is running. */
    @Nullable
    private AnalysisController analysisRun;

    /** The game shown on the board and its persistent identity. */
    private GameSession game;
    @Nullable
    private GameSession.LeafDeletion leafUndo;
    private GameStore gameStore;
    /** Serializes disk access so saves cannot overtake one another. */
    private ExecutorService io;
    private MainViewModel model;
    /** Invalidates a slow load when the user has already chosen or created another game. */
    private long gameLoadGeneration;
    /** Prevents the temporary empty startup board from being saved before loadLast() finishes. */
    private boolean initialGameLoadPending;

    @Nullable
    private String pendingKifExport;
    @Nullable
    private String pendingKifFileName;
    private int pendingKifFormat;

    /** Brings back the choice made on the saved-game list. */
    private final ActivityResultLauncher<Intent> gameListLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent data = result.getData();
                if (result.getResultCode() != RESULT_OK || data == null) {
                    return;
                }
                boolean currentDeleted =
                        data.getBooleanExtra(GameListActivity.EXTRA_CURRENT_DELETED, false);
                if (data.hasExtra(GameListActivity.EXTRA_CURRENT_SAVED)) {
                    game.setSaved(data.getBooleanExtra(GameListActivity.EXTRA_CURRENT_SAVED, false));
                }
                String openId = data.getStringExtra(GameListActivity.EXTRA_OPEN_ID);
                if (openId != null && !openId.equals(game.id())) {
                    // If another game was chosen, open it directly even when the current one was deleted.
                    openSavedGame(openId);
                } else if (currentDeleted) {
                    // The game on the board is gone from disk; replace it with a fresh id so it cannot reappear.
                    startFreshGame(true);
                }
            });

    /** Picks a KIF document from the device without requiring storage permission. */
    private final ActivityResultLauncher<String[]> openKifLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    loadKifFromUri(uri, R.string.kifu_file_read_failed);
                }
            });

    private final ActivityResultLauncher<Uri> kifFolderPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) {
                    pendingKifExport = null;
                    pendingKifFileName = null;
                    return;
                }
                if (!AppSettings.setKifSaveFolder(this, uri)) {
                    Toast.makeText(this, R.string.kifu_folder_failed, Toast.LENGTH_LONG).show();
                }
                launchPendingKifExport();
            });

    private final ActivityResultLauncher<String> createKifLauncher = registerForActivityResult(
            new KifCreateDocument("application/vnd.androshogi.kif"),
            uri -> exportKif(uri, KifTextCodec.SHIFT_JIS));

    private final ActivityResultLauncher<String> createKifuLauncher = registerForActivityResult(
            new KifCreateDocument("application/vnd.androshogi.kifu"),
            uri -> exportKif(uri, StandardCharsets.UTF_8));

    // Inline progress panel for the analysis loop
    private View analysisPanel;
    private ProgressBar analysisProgress;
    private TextView analysisLabel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // Check ABI
        String abi = Build.SUPPORTED_ABIS[0];
        Log.d(TAG, String.format("CPU ABI: %s", abi));

        // Components
        boardView = findViewById(R.id.board_view);
        moveSoundPlayer = new MoveSoundPlayer(this);
        boardView.setOnMovePlayedListener(moveSoundPlayer::play);
        blackInfoView = findViewById(R.id.black_info_view);
        whiteInfoView = findViewById(R.id.white_info_view);
        blackScoreView = findViewById(R.id.black_score_view);
        whiteScoreView = findViewById(R.id.white_score_view);
        currentMoveView = findViewById(R.id.current_move_view);

        // Show an empty board immediately; the previous session is loaded off the UI thread.
        model = new androidx.lifecycle.ViewModelProvider(this).get(MainViewModel.class);
        gameStore = model.store;
        books = new BookDialog(this, model);
        io = model.io;
        initialGameLoadPending = model.restoring;
        game = model.session(newEmptyRecord());

        // Clipboard
        clipboard = (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);

        // Set event listeners
        blackInfoView.setOnClickListener(v -> editGameInformation());
        whiteInfoView.setOnClickListener(v -> editGameInformation());
        Button menuButton = findViewById(R.id.menu_button);
        menuButton.setOnClickListener(this::showPopupMenu);
        Button flipButton = findViewById(R.id.flip_button);
        flipButton.setOnClickListener(v -> flipBoard());

        hintButton = findViewById(R.id.hint_button);
        hintButton.setOnClickListener(this::onHintButtonClicked);

        Button backButton = findViewById(R.id.backward_button);
        backButton.setOnClickListener(v -> {
            if (requireIdleNavigation()) {
                boardView.backwardBoard();
            }
        });
        backButton.setOnLongClickListener(v -> {
            deleteLastMove();
            // Consume even an unavailable deletion so release does not move the cursor.
            return true;
        });
        Button foreButton = findViewById(R.id.forward_button);
        foreButton.setOnClickListener(v -> {
            if (requireIdleNavigation()) {
                GameRecord record = game.record();
                if (record.isAtEnd() && record.node(record.currentNodeId()).childIds().size() > 1) {
                    showBranchDialog();
                } else {
                    boardView.forwardBoard();
                }
            }
        });

        // Analysis progress panel; hidden until a run starts.
        analysisPanel = findViewById(R.id.analysis_panel);
        analysisProgress = findViewById(R.id.analysis_progress);
        analysisLabel = findViewById(R.id.analysis_label);
        findViewById(R.id.analysis_cancel_button).setOnClickListener(v -> {
            if (analysisRun != null) {
                analysisRun.cancel();
            }
        });

        // Whenever the displayed position changes, show what we already know about it.
        boardView.setOnPositionChangedListener(new BoardView.OnPositionChangedListener() {
            @Override
            public void onPositionChanged() {
                MainActivity.this.onPositionChanged();
            }

            @Override
            public void onRecordChanged() {
                discardInvalidLeafUndo();
                // A user edit wins over any game file that is still being loaded.
                invalidatePendingGameLoad();
                moveListAdapter.recordChanged();
                graphView.invalidate();
            }
        });

        engineView = findViewById(R.id.engine_view);
        readingPanel = findViewById(R.id.reading_panel);
        readingScroll = findViewById(R.id.reading_scroll);
        pinReadingButton = findViewById(R.id.pin_reading_button);
        pinnedPanel = findViewById(R.id.pinned_panel);
        pinnedReadingView = findViewById(R.id.pinned_reading_view);
        pinReadingButton.setOnClickListener(v -> pinReading());
        commentPanel = findViewById(R.id.comment_panel);
        commentView = findViewById(R.id.comment_view);
        findViewById(R.id.edit_comment_button).setOnClickListener(v -> editCurrentComment());

        // Move list; tapping a row jumps to that position.
        moveListView = findViewById(R.id.move_list_view);
        moveListView.setLayoutManager(new LinearLayoutManager(this));
        moveListAdapter = new MoveListAdapter(game.analysis(), ply -> {
            if (requireIdleNavigation()) {
                boardView.seekTo(ply);
            }
        });
        moveListView.setAdapter(moveListAdapter);

        // Win-rate graph; tapping the plot jumps to the ply under the finger.
        graphView = findViewById(R.id.win_rate_graph);
        graphView.setOnPlySelectedListener(ply -> {
            if (requireIdleNavigation()) {
                boardView.seekTo(ply);
            }
        });

        infoTabs = findViewById(R.id.info_tabs);
        infoTabs.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                showInfoTab(checkedId);
            }
        });
        showInfoTab(infoTabs.getCheckedButtonId());

        startEngineSession();

        // Shows the record and fires the listener above, which needs the views bound so far.
        showRecord();

        applyDisplaySettings();

        // Restore the previous game first, then handle a KIF that launched the app.
        // On recreation the intent has already been handled.
        if (initialGameLoadPending) loadInitialGame(savedInstanceState == null ? getIntent() : null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        // singleTask: a share while the app is running lands here.
        super.onNewIntent(intent);
        setIntent(intent);
        if (variation != null) variation.close();
        handleIncomingIntent(intent);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // MainActivity keeps the engine and any running analysis across rotation,
        // resizing and night-mode changes. Refresh the size/theme-dependent views.
        boardView.requestLayout();
        boardView.invalidate();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshEngineConfiguration();
        // The settings screen may have changed anything; re-apply it all. Values
        // the engine already holds are dropped by EngineSession, so this is cheap.
        applySettings();
        if (!engine.isSearching()) {
            // Re-render the stored result under the possibly changed score perspective.
            showStoredAnalysis();
        }
    }

    /** Creates one engine process. A closed session is discarded rather than restarted. */
    private void startEngineSession() {
        engineEvaluationRevision = AppSettings.evaluationRevision(this);
        engineKind = AppSettings.engineKind(this);
        String abi = Build.SUPPORTED_ABIS[0];
        final EngineSession session =
                new EngineSession(engineKind.executableName(abi), getApplicationInfo().nativeLibraryDir);
        engine = session;

        session.addEngineUpdateListener((board, infos) -> {
            // A failed session can still have callbacks queued on the main thread.
            if (engine != session) {
                return;
            }
            if (variation != null) {
                variation.onInfo(board, infos);
                return;
            }
            // Only paint updates for the position on screen. A search for a
            // position the user has already left must not draw its arrows here.
            if (!board.getSFEN().equals(boardView.getSFEN())) {
                return;
            }
            boardView.onEngineUpdated(board, infos);
            showEngineReading(board, infos);
            showEvaluation(PositionAnalysis.from(board.getSFEN(), infos, null));
        });

        session.setStateListener(new EngineSession.StateListener() {
            @Override
            public void onEngineReady(String engineName) {
                if (engine != session) {
                    return;
                }
                Log.i(TAG, "エンジン準備完了: " + engineName);
            }

            @Override
            public void onEngineFailed(String message) {
                if (engine != session) {
                    return;
                }
                boolean analyzing = analysisRun != null;
                if (analysisRun != null) {
                    analysisRun.engineFailed();
                }
                if (!analyzing) {
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                }
            }
        });

        applyEngineSettings(session);
        // A NNUE engine without nn.bin fails during isready. Keep the board usable
        // and start the process only after an evaluation file has been provided.
        if (evaluationFile().isFile()) {
            session.start();
        }
    }

    private File evaluationFile() {
        return EvaluationFileStore.file(this, engineKind);
    }

    /** Restart when either the architecture or the installed model changes. */
    private void refreshEngineConfiguration() {
        if (engineKind == AppSettings.engineKind(this)
                && engineEvaluationRevision == AppSettings.evaluationRevision(this)) {
            return;
        }
        if (analysisRun != null) {
            analysisRun.engineFailed();
        }
        if (engine.isSearching()) {
            setHintButtonRunning(false);
        }
        engine.shutdown();
        startEngineSession();
    }

    private void showMissingEvaluationDialog() {
        new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_Androshogi_AlertDialog)
                .setTitle(R.string.engine_eval_missing_title)
                .setMessage(R.string.engine_eval_missing_message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    /** Pushes all current settings into the engine and the views. */
    private void applySettings() {
        applyEngineSettings(engine);
        applyDisplaySettings();
    }

    private void applyEngineSettings(EngineSession session) {
        session.setOption("ConsiderationMode", "true");
        session.setOption("MultiPV", String.valueOf(AppSettings.multiPv(this)));
        session.setOption("Threads", String.valueOf(AppSettings.threads(this)));
        session.setOption("USI_Hash", String.valueOf(AppSettings.hashMb(this)));
        session.setOption("FV_SCALE", String.valueOf(AppSettings.fvScale(this)));
        session.setOption("EvalDir", evaluationFile().getParentFile().getAbsolutePath());
    }

    private void applyDisplaySettings() {
        engineView.setScoreFromBlack(AppSettings.scoreFromBlack(this));

        // The win-rate curve is global to every display; redraw them under the new scale.
        PositionAnalysis.setWinRateScale(AppSettings.winRateScale(this));
        showEvaluation(shownEvaluation);
        moveListAdapter.refreshLabels();
        graphView.invalidate();
    }

    @Override
    protected void onStop() {
        // The activity can be killed without further notice once it is stopped,
        // so this is the last reliable moment to keep what is on screen.
        saveGame();
        super.onStop();
    }

    /** Writes a detached snapshot on the I/O thread. */
    private void saveGame() {
        saveGame(null);
    }

    /**
     * Writes a detached snapshot, then runs {@code onComplete} on the UI thread.
     * The callback is used when a screen must not read the file before this save finishes.
     */
    private void saveGame(@Nullable Runnable onComplete) {
        if (initialGameLoadPending) {
            // loadLast() was queued before this task. For actions such as opening the game
            // list, retry on the UI thread after that queued read has posted its result.
            if (onComplete != null) {
                io.execute(() -> runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        saveGame(onComplete);
                    }
                }));
            }
            return;
        }

        GameRecord current = game.record();
        long version = current.editVersion();
        long node = current.currentNodeId();
        long generation = gameLoadGeneration;
        model.save(success -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || current != game.record()) return;
            if (!success) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle("棋譜を保存できませんでした")
                        .setMessage("空き容量などを確認してください。現在の棋譜は画面に残っています。")
                        .setPositiveButton("再試行", (d, w) -> {
                            if (game.record() == current) saveGame(onComplete);
                        })
                        .setNegativeButton(android.R.string.cancel, null).show();
                return;
            }
            if (onComplete != null && generation == gameLoadGeneration
                    && version == current.editVersion() && node == current.currentNodeId()
                    && requireIdleNavigation()) onComplete.run();
        }));
    }

    /** Loads the previous session without blocking first-frame rendering. */
    private void loadInitialGame(@Nullable Intent initialIntent) {
        final long requestGeneration = gameLoadGeneration;
        io.execute(() -> {
            SavedGame saved = gameStore.loadLast();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || requestGeneration != gameLoadGeneration) {
                    return;
                }
                initialGameLoadPending = model.restoring = false;
                if (saved != null) {
                    applySavedGame(saved);
                }
                if (initialIntent != null) {
                    handleIncomingIntent(initialIntent);
                }
            });
        });
    }

    /** Replaces the in-memory game; all disk access has already happened. */
    private void applySavedGame(SavedGame saved) {
        clearPinnedReading();
        game.load(saved);
        showRecord();
    }

    /** Makes outstanding asynchronous loads stale and lets the current game be saved. */
    private void invalidatePendingGameLoad() {
        gameLoadGeneration++;
        initialGameLoadPending = model.restoring = false;
    }

    @Override
    protected void onDestroy() {
        clearLeafUndo();
        // Leaving the engine process behind would keep several hundred MB of
        // evaluation tables resident, so always quit it.
        if (analysisRun != null) {
            analysisRun.abandon();
            analysisRun = null;
        }
        if (variation != null) variation.close();
        engine.shutdown();
        engine = null;
        moveSoundPlayer.release();

        boardView.release();
        super.onDestroy();
    }

    private void showPopupMenu(View view) {
        PopupMenu popupMenu = new PopupMenu(this, view);
        popupMenu.inflate(R.menu.main_menu);
        GameRecord record = game.record();
        popupMenu.getMenu().findItem(R.id.select_branch).setEnabled(analysisRun == null
                && record.node(record.currentNodeId()).childIds().size() > 1);
        popupMenu.getMenu().findItem(R.id.return_main_line).setEnabled(analysisRun == null
                && !record.isMainLineSelected());
        popupMenu.getMenu().findItem(R.id.delete_last_move).setEnabled(canDeleteLastMove());
        popupMenu.getMenu().findItem(R.id.undo_delete_move).setEnabled(canUndoLastMove());
        popupMenu.getMenu().findItem(R.id.edit_player_names).setEnabled(!initialGameLoadPending);
        MenuCompat.setGroupDividerEnabled(popupMenu.getMenu(), true);
        popupMenu.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.new_game) {
                newGame();
                return true;
            } else if (itemId == R.id.edit_player_names) {
                editGameInformation();
                return true;
            } else if (itemId == R.id.start_board) {
                if (requireIdleNavigation()) {
                    boardView.setStartBoard();
                }
                return true;
            } else if (itemId == R.id.end_board) {
                if (requireIdleNavigation()) {
                    boardView.setEndBoard();
                }
                return true;
            } else if (itemId == R.id.select_branch) {
                showBranchDialog();
                return true;
            } else if (itemId == R.id.return_main_line) {
                if (requireIdleNavigation()) {
                    invalidatePendingGameLoad();
                    game.record().selectMainLine();
                    showRecord();
                }
                return true;
            } else if (itemId == R.id.delete_last_move) {
                deleteLastMove();
                return true;
            } else if (itemId == R.id.undo_delete_move) {
                undoLastMoveDeletion();
                return true;
            } else if (itemId == R.id.copy_sfen) {
                copySfen();
                return true;
            } else if (itemId == R.id.auto_analyze) {
                //　自動検討
                autoAnalysis(view);
                return true;
            } else if (itemId == R.id.game_list) {
                // 保存済みの棋譜を開く／削除する。最新状態を書き終えてから一覧に渡す。
                if (requireIdleNavigation()) {
                    final String currentId = game.id();
                    saveGame(() -> {
                        if (!currentId.equals(game.id())) {
                            return;
                        }
                        Intent intent = new Intent(this, GameListActivity.class);
                        intent.putExtra(GameListActivity.EXTRA_CURRENT_ID, currentId);
                        gameListLauncher.launch(intent);
                    });
                }
                return true;
            } else if (itemId == R.id.open_kifu) {
                if (requireIdleNavigation()) {
                    // Providers use different MIME types for .kif/.kifu files.
                    openKifLauncher.launch(new String[] {"*/*"});
                }
                return true;
            } else if (itemId == R.id.paste_kifu) {
                // クリップボードから棋譜を貼り付け
                pasteFromClipboard();
                return true;
            } else if (itemId == R.id.save_kifu) {
                saveKifFile();
                return true;
            } else if (itemId == R.id.copy_kifu) {
                copyKif();
                return true;
            } else if (itemId == R.id.share_kifu) {
                shareKif();
                return true;
            } else if (itemId == R.id.book) {
                if (requireIdleNavigation() && !initialGameLoadPending) books.open(boardView.isUpsideDown());
                return true;
            } else if (itemId == R.id.variation_board) {
                List<List<String>> lines = new java.util.ArrayList<>();
                PositionAnalysis result = game.analysis().get(game.record().currentPly());
                if (result != null) {
                    for (EngineInfo info : result.infos()) if (info.hasPv()) lines.add(info.pv());
                }
                openVariation(lines);
                return true;
            } else if (itemId == R.id.backup) {
                if (requireIdleNavigation()) chooseArchive();
                return true;
            } else if (itemId == R.id.mistakes) {
                if (requireIdleNavigation()) showMistakes();
                return true;
            } else if (itemId == R.id.action_settings) {
                // 設定ページの表示
                Intent intent = new Intent(this, SettingsActivity.class);
                startActivity(intent);
                return true;
            }
            return false;
        });
        popupMenu.show();
    }

    /** Updates the current game's KIF information, keeping its position and analysis intact. */
    private void editGameInformation() {
        if (initialGameLoadPending) return;
        GameRecord record = game.record();
        PlayerNamesDialog.show(this, record,
                (event, black, white, title, opening) -> {
            if (game.record() != record) return;
            clearLeafUndo();
            record.setGameInformation(event, black, white);
            record.setLabels(title, opening);
            moveListAdapter.refreshLabels();
            refresh();
            saveGame();
        });
    }

    private boolean canDeleteLastMove() {
        return !initialGameLoadPending && analysisRun == null && !engine.isSearching()
                && game.record().canDeleteCurrentLeaf();
    }

    private void clearLeafUndo() {
        leafUndo = null;
    }

    private void discardInvalidLeafUndo() {
        if (!game.canUndoLeafDeletion(leafUndo)) clearLeafUndo();
    }

    private boolean canUndoLastMove() {
        return !initialGameLoadPending && analysisRun == null && !engine.isSearching()
                && game.canUndoLeafDeletion(leafUndo);
    }

    private void deleteLastMove() {
        if (!canDeleteLastMove()) return;
        GameSession.LeafDeletion deletion = game.deleteCurrentLeaf();
        if (deletion == null) return;
        leafUndo = deletion;
        invalidatePendingGameLoad();
        showRecord();
        saveGame();
    }

    private void undoLastMoveDeletion() {
        if (!canUndoLastMove() || !game.undoLeafDeletion(leafUndo)) return;
        clearLeafUndo();
        invalidatePendingGameLoad();
        showRecord();
        saveGame();
    }

    /** Chooses the next move from the currently displayed branch point. */
    private final ActivityResultLauncher<String> backupPicker = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/zip"), uri -> archive(uri, false));
    private final ActivityResultLauncher<String[]> restorePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> archive(uri, true));

    private void chooseArchive() {
        new MaterialAlertDialogBuilder(this).setTitle("バックアップと復元")
                .setMessage("保存済みと履歴、解析結果、設定をまとめます。復元すると設定は置き換わります。同じIDの棋譜は上書きしません。")
                .setPositiveButton("書き出す", (d,w) -> saveGame(() -> backupPicker.launch("AndroShogi.zip")))
                .setNeutralButton("復元する", (d,w) -> saveGame(() -> restorePicker.launch(new String[]{"*/*"})))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void archive(Uri uri, boolean restore) {
        if (uri == null) return;
        Toast.makeText(this, "処理中です", Toast.LENGTH_SHORT).show();
        io.execute(() -> {
            org.androshogi.storage.GameBackup backup = new org.androshogi.storage.GameBackup(this);
            String result;
            try {
                result = restore ? backup.restore(getContentResolver().openInputStream(uri))
                        : backup.write(getContentResolver().openOutputStream(uri, "wt")) + "件を書き出しました";
            } catch (Exception ex) {
                Log.w(TAG, "Archive operation failed", ex);
                result = "処理を完了できませんでした。ファイルと空き容量を確認してください。";
            }
            String message = result;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (restore) { refreshEngineConfiguration(); applySettings(); }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            });
        });
    }

    void openVariation(List<List<String>> lines) {
        if (variation != null || initialGameLoadPending || !requireIdleNavigation()) return;
        if (engine.isSearching()) {
            Toast.makeText(this, R.string.engine_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        GameRecord source = game.record();
        long origin = source.currentNodeId();
        variation = new VariationDialog(this, boardView.getSFEN(), boardView.isUpsideDown(),
                engine, lines, moves -> {
                    if (source != game.record() || source.currentNodeId() != origin || moves.isEmpty()) return;
                    invalidatePendingGameLoad();
                    clearLeafUndo();
                    for (int move : moves) source.playVariation(move);
                    showRecord();
                    saveGame();
                }, () -> variation = null);
        variation.show();
    }

    private void showMistakes() {
        GameRecord record = game.record();
        List<String> labels = new java.util.ArrayList<>();
        List<Integer> plies = new java.util.ArrayList<>();
        for (int ply = 1; ply <= record.length(); ply++) {
            int severity = game.analysis().mistake(ply);
            if (severity == 0) continue;
            PositionAnalysis before = game.analysis().get(ply - 1);
            String best = before.bestMoveUsi();
            List<Integer> line = best == null ? Collections.emptyList()
                    : org.androshogi.shogi.Position.line(before.sfen(), Collections.singletonList(best));
            labels.add(ply + "手目 " + moveListAdapter.describeMove(ply - 1)
                    + (severity == 2 ? "　悪手候補" : "　疑問手候補")
                    + (line.isEmpty() ? "" : "\n最善手候補 " + new Move(line.get(0))));
            plies.add(ply);
        }
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this).setTitle("悪手・疑問手の候補");
        if (labels.isEmpty()) dialog.setMessage("連続して解析した局面で該当する手がありません。");
        else dialog.setItems(labels.toArray(new String[0]), (d,i) -> {
            if (record == game.record()) boardView.seekTo(plies.get(i));
        });
        dialog.setNegativeButton(android.R.string.cancel, null).show();
    }

    private void showBranchDialog() {
        if (!requireIdleNavigation()) return;
        GameRecord record = game.record();
        GameNode parent = record.node(record.currentNodeId());
        List<Long> children = parent.childIds();
        if (children.size() < 2) return;
        String[] labels = new String[children.size()];
        int selected = -1;
        Board board = new Board(boardView.getSFEN());
        try {
            for (int i = 0; i < children.size(); i++) {
                long id = children.get(i);
                labels[i] = (board.turn() == Shogi.BLACK ? "☗" : "☖")
                        + MoveNotation.describe(board, record.node(id).move(), record.lastMove());
                if (Long.valueOf(id).equals(parent.mainChildId())) {
                    labels[i] += getString(R.string.branch_original_marker);
                }
                if (Long.valueOf(id).equals(record.selectedChildId(parent.id()))) selected = i;
            }
        } finally {
            board.cleanup();
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.select_branch)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    if (game.record() == record && record.currentNodeId() == parent.id()
                            && requireIdleNavigation()) {
                        invalidatePendingGameLoad();
                        record.selectNode(children.get(which));
                        // Even a switch at the same ply needs a fresh native board.
                        showRecord();
                    }
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void flipBoard() {
        boardView.flipUpsideDown();
        refresh();
    }

    /**
     * Starts over from the initial position. The current game is saved under its
     * own id first and stays in the 棋譜一覧, so nothing is lost and nothing is asked.
     */
    private void newGame() {
        if (!requireIdleNavigation()) {
            return;
        }
        resetGame();
    }

    private void resetGame() {
        if (engine.isSearching()) {
            // A manual search for a position we are about to throw away.
            engine.stopSearch();
        }
        saveGame(() -> {
            startFreshGame();
            Toast.makeText(this, R.string.new_game_done, Toast.LENGTH_SHORT).show();
        });
    }

    /** Puts an empty game on the board; the previous one is left as it was saved. */
    private void startFreshGame() {
        startFreshGame(false);
    }

    private void startFreshGame(boolean forceNewId) {
        invalidatePendingGameLoad();
        clearPinnedReading();
        game.startNew(newEmptyRecord(), forceNewId);
        showRecord();
    }

    /**
     * Shows a saved game. The one on the board was already written when this
     * activity stopped for the list, so nothing is saved here.
     */
    private void openSavedGame(String id) {
        final long requestGeneration = ++gameLoadGeneration;
        initialGameLoadPending = model.restoring = false;
        final String previousId = game.id();
        final boolean deletePreviousScratch = game.isScratchGame() && !id.equals(previousId);

        io.execute(() -> {
            SavedGame saved = gameStore.load(id);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || requestGeneration != gameLoadGeneration) {
                    return;
                }
                if (saved == null) {
                    Toast.makeText(this, R.string.game_list_open_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (engine.isSearching()) {
                    // A manual search for a position we are about to leave.
                    engine.stopSearch();
                }
                applySavedGame(saved);
                AppSettings.setLastGameId(this, game.id());
                if (deletePreviousScratch) {
                    io.execute(() -> gameStore.delete(previousId));
                }
            });
        });
    }

    private GameRecord newEmptyRecord() {
        return new GameRecord(Shogi.STARTING_SFEN,
                getString(R.string.default_black_name), getString(R.string.default_white_name));
    }

    /** Shows the session's record everywhere: board, move list and name rows. */
    private void showRecord() {
        discardInvalidLeafUndo();
        GameRecord current = game.record();
        moveListAdapter.setRecord(current);
        graphView.setData(current, game.analysis());
        // Fires the position listener, which clears the arrows and the reading.
        boardView.setRecord(current);
        refresh();
    }

    /** Shows the selected information panel below the board. */
    private void showInfoTab(int tabId) {
        boolean showComment = tabId == R.id.tab_comment;
        boolean showMoves = tabId == R.id.tab_record;
        boolean showGraph = tabId == R.id.tab_graph;
        commentPanel.setVisibility(showComment ? View.VISIBLE : View.GONE);
        readingPanel.setVisibility(tabId == R.id.tab_reading ? View.VISIBLE : View.GONE);
        pinnedPanel.setVisibility(tabId == R.id.tab_pinned ? View.VISIBLE : View.GONE);
        moveListView.setVisibility(showMoves ? View.VISIBLE : View.GONE);
        graphView.setVisibility(showGraph ? View.VISIBLE : View.GONE);
        if (showMoves) {
            moveListView.scrollToPosition(game.record().currentPly());
        }
    }

    private void onHintButtonClicked(View view) {
        if (analysisRun != null) {
            // The analysis loop owns the engine until it finishes or is cancelled.
            Toast.makeText(this, R.string.engine_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        if (engine.isSearching()) {
            engine.stopSearch();
            return;
        }
        if (!requireReadyEngine()) {
            return;
        }

        setHintButtonRunning(true);
        // The engine stops by itself when its time is up, so reset the
        // button from the completion callback rather than only on tap.
        final int ply = game.record().currentPly();
        final GameRecord searched = game.record();
        final long nodeId = searched.nodeIdAtPly(ply);
        final EngineSession searchedWith = engine;
        searchedWith.setOption("MultiPV", String.valueOf(AppSettings.multiPv(this)));
        boolean started = searchedWith.startSearch(boardView.getSFEN(), AppSettings.thinkTimeMs(this),
                result -> {
                    if (engine != searchedWith) {
                        return; // The evaluation file was replaced during this search.
                    }
                    storeResult(searched, ply, nodeId, result);
                    setHintButtonRunning(false);
                });
        if (started) {
            clearLeafUndo();
            readingScroll.scrollTo(0, 0);
            infoTabs.check(R.id.tab_reading);
        } else {
            setHintButtonRunning(false);
        }
    }

    /** Returns true if a new search may be started, showing why if it may not. */
    private boolean requireReadyEngine() {
        refreshEngineConfiguration();
        if (!evaluationFile().isFile()) {
            showMissingEvaluationDialog();
            return false;
        }
        switch (engine.getState()) {
            case NEW:
                engine.start();
                Toast.makeText(this, R.string.engine_starting, Toast.LENGTH_SHORT).show();
                return false;
            case READY:
                return true;
            case STARTING:
                Toast.makeText(this, R.string.engine_starting, Toast.LENGTH_SHORT).show();
                return false;
            case SEARCHING:
            case STOPPING:
                Toast.makeText(this, R.string.engine_busy, Toast.LENGTH_SHORT).show();
                return false;
            case CLOSED:
                // EngineSession represents one process lifetime. Retry with a fresh instance.
                startEngineSession();
                Toast.makeText(this,
                        engine.getState() == EngineSession.State.STARTING
                                ? R.string.engine_starting
                                : R.string.engine_unavailable,
                        Toast.LENGTH_SHORT).show();
                return false;
            default:
                Toast.makeText(this, R.string.engine_unavailable, Toast.LENGTH_SHORT).show();
                return false;
        }
    }

    private void setHintButtonRunning(boolean running) {
        hintButton.setText(running ? R.string.stop_text : R.string.hint_text);
        hintButton.setIconResource(running ? R.drawable.ic_cancel : R.drawable.ic_auto_awesome);
    }

    /** Returns true if the user may move through the record right now. */
    private boolean requireIdleNavigation() {
        if (analysisRun != null) {
            Toast.makeText(this, R.string.analysis_navigation_locked, Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    private void onPositionChanged() {
        readingScroll.scrollTo(0, 0);
        if (analysisRun == null && engine.isSearching()) {
            // A manual search for the position the user just left. Its result
            // is still stored when it arrives, but the engine is wanted here now.
            engine.stopSearch();
        }
        // The reading needs the move that led here to write its first move as 同.
        engineView.setPreviousMove(game.record().lastMove());
        showStoredAnalysis();
        moveListAdapter.setCurrentPly(game.record().currentPly());
        int ply = game.record().currentPly();
        currentMoveView.setText(ply == 0 ? getString(R.string.move_list_start)
                : getString(R.string.current_move_format, ply, moveListAdapter.describeMove(ply - 1)));
        graphView.setCurrentPly(game.record().currentPly());
        showCurrentComment();
        if (moveListView.getVisibility() == View.VISIBLE) {
            moveListView.scrollToPosition(game.record().currentPly());
        }
    }

    /** Comments belong to position nodes, including positions on a selected variation. */
    private void showCurrentComment() {
        GameRecord record = game.record();
        String comment = record.node(record.currentNodeId()).comment();
        commentView.setText(comment == null || comment.trim().isEmpty()
                ? getString(R.string.comment_empty) : comment);
        commentPanel.scrollTo(0, 0);
    }

    /** Edits the comment attached to the currently displayed position. */
    private void editCurrentComment() {
        if (initialGameLoadPending) return;
        if (analysisRun != null) {
            Toast.makeText(this, R.string.engine_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        GameRecord record = game.record();
        long nodeId = record.currentNodeId();
        String comment = record.node(nodeId).comment();
        CommentEditDialog.show(this, comment, edited -> {
            if (game.record() != record || record.node(nodeId) == null) return;
            if (!record.setComment(nodeId, edited)) return;
            clearLeafUndo();
            if (record.currentNodeId() == nodeId) showCurrentComment();
            saveGame();
        });
    }

    /**
     * Keeps a finished search under the ply it was started from, unless the
     * record has been replaced or changed at that ply in the meantime.
     *
     * <p>A manual search can outlive a user move that branches the record:
     * the ply may still exist with a different node. Check both the captured
     * node ID and SFEN before storing or displaying the result.
     */
    private void storeResult(GameRecord searched, int ply, long nodeId, EngineSession.SearchResult result) {
        // A user-requested stop is not a completed analysis. Keep any previous result intact.
        if (result == null || !result.completedNormally()
                || searched != game.record()
                || ply < 0 || ply > game.record().length()
                || game.record().nodeIdAtPly(ply) != nodeId
                || !game.storeResult(searched, ply, nodeId, sfenAtPly(ply), result)) {
            return;
        }
        // The session replaces the previous completed result regardless of time or depth.
        moveListAdapter.analysisChanged(ply);
        graphView.invalidate();
    }

    /** The SFEN of the record's position after {@code ply} moves, replayed on a scratch board. */
    private String sfenAtPly(int ply) {
        Board board = new Board(game.record().startSfen());
        try {
            for (int i = 0; i < ply; i++) {
                board.push(game.record().move(i));
            }
            return board.getSFEN();
        } finally {
            board.cleanup();
        }
    }

    /**
     * Shows the stored result for the displayed position, or clears the
     * candidate arrows and the reading when there is none, so that nothing
     * from another position lingers on screen.
     */
    private void showStoredAnalysis() {
        String sfen = boardView.getSFEN();
        PositionAnalysis result = game.analysis().get(game.record().currentPly());
        if (result != null && !result.sfen().equals(sfen)) {
            // Should not happen: results are dropped with the plies they belong to.
            Log.w(TAG, "stored analysis does not match the position at ply " + game.record().currentPly());
            result = null;
        }
        List<EngineInfo> infos = result != null ? result.infos() : Collections.<EngineInfo>emptyList();
        Board board = new Board(sfen);
        try {
            boardView.onEngineUpdated(board, infos);
            showEngineReading(board, infos);
        } finally {
            board.cleanup();
        }
        showEvaluation(result);
        if (result != null) {
            // Make clear that this is a finished search, not the engine thinking.
            engineView.setText(getString(R.string.analysis_stored_marker) + "\n" + engineView.getText());
        }
    }

    private void showEngineReading(Board board, List<EngineInfo> infos) {
        engineView.onEngineUpdated(board, infos);
        pinReadingButton.setEnabled(engineView.hasVariations());
    }

    /** Capture rendered text: later positions and engine updates must not reinterpret it. */
    private void pinReading() {
        if (!engineView.hasVariations()) return;
        pinnedReadingView.setText(getString(R.string.pinned_reading_title,
                game.record().currentPly()) + "\n\n" + engineView.getText().toString());
        pinnedPanel.scrollTo(0, 0);
        infoTabs.check(R.id.tab_pinned);
    }

    private void clearPinnedReading() {
        pinnedReadingView.setText(R.string.pinned_reading_empty);
        pinnedPanel.scrollTo(0, 0);
    }

    private void pasteFromClipboard() {
        // クリップボードのデータを確認
        if (!(clipboard.hasPrimaryClip())) {
            Toast.makeText(this, "クリップボードにデータがありません", Toast.LENGTH_SHORT).show();
        } else if (!(clipboard.getPrimaryClipDescription().hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN))) {
            // テキスト以外のデータ (処理しない)
            Toast.makeText(this, "クリップボードのデータが文字列ではありません", Toast.LENGTH_SHORT).show();
        } else {
            // テキストデータの場合
            ClipData.Item item = clipboard.getPrimaryClip().getItemAt(0);
            CharSequence text = item.getText();
            if (text != null) saveGame(() -> parsePastedData(text.toString()));
        }
    }

    /** SFEN is a clipboard option; document and shared KIF loading retain their existing behavior. */
    void parsePastedData(String text) {
        if (!SfenParser.looksLikeSfen(text)) {
            parseShogiData(text);
            return;
        }
        if (analysisRun != null || engine.isSearching()) {
            Toast.makeText(this, R.string.engine_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        final String sfen;
        try {
            sfen = SfenParser.parse(text);
        } catch (IllegalArgumentException e) {
            new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_Androshogi_AlertDialog)
                    .setTitle(R.string.sfen_parse_error_title)
                    .setMessage(e.getMessage())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        openImportedRecord(new GameRecord(sfen, getString(R.string.default_black_name),
                getString(R.string.default_white_name)), R.string.sfen_loaded);
    }

    /** The game on the board as KIF, or null (with a toast) when there is nothing to write. */
    @Nullable
    private String kifText() {
        if (!game.record().hasMoves() && Shogi.STARTING_SFEN.equals(game.record().startSfen())) {
            Toast.makeText(this, R.string.kifu_empty, Toast.LENGTH_SHORT).show();
            return null;
        }
        return KifWriter.write(game.record(), game.createdAt());
    }

    /** Chooses encoding and optional analysis comments before opening the document picker. */
    private void saveKifFile() {
        if (!requireIdleNavigation()) {
            return;
        }
        String text = kifText();
        if (text == null) {
            return;
        }
        GameRecord record = game.record();
        String fileNameBase = KifFileName.baseName(game.createdAt(), record.eventName(),
                record.blackName(), record.whiteName());
        boolean hasAnalysis = false;
        for (int ply = 0; ply <= game.record().length(); ply++) {
            if (game.analysis().has(ply)) { hasAnalysis = true; break; }
        }
        KifExportDialog.show(this, hasAnalysis, (choice, includeAnalysis) -> {
            if (game.record() != record) return;
            pendingKifExport = includeAnalysis
                    ? KifWriter.write(game.record(), game.createdAt(), game.analysis()) : text;
            pendingKifFormat = choice;
            pendingKifFileName = fileNameBase + (choice == 0 ? ".kif" : ".kifu");
            if (AppSettings.kifSaveFolder(this) == null) {
                promptForKifFolder();
            } else {
                launchPendingKifExport();
            }
        });
    }

    private void promptForKifFolder() {
        new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_Androshogi_AlertDialog)
                .setTitle(R.string.kifu_folder_title)
                .setMessage(R.string.kifu_folder_message)
                .setPositiveButton(R.string.kifu_folder_choose,
                        (dialog, which) -> kifFolderPicker.launch(null))
                .setNeutralButton(R.string.kifu_folder_skip,
                        (dialog, which) -> launchPendingKifExport())
                .setNegativeButton(android.R.string.cancel,
                        (dialog, which) -> {
                            pendingKifExport = null;
                            pendingKifFileName = null;
                        })
                .show();
    }

    private void launchPendingKifExport() {
        if (pendingKifExport == null || pendingKifFileName == null) return;
        if (pendingKifFormat == 0) {
            createKifLauncher.launch(pendingKifFileName);
        } else {
            createKifuLauncher.launch(pendingKifFileName);
        }
    }

    /** Writes a snapshot from before the picker opened, so later game changes cannot alter it. */
    private void exportKif(@Nullable Uri uri, Charset charset) {
        String text = pendingKifExport;
        pendingKifExport = null;
        pendingKifFileName = null;
        if (uri == null) {
            return;
        }
        if (text == null) {
            Toast.makeText(this, R.string.kifu_file_write_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        io.execute(() -> {
            int message = KifDocuments.write(this, uri, text, charset);
            final int resultMessage = message;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    Toast.makeText(this, resultMessage, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    /** Copies only the displayed position; rotating the board does not change its SFEN. */
    private void copySfen() {
        clipboard.setPrimaryClip(ClipData.newPlainText("SFEN", boardView.getSFEN()));
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // Android 13 and later show their own confirmation.
            Toast.makeText(this, R.string.sfen_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void copyKif() {
        String kif = kifText();
        if (kif == null) {
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("KIF", kif));
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // Android 13 and later show their own confirmation.
            Toast.makeText(this, R.string.kifu_copied, Toast.LENGTH_SHORT).show();
        }
    }

    /** Hands the KIF to another app through the share sheet. */
    private void shareKif() {
        String kif = kifText();
        if (kif == null) {
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, kif);
        send.putExtra(Intent.EXTRA_SUBJECT,
                getString(R.string.kifu_share_subject, game.record().blackName(), game.record().whiteName()));
        Intent chooser = Intent.createChooser(send, getString(R.string.share_kifu));
        // This app receives shared KIF too; sharing to itself would only reload the same game.
        chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                new ComponentName[] {new ComponentName(this, MainActivity.class)});
        startActivity(chooser);
    }

    /** Loads a KIF shared from another app, as text or as a file; other intents are ignored. */
    @SuppressWarnings("deprecation")
    private void handleIncomingIntent(@Nullable Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return;
        }

        // EXTRA_TEXT is already in memory; some senders put a Spanned in it.
        CharSequence shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (shared != null) {
            invalidatePendingGameLoad();
            parseSharedText(shared.toString());
            return;
        }

        Uri stream = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class)
                : intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (stream == null) {
            Toast.makeText(this, R.string.kifu_received_read_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        loadKifFromUri(stream, R.string.kifu_received_read_failed);
    }

    /** Reads a selected or shared KIF document off the UI thread. */
    private void loadKifFromUri(Uri uri, int readErrorMessage) {
        final long requestGeneration = ++gameLoadGeneration;
        initialGameLoadPending = model.restoring = false;
        io.execute(() -> {
            String text = KifDocuments.read(this, uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || requestGeneration != gameLoadGeneration) {
                    return;
                }
                if (text == null) {
                    Toast.makeText(this, readErrorMessage, Toast.LENGTH_SHORT).show();
                    return;
                }
                parseSharedText(text);
            });
        });
    }

    private void parseSharedText(String text) {
        // Editors on Windows often put a byte order mark before the first header line.
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        String content = text;
        saveGame(() -> parseShogiData(content));
    }

    /** Install KIF after the previous game has been saved. */
    void parseShogiData(String data) {
        if (analysisRun != null || engine.isSearching()) {
            Toast.makeText(this, R.string.engine_busy, Toast.LENGTH_SHORT).show();
            return;
        }

        KifParser parser;
        try {
            parser = KifParser.parse(data);
        } catch (KifParser.KifParseException e) {
            Log.w(TAG, "Failed to parse KIF", e);
            new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_Androshogi_AlertDialog)
                    .setTitle(R.string.kifu_parse_error_title)
                    .setMessage(e.getMessage())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }

        Log.i(TAG, String.format("先手は「%s」\n", parser.blackName()));
        Log.i(TAG, String.format("後手は「%s」\n", parser.whiteName()));
        GameRecord imported = new GameRecord(parser.getSFEN(), parser.getMoves(), parser.getTimes(),
                parser.getComments(), parser.blackName(), parser.whiteName(), parser.getStartComment(),
                parser.eventName());
        imported.setLabels("", parser.opening());
        openImportedRecord(imported, R.string.kifu_loaded);
    }

    private void openImportedRecord(GameRecord record, int message) {
        invalidatePendingGameLoad();
        clearPinnedReading();
        game.startNew(record, false);
        showRecord();
        saveGame();
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    /** Puts the names and the evaluation into the player rows, following the board's orientation. */
    public void refresh() {
        String blackName = "☗" + game.record().blackName();
        String whiteName = "☖" + game.record().whiteName();
        if (boardView.isUpsideDown()) {
            whiteInfoView.setText(blackName);
            blackInfoView.setText(whiteName);
        } else {
            whiteInfoView.setText(whiteName);
            blackInfoView.setText(blackName);
        }
        showEvaluation(shownEvaluation);
    }

    /**
     * Shows the win rate and score of {@code analysis} in the player rows, each
     * side from its own point of view, or clears them when there is none.
     */
    private void showEvaluation(@Nullable PositionAnalysis analysis) {
        shownEvaluation = analysis;
        String black = EvaluationLabel.forBlack(analysis);
        String white = EvaluationLabel.forWhite(analysis);
        if (boardView.isUpsideDown()) {
            whiteScoreView.setText(black);
            blackScoreView.setText(white);
        } else {
            whiteScoreView.setText(white);
            blackScoreView.setText(black);
        }
    }

    public void autoAnalysis(View view) {
        if (analysisRun != null) {
            Toast.makeText(this, R.string.engine_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!requireReadyEngine()) {
            return;
        }
        AnalysisDialog.show(this, (time, multiPv, start, end, skip) -> {
            if (start == ConsiderStart.CURRENT && end < game.record().currentPly()) {
                Toast.makeText(this, "終了手数が開始局面より前です", Toast.LENGTH_SHORT).show();
                return;
            }
            // 開始局面から検討なら局面を最初に戻す
            if (start == ConsiderStart.BEGINNING) {
                boardView.setStartBoard();
            }

            Toast.makeText(this, R.string.analysis_started, Toast.LENGTH_SHORT).show();
            Log.d(TAG, "自動検討時間: " + time + "ms");
            startAutoAnalysis(time, multiPv, end, skip);
        });
    }

    /** Connects the view and engine to the UI-independent analysis state machine. */
    private void startAutoAnalysis(int timePerMoveMs, int multiPv, int end, boolean skip) {
        clearLeafUndo();
        final GameRecord searchedRecord = game.record();
        final EngineSession session = engine;
        AnalysisController.Searcher searcher = SearchAdapter.create(session, multiPv);
        AnalysisController.Position position = new AnalysisController.Position() {
            @Override
            public String sfen() {
                return boardView.getSFEN();
            }

            @Override
            public void forward() {
                boardView.forwardBoard();
            }
        };
        AnalysisController.Listener listener = new AnalysisController.Listener() {
            @Override
            public void onProgress(int analyzed, int total) {
                analysisProgress.setMax(total);
                analysisProgress.setProgress(analyzed);
                analysisLabel.setText(getString(R.string.analysis_progress_format,
                        Math.min(analyzed + 1, total), total));
            }

            @Override
            public void onResult(int ply, long nodeId, EngineSession.SearchResult result) {
                storeResult(searchedRecord, ply, nodeId, result);
            }

            @Override
            public void onPositionAdvanced() {
                // BoardView.forwardBoard() already updates all position-dependent views.
            }

            @Override
            public void onFinished(AnalysisController.Status status) {
                analysisRun = null;
                if (engine == session) {
                    session.setOption("MultiPV", String.valueOf(AppSettings.multiPv(MainActivity.this)));
                }
                analysisPanel.setVisibility(View.GONE);
                boardView.setInputLocked(false);
                // Preserve the finished positions even after cancellation or an engine error.
                saveGame();
                int message = status == AnalysisController.Status.COMPLETED
                        ? R.string.analysis_finished
                        : status == AnalysisController.Status.CANCELLED
                                ? R.string.analysis_cancelled : R.string.engine_unavailable;
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        };
        analysisRun = new AnalysisController(searchedRecord, timePerMoveMs,
                searcher, position, listener, end, ply -> skip && game.analysis().has(ply));
        boardView.setInputLocked(true);
        analysisPanel.setVisibility(View.VISIBLE);
        analysisRun.start();
    }

    void showParameterDialog(Context context, ParameterCallback callback) {
        AnalysisDialog.show(context, (time, count, start, end, skip) -> callback.onParameterSet(time, count, start));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        return super.onOptionsItemSelected(item);
    }
}

enum ConsiderStart {
    BEGINNING,
    CURRENT
}

interface ParameterCallback {
    void onParameterSet(int timeValue, int multiPv, ConsiderStart start);
}
