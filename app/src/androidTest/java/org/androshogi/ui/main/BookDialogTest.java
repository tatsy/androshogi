package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.androshogi.ui.main.MainActivityMenuActions.menuItem;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import android.widget.TextView;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import org.androshogi.R;
import org.androshogi.opening.Book;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class BookDialogTest {
    private void awaitBookTasks() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        Book.IO.execute(done::countDown);
        assertTrue(done.await(10, TimeUnit.SECONDS));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private void request(String option) throws InterruptedException {
        onView(withId(R.id.menu_button)).perform(click());
        menuItem(R.id.book).perform(click());
        onView(withText("定跡ファイルを取り込む")).check(doesNotExist());
        onView(withText(option)).inRoot(isDialog()).perform(click());
        awaitBookTasks();
    }

    @Test public void missingBookOffersSettingsAndDoesNotBlockPersonalMoves() throws Exception {
        try (Book book = new Book(InstrumentationRegistry.getInstrumentation().getTargetContext())) {
            assumeFalse(book.hasEntries());
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                activity.parseShogiData("手合割：平手\n先手：B\n後手：W\n手数----指手---------消費時間--\n1 ７六歩(77)\n");
            });
            request("個人定跡・保存済みの採用手");
            onView(withText("閉じる")).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                assertEquals(view.getContext().getColor(R.color.accent_on_surface),
                        ((TextView) view).getCurrentTextColor());
            }).perform(click());

            request("現在局面の定跡");
            onView(withText(R.string.book_missing_message)).check(matches(isDisplayed()));
            onView(withText(R.string.book_open_settings)).perform(click());
            onView(withText(R.string.pref_book_file_title)).check(matches(isDisplayed()));
            awaitBookTasks();
            onView(withText(R.string.pref_book_missing)).check(matches(isDisplayed()));
            pressBack();
        }
    }
}
