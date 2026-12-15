package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;

import android.widget.TextView;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ActivityScenario;

import org.androshogi.R;
import org.androshogi.game.GameRecord;
import org.androshogi.shogi.Move;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class VariationDialogTest {
    private void playFirstMove(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            activity.parseShogiData("手合割：平手\n先手：B\n後手：W\n手数----指手---------消費時間--\n1 ７六歩(77)\n");
            BoardView board = activity.findViewById(R.id.board_view);
            board.setStartBoard();
            activity.openVariation(Collections.singletonList(Arrays.asList("2g2f", "8c8d")));
        });
        // Both windows have a 進む button. The dialog's controls may be below the fold.
        onView(withText("進む")).inRoot(isDialog()).perform(scrollTo(), click());
    }

    @Test public void discardKeepsOriginalRouteAndCursor() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> activity.getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES));
            playFirstMove(scenario);
            onView(withText("閉じる")).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                assertEquals(view.getContext().getColor(R.color.accent_on_surface),
                        ((TextView) view).getCurrentTextColor());
            }).perform(click());
            scenario.onActivity(activity -> {
                BoardView board = activity.findViewById(R.id.board_view);
                GameRecord record = board.getRecord();
                assertEquals(2, record.nodes().size());
                assertEquals(0, record.currentPly());
                assertEquals(1, record.length());
                assertEquals("7g7f", Move.toUSI(record.move(0)));
            });
        }
    }

    @Test public void appendOnlyPlayedPrefix() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            playFirstMove(scenario);
            onView(withText("分岐に追加")).inRoot(isDialog()).perform(click());
            scenario.onActivity(activity -> {
                BoardView board = activity.findViewById(R.id.board_view);
                GameRecord record = board.getRecord();
                assertEquals(3, record.nodes().size());
                assertEquals(2, record.node(GameRecord.ROOT_ID).childIds().size());
                assertEquals(1, record.currentPly());
                assertEquals(1, record.length());
                assertEquals("2g2f", Move.toUSI(record.move(0)));
            });
        }
    }
}
