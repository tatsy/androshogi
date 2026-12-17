package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.text.Layout;
import android.view.MotionEvent;
import android.widget.ScrollView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.button.MaterialButtonToggleGroup;

import org.androshogi.R;
import org.androshogi.engine.EngineInfo;
import org.androshogi.engine.EngineSession;
import org.androshogi.engine.EvaluationFileStore;
import org.androshogi.game.GameSession;
import org.androshogi.game.PositionAnalysis;
import org.androshogi.shogi.Board;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** The reading follows the current position and accepted searches. */
@RunWith(AndroidJUnit4.class)
public class MainActivityReadingTest {
    private static final String KIF = "手合割：平手\n先手：B\n後手：W\n"
            + "手数----指手---------消費時間--\n1 ７六歩(77)\n2 ３四歩(33)\n";

    @Test public void mistakeListShowsBothGradesAndJumpsToPlayedMove() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.parseShogiData(KIF);
                GameSession game = gameSession(activity);
                BoardView board = activity.findViewById(R.id.board_view);
                double scale = PositionAnalysis.winRateScale();
                // Black's win rate goes from 88% to 50% to 65%.
                int[] scores = {(int) (2 * scale), 0, (int) (0.6 * scale)};
                String[] moves = {"2g2f", "8c8d", "2g2f"};
                for (int ply = 0; ply < scores.length; ply++) {
                    board.seekTo(ply);
                    EngineInfo info = EngineInfo.parse("info depth 12 score cp " + scores[ply]
                            + " pv " + moves[ply]);
                    game.analysis().put(ply, PositionAnalysis.from(board.getSFEN(),
                            java.util.Collections.singletonList(info), moves[ply]));
                }
            });
            onView(withId(R.id.menu_button)).perform(click());
            MainActivityMenuActions.menuItem(R.id.mistakes).perform(click());
            for (String text : new String[]{"悪手・疑問手の一覧", "悪手 1件", "疑問手 1件",
                    "悪手", "疑問手", "最善手　☗２六歩", "最善手　☖８四歩"}) {
                onView(withText(text)).inRoot(isDialog()).check(matches(isDisplayed()));
            }
            onView(withText("悪手")).inRoot(isDialog()).perform(click());
            onView(withId(R.id.current_move_view)).check(matches(withText("1手目 ☗７六歩")));
        }
    }

    @Test public void tapOnSecondStoredCandidateKeepsItsLineAcrossAnEngineUpdate() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.parseShogiData(KIF);
                List<EngineInfo> infos = candidates(120);
                infos.set(1, EngineInfo.parse("info depth 12 multipv 2 score cp 80 pv 6g6f 8c8d"));
                showCandidates(activity, infos);
            });
            onView(withId(R.id.engine_view)).check(matches(isDisplayed()));
            scenario.onActivity(activity -> {
                EngineView view = activity.findViewById(R.id.engine_view);
                Layout layout = view.getLayout();
                int offset = view.getText().toString().indexOf("６六歩");
                assertTrue(offset > 0);
                int line = layout.getLineForOffset(offset);
                float x = view.getTotalPaddingLeft() + layout.getPrimaryHorizontal(offset);
                float y = view.getTotalPaddingTop() + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f;
                touch(view, MotionEvent.ACTION_DOWN, x, y);
                touch(view, MotionEvent.ACTION_CANCEL, x, y);
                touch(view, MotionEvent.ACTION_UP, x, y);
                touch(view, MotionEvent.ACTION_DOWN, x, y);
                Board board = new Board(((BoardView) activity.findViewById(R.id.board_view)).getSFEN());
                try {
                    view.onEngineUpdated(board, candidates(240));
                } finally {
                    board.cleanup();
                }
                touch(view, MotionEvent.ACTION_UP, x, y);
            });
            onView(withText("読み筋の確認")).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText("1 / 2 手　６六歩")).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(R.id.variation_board)).inRoot(isDialog()).check((view, missing) -> {
                if (missing != null) throw missing;
                int w = view.getWidth(), h = view.getHeight();
                Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                try {
                    view.draw(new Canvas(image));
                    int background = view.getContext().getColor(R.color.board_background);
                    // Sample inside the outer frame but beyond the nine playable columns.
                    for (int x : new int[]{w / 50, w - w / 50}) {
                        assertEquals(background, image.getPixel(x, w / 20));
                        assertEquals(background, image.getPixel(x, h - w / 20));
                    }
                } finally {
                    image.recycle();
                }
            });
            onView(withId(R.id.variation_forward)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.variation_status)).inRoot(isDialog()).check(matches(withText("2 / 2 手　８四歩")));
            onView(withId(R.id.variation_back)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.variation_status)).inRoot(isDialog()).check(matches(withText("1 / 2 手　６六歩")));
            onView(withText("閉じる")).inRoot(isDialog()).perform(click());
            scenario.onActivity(activity -> {
                BoardView board = activity.findViewById(R.id.board_view);
                assertEquals(2, board.getRecord().currentPly());
                assertEquals(2, board.getRecord().length());
            });
        }
    }

    private static void touch(EngineView view, int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    @Test
    public void storedReadingFollowsTheDisplayedPosition() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.parseShogiData(KIF);
                assertEquals(4, tabs(activity).getChildCount());
                assertEquals(R.id.tab_reading, tabs(activity).getCheckedButtonId());
                showCandidates(activity, candidates(120));
                EngineView reading = activity.findViewById(R.id.engine_view);
                BoardView board = activity.findViewById(R.id.board_view);
                String stored = reading.getText().toString();
                assertTrue(stored.startsWith(activity.getString(R.string.analysis_stored_marker)));
                board.backwardBoard();
                assertEquals("", reading.getText().toString());
                board.forwardBoard();
                assertEquals(stored, reading.getText().toString());
            });
        }
    }

    @Test
    public void readingScrollSurvivesUpdatesAndResetsOnNavigation() {
        AtomicInteger previousScroll = new AtomicInteger();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.parseShogiData(KIF);
                showCandidates(activity, candidates(120));
                // Force a small viewport so this also exercises scrolling on large emulators.
                ScrollView scroll = activity.findViewById(R.id.reading_scroll);
                scroll.getLayoutParams().height = 60;
                scroll.requestLayout();
            });
            onView(withId(R.id.reading_scroll)).check(matches(isDisplayed()));
            scenario.onActivity(activity -> {
                ScrollView scroll = activity.findViewById(R.id.reading_scroll);
                assertTrue(scroll.canScrollVertically(1));
                scroll.scrollTo(0, 30);
                assertTrue(scroll.getScrollY() > 0);
                int before = scroll.getScrollY();
                previousScroll.set(before);
                Board position = new Board(((BoardView) activity.findViewById(R.id.board_view)).getSFEN());
                try {
                    ((EngineView) activity.findViewById(R.id.engine_view))
                            .onEngineUpdated(position, candidates(240));
                } finally {
                    position.cleanup();
                }
                assertEquals(before, scroll.getScrollY());
            });
            onView(withId(R.id.reading_scroll)).check(matches(isDisplayed()));
            scenario.onActivity(activity -> {
                assertEquals(previousScroll.get(), activity.findViewById(R.id.reading_scroll).getScrollY());
                ((BoardView) activity.findViewById(R.id.board_view)).backwardBoard();
                assertEquals(0, activity.findViewById(R.id.reading_scroll).getScrollY());
            });
        }
    }

    @Test
    public void onlyAnAcceptedSearchSwitchesToReading() {
        AtomicReference<File> temporaryModel = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.parseShogiData(KIF);
                tabs(activity).check(R.id.tab_graph);
                try {
                    Field field = MainActivity.class.getDeclaredField("engine");
                    field.setAccessible(true);
                    ((EngineSession) field.get(activity)).shutdown();
                    FakeEngine engine = new FakeEngine(activity.getCacheDir());
                    field.set(activity, engine);
                    File model = EvaluationFileStore.file(activity);
                    assertTrue(model.getParentFile().isDirectory() || model.getParentFile().mkdirs());
                    if (model.createNewFile()) temporaryModel.set(model);

                    engine.acceptSearch = false;
                    activity.findViewById(R.id.hint_button).performClick();
                    assertEquals(R.id.tab_graph, tabs(activity).getCheckedButtonId());
                    engine.acceptSearch = true;
                    activity.findViewById(R.id.hint_button).performClick();
                    assertEquals(R.id.tab_reading, tabs(activity).getCheckedButtonId());
                    tabs(activity).check(R.id.tab_graph);
                    // Stopping a search must not take the user away from the selected tab.
                    activity.findViewById(R.id.hint_button).performClick();
                    assertEquals(R.id.tab_graph, tabs(activity).getCheckedButtonId());
                } catch (ReflectiveOperationException | java.io.IOException e) {
                    throw new AssertionError(e);
                }
            });
        } finally {
            if (temporaryModel.get() != null) assertTrue(temporaryModel.get().delete());
        }
    }

    private static MaterialButtonToggleGroup tabs(MainActivity activity) {
        return activity.findViewById(R.id.info_tabs);
    }

    private static GameSession gameSession(MainActivity activity) {
        try {
            Field field = MainActivity.class.getDeclaredField("game");
            field.setAccessible(true);
            return (GameSession) field.get(activity);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void showCandidates(MainActivity activity, List<EngineInfo> infos) {
        GameSession game = gameSession(activity);
        BoardView board = activity.findViewById(R.id.board_view);
        game.analysis().put(2, PositionAnalysis.from(board.getSFEN(), infos, "2g2f"));
        board.seekTo(2);
    }

    private static List<EngineInfo> candidates(int score) {
        List<EngineInfo> infos = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            infos.add(EngineInfo.parse("info depth 12 multipv " + i + " score cp " + (score - i)
                    + " pv 2g2f 8c8d 2f2e 8d8e 6i7h 4a3b 7i6h 3a4b 5i6i 5a6b"));
        }
        return infos;
    }

    private static final class FakeEngine extends EngineSession {
        boolean acceptSearch;
        boolean searching;
        FakeEngine(File directory) { super("unused", directory.getAbsolutePath()); }
        @Override public State getState() { return State.READY; }
        @Override public boolean isSearching() { return searching; }
        @Override public boolean startSearch(String sfen, int timeMs, SearchCallback callback) {
            searching = acceptSearch;
            return acceptSearch;
        }
        @Override public void stopSearch() { searching = false; }
    }
}
