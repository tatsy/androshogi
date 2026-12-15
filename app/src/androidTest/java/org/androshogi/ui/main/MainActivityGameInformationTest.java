package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.androshogi.R;
import org.androshogi.game.GameRecord;
import org.androshogi.kifu.KifWriter;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class MainActivityGameInformationTest {
    private static final String START = "手合割：平手\n先手：B\n後手：W\n"
            + "手数----指手---------消費時間--\n1 ７六歩(77)\n2 ３四歩(33)\n";
    private static final String EXCHANGE = START + "3 ２二角成(88)\n4 同　銀(31)\n";

    private static GameRecord record(MainActivity activity) {
        return ((BoardView) activity.findViewById(R.id.board_view)).getRecord();
    }

    @Test public void suggestsFromSelectedLineWithoutMovingOrSavingUntilConfirmed() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.parseShogiData(EXCHANGE);
                ((BoardView) activity.findViewById(R.id.board_view)).seekTo(1);
                record(activity).setLabels("旧タイトル", "");
            });
            onView(withId(R.id.black_info_view)).perform(click());
            onView(withId(R.id.opening)).check(matches(withText("角換わり")));
            onView(withText(android.R.string.cancel)).perform(click());
            scenario.onActivity(activity -> {
                assertEquals("", record(activity).opening());
                assertEquals(1, record(activity).currentPly());
            });

            onView(withId(R.id.white_info_view)).perform(click());
            onView(withText(R.string.save_player_names)).perform(click());
            scenario.onActivity(activity -> {
                GameRecord game = record(activity);
                assertEquals("角換わり", game.opening());
                assertEquals("旧タイトル", game.title());
                assertEquals(1, game.currentPly());
                assertTrue(KifWriter.write(game, 0).contains("戦型：角換わり"));
            });
        }
    }

    @Test public void importedAndEditedOpeningsTakePriorityOverDetection() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> activity.parseShogiData("戦型：角交換\n" + EXCHANGE));
            onView(withId(R.id.black_info_view)).perform(click());
            onView(withId(R.id.opening)).check(matches(withText("角交換")))
                    .perform(scrollTo(), replaceText("角換わり腰掛け銀"), closeSoftKeyboard());
            onView(withText(R.string.save_player_names)).perform(click());
            onView(withId(R.id.black_info_view)).perform(click());
            onView(withId(R.id.opening)).check(matches(withText("角換わり腰掛け銀")));
            onView(withText(android.R.string.cancel)).perform(click());
        }
    }

    @Test public void leavesUnrecognizedOpeningEmpty() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> activity.parseShogiData(START));
            onView(withId(R.id.black_info_view)).perform(click());
            onView(withId(R.id.opening)).check(matches(withText("")));
            onView(withText(R.string.save_player_names)).perform(click());
            scenario.onActivity(activity -> assertEquals("", record(activity).opening()));
        }
    }
}
