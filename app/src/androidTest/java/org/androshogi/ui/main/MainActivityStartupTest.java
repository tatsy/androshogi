package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.androshogi.ui.main.MainActivityMenuActions.menuItem;
import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.PreferenceManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.androshogi.R;
import org.androshogi.game.GameAnalysis;
import org.androshogi.game.GameRecord;
import org.androshogi.settings.AppSettings;
import org.androshogi.shogi.Position;
import org.androshogi.shogi.Shogi;
import org.androshogi.storage.GameStore;
import org.androshogi.storage.SavedGame;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class MainActivityStartupTest {
    private final Context context = ApplicationProvider.getApplicationContext();
    private final GameStore store = new GameStore(context);
    private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
    private final String id = GameStore.newId() + "-resume";
    private SharedPreferences.Editor restore;
    private MainViewModel model;
    private String otherId;

    @Before public void prepareGame() {
        restore = prefs.edit();
        SharedPreferences.Editor reset = prefs.edit();
        for (String key : new String[]{AppSettings.KEY_STARTUP_SCREEN, AppSettings.KEY_LAST_GAME_ID,
                AppSettings.KEY_PREVIOUS_GAME_ID}) {
            restore.putString(key, prefs.getString(key, null));
            reset.remove(key);
        }
        reset.commit();
        GameRecord record = new GameRecord(Shogi.STARTING_SFEN, "再開テスト", "後手");
        for (int move : Position.line(record.startSfen(), Arrays.asList("7g7f", "3c3d"))) {
            record.playVariation(move);
        }
        record.seek(1);
        record.setComment(record.currentNodeId(), "途中の局面");
        assertTrue(store.save(new SavedGame(id, 1, 2, record, new GameAnalysis(record))));
    }

    @After public void cleanUp() throws Exception {
        if (model != null) model.io.awaitTermination(5, TimeUnit.SECONDS);
        store.delete(id);
        if (otherId != null) store.delete(otherId);
        restore.commit();
    }

    private ActivityScenario<MainActivity> launch() {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        scenario.onActivity(a -> model = new ViewModelProvider(a).get(MainViewModel.class));
        return scenario;
    }

    // Wait for the serial I/O queue, then let the posted UI callback run.
    private void drain(ActivityScenario<MainActivity> scenario) throws Exception {
        model.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
        scenario.onActivity(a -> {});
    }

    private void previous(ActivityScenario<MainActivity> scenario) throws Exception {
        onView(withId(R.id.menu_button)).perform(click());
        menuItem(R.id.previous_game).perform(click());
        drain(scenario); // save
        drain(scenario); // load
    }

    private void assertRestored(MainActivity activity) {
        GameRecord record = ((BoardView) activity.findViewById(R.id.board_view)).getRecord();
        assertEquals("再開テスト", record.blackName());
        assertEquals(2, record.length());
        assertEquals(1, record.currentPly());
        assertEquals("途中の局面", record.node(record.currentNodeId()).comment());
    }

    @Test public void defaultResumesAtSavedPosition() throws Exception {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            drain(scenario);
            scenario.onActivity(this::assertRestored);
        }
    }

    @Test public void blankStartupSurvivesStopAndCanResumeManually() throws Exception {
        prefs.edit().putString(AppSettings.KEY_STARTUP_SCREEN, "initial").commit();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            drain(scenario);
            scenario.onActivity(a -> {
                assertEquals(0, model.game.record().length());
                assertEquals(Shogi.STARTING_SFEN, model.game.record().startSfen());
                otherId = model.game.id();
            });
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            drain(scenario);
            assertNull(store.load(otherId));
            assertEquals(id, AppSettings.lastGameId(context));
            previous(scenario);
            scenario.onActivity(this::assertRestored);
            scenario.recreate();
            scenario.onActivity(this::assertRestored);
        }
    }

    @Test public void switchingBackSavesTheNewGameAndRetainsBothPositions() throws Exception {
        prefs.edit().putString(AppSettings.KEY_STARTUP_SCREEN, "initial").commit();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                a.parseShogiData("手合割：平手\n先手：別の棋譜\n後手：後手\n"
                        + "手数----指手---------消費時間--\n1 ２六歩(27)\n");
                otherId = model.game.id();
                ((BoardView) a.findViewById(R.id.board_view)).seekTo(0);
            });
            previous(scenario);
            scenario.onActivity(this::assertRestored);
            assertEquals(0, store.load(otherId).record.currentPly());
            previous(scenario);
            scenario.onActivity(a -> {
                assertEquals("別の棋譜", model.game.record().blackName());
                assertEquals(0, model.game.record().currentPly());
                assertEquals(1, model.game.record().length());
            });
        }
    }
}
