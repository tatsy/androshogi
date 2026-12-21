package org.androshogi.storage;

import static org.junit.Assert.*;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.androshogi.game.GameAnalysis;
import org.androshogi.game.GameRecord;
import org.androshogi.settings.AppSettings;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

@RunWith(AndroidJUnit4.class)
public class GameStoreCollectionsTest {
    private Context context;
    private GameStore store;
    private String id;
    private String otherId;
    private String previousLast;

    @Before public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        store = new GameStore(context);
        previousLast = AppSettings.lastGameId(context);
        id = GameStore.newId() + "-collection";
        otherId = id + "-other";
    }

    @After public void tearDown() {
        store.delete(id);
        store.delete(otherId);
        if (previousLast == null) AppSettings.clearLastGameId(context);
        else AppSettings.setLastGameId(context, previousLast);
    }

    private SavedGame game(String gameId) {
        GameRecord record = new GameRecord("4k4/9/9/9/9/9/9/9/4K4 w B2P 1", "B", "W");
        record.playVariation(123);
        record.seek(0);
        record.playVariation(456);
        record.setComment(record.currentNodeId(), "分岐のコメント");
        return new SavedGame(gameId, 100, 200, record, new GameAnalysis(record));
    }

    @Test public void repeatedSaveAndDeletionRespectThePreviousGame() {
        assertTrue(store.save(game(id)));
        assertTrue(store.save(game(otherId)));
        assertTrue(store.save(game(otherId)));
        assertEquals(id, AppSettings.previousGameId(context, otherId));
        assertTrue(store.delete(id));
        assertNull(AppSettings.previousGameId(context, otherId));
        assertEquals(otherId, AppSettings.lastGameId(context));
    }

    @Test public void emptyingAnExistingGamePersistsTheEdit() {
        assertTrue(store.save(game(id)));
        GameRecord empty = new GameRecord(org.androshogi.shogi.Shogi.STARTING_SFEN, "先手", "後手");
        assertTrue(store.save(new SavedGame(id, 100, 300, empty, new GameAnalysis(empty)), true));
        assertFalse(store.load(id).record.hasMoves());
    }

    @Test public void failedSaveKeepsPreviousGameAndRetryKeepsBranches() throws Exception {
        assertTrue(store.save(game(otherId)));
        File target = new File(context.getFilesDir(), "games/" + id + ".json");
        assertTrue(target.mkdir()); // deterministic I/O failure, even on writable storage
        SavedGame pending = game(id);
        try {
            assertFalse(store.save(pending));
            assertEquals(otherId, store.loadLast().id);
        } finally {
            assertTrue(target.delete());
        }
        assertTrue(store.save(pending));
        assertEquals(2, store.loadLast().record.node(GameRecord.ROOT_ID).childIds().size());
    }

    @Test public void restoredBranchIsValidatedAndDuplicateIdCannotOverwrite() throws Exception {
        String sfen = org.androshogi.shogi.Shogi.STARTING_SFEN;
        GameRecord record = new GameRecord(sfen, "B", "W");
        for (String usi : new String[]{"7g7f", "2g2f"}) {
            record.seekStart();
            record.playVariation(org.androshogi.shogi.Position.line(sfen,
                    java.util.Collections.singletonList(usi)).get(0));
        }
        SavedGame original = new SavedGame(id, 1, 2, record, new GameAnalysis(record), true);
        GameBackup.validate(original);
        assertTrue(store.importNew(original));
        assertFalse(store.importNew(game(id)));
        assertTrue(store.load(id).saved);
        assertEquals(2, store.load(id).record.node(0).childIds().size());
    }

    @Test public void zipRoundTripAndDuplicateHandlingInIsolatedDirectory() throws Exception {
        File root = Files.createTempDirectory(context.getCacheDir().toPath(), "backup-test").toFile();
        Context isolated = new android.content.ContextWrapper(context) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return root; }
        };
        GameStore isolatedStore = new GameStore(isolated);
        try {
            GameRecord r = new GameRecord(org.androshogi.shogi.Shogi.STARTING_SFEN, "B", "W");
            r.setLabels("test", "矢倉");
            for (String move : new String[]{"7g7f", "2g2f"}) {
                r.seekStart();
                r.playVariation(org.androshogi.shogi.Position.line(r.startSfen(),
                        java.util.Collections.singletonList(move)).get(0));
            }
            r.setComment(r.currentNodeId(), "分岐");
            assertTrue(isolatedStore.importNew(new SavedGame(id, 1, 2, r, new GameAnalysis(r), true)));
            GameBackup backup = new GameBackup(isolated);
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            assertEquals(1, backup.write(bytes));
            assertTrue(isolatedStore.delete(id));
            assertTrue(backup.restore(new java.io.ByteArrayInputStream(bytes.toByteArray())).contains("1件を復元"));
            SavedGame restored = isolatedStore.load(id);
            assertTrue(restored.saved);
            assertEquals("矢倉", restored.record.opening());
            assertEquals(3, restored.record.nodes().size());
            assertEquals("分岐", restored.record.node(restored.record.currentNodeId()).comment());
            assertTrue(backup.restore(new java.io.ByteArrayInputStream(bytes.toByteArray())).contains("重複 1件"));
        } finally {
            isolatedStore.delete(id);
            new File(root, "games").delete();
            root.delete();
        }
    }

    private JSONObject document() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(
                new File(context.getFilesDir(), "games/" + id + ".json").toPath()), StandardCharsets.UTF_8));
    }

    @Test public void newRecordsUseHistoryAndStaleAutosavesKeepTheOnDiskCategory() throws Exception {
        SavedGame detached = game(id);
        assertTrue(store.save(detached));
        assertFalse(document().getBoolean("saved"));
        assertTrue(new GameStore(context).setSaved(id, true));
        assertTrue(store.save(detached));
        assertTrue(document().getBoolean("saved"));
        assertTrue(new GameStore(context).setSaved(id, false));
        assertTrue(store.save(detached));
        assertFalse(document().getBoolean("saved"));
        assertEquals(detached.record.currentNodeId(), store.loadLast().record.currentNodeId());
        assertEquals(2, store.loadLast().record.node(GameRecord.ROOT_ID).childIds().size());
    }

    @Test public void movingPreservesEveryFieldAndDoesNotChangeTheGameToResume() throws Exception {
        assertTrue(store.save(game(id)));
        JSONObject before = document();
        assertTrue(store.save(game(otherId)));
        assertEquals(otherId, AppSettings.lastGameId(context));
        assertTrue(store.setSaved(id, true));
        JSONObject after = document();
        assertTrue(after.getBoolean("saved"));
        before.remove("saved");
        after.remove("saved");
        assertEquals(before.toString(), after.toString());
        assertEquals(otherId, store.loadLast().id);
        assertFalse(store.setSaved(id + "-missing", true));
        assertFalse(store.setSaved("../outside", true));
    }

    @Test public void legacyFilesStaySavedWhenTheyAreOpenedAndAutosaved() throws Exception {
        assertTrue(store.save(game(id)));
        JSONObject legacy = document();
        legacy.remove("saved");
        Files.write(new File(context.getFilesDir(), "games/" + id + ".json").toPath(),
                legacy.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(store.list().stream().filter(g -> g.id.equals(id)).findFirst().get().saved);
        assertTrue(store.save(store.load(id)));
        assertTrue(document().getBoolean("saved"));
        assertTrue(org.androshogi.game.PositionAnalysis.isWhiteToMove(store.load(id).record.startSfen()));
    }
}
