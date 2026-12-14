package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

import androidx.test.core.app.ActivityScenario;
import java.util.Arrays;
import java.util.Collections;
import org.androshogi.R;
import org.androshogi.game.GameRecord;
import org.androshogi.shogi.Move;
import org.junit.Test;

public class VariationDialogTest {
    @Test public void discardOrAppendOnlyPlayedPrefix() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                a.parseShogiData("手合割：平手\n先手：B\n後手：W\n手数----指手---------消費時間--\n1 ７六歩(77)\n");
                ((BoardView)a.findViewById(R.id.board_view)).setStartBoard();
            });
            for (String action : new String[]{"閉じる", "分岐に追加"}) {
                scenario.onActivity(a -> a.openVariation(Collections.singletonList(Arrays.asList("2g2f", "8c8d"))));
                // The controls are below the board in a ScrollView on compact screens.
                onView(withText("進む")).perform(scrollTo(), click());
                onView(withText(action)).perform(click());
                scenario.onActivity(a -> {
                    GameRecord r = ((BoardView)a.findViewById(R.id.board_view)).getRecord();
                    assertEquals(action.equals("閉じる") ? 2 : 3, r.nodes().size());
                    assertEquals(action.equals("閉じる") ? 0 : 1, r.currentPly());
                    assertEquals(1, r.length());
                    assertEquals(action.equals("閉じる") ? "7g7f" : "2g2f", Move.toUSI(r.move(0)));
                });
            }
        }
    }
}
