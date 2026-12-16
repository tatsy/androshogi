package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.androshogi.ui.main.MainActivityMenuActions.menuItem;
import static org.junit.Assert.assertEquals;

import android.widget.TextView;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ActivityScenario;

import org.androshogi.R;
import org.junit.Test;

public class DialogContrastTest {
    @Test public void backupActionsUseSurfaceAccentInDarkMode() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                activity.parseShogiData("手合割：平手\n先手：B\n後手：W\n手数----指手---------消費時間--\n1 ７六歩(77)\n");
            });
            onView(withId(R.id.menu_button)).perform(click());
            menuItem(R.id.backup).perform(click());
            for (int id : new int[]{android.R.id.button1, android.R.id.button2, android.R.id.button3}) {
                onView(withId(id)).inRoot(isDialog()).check((view, error) -> {
                    if (error != null) throw error;
                    assertEquals(view.getContext().getColor(R.color.accent_on_surface),
                            ((TextView) view).getCurrentTextColor());
                });
            }
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
        }
    }
}
