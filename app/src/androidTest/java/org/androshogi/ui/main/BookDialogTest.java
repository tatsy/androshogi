package org.androshogi.ui.main;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.androshogi.ui.main.MainActivityMenuActions.menuItem;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import org.androshogi.R;
import org.androshogi.opening.Book;
import org.androshogi.shogi.Position;
import org.androshogi.shogi.Shogi;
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

    private void openBook() throws InterruptedException {
        onView(withId(R.id.menu_button)).perform(click());
        menuItem(R.id.book).perform(click());
        awaitBookTasks();
    }

    @Test public void menuOpensBookDirectlyAndOffersSettingsWhenMissing() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean configured;
        try (Book book = new Book(context)) {
            configured = book.hasEntries();
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                activity.parseShogiData("手合割：平手\n先手：B\n後手：W\n手数----指手---------消費時間--\n1 ７六歩(77)\n");
            });
            if (!configured) {
                openBook();
                onView(withText(R.string.book_missing_message)).check(matches(isDisplayed()));
                onView(withText(R.string.book_open_settings)).perform(click());
                onView(withText(R.string.pref_book_file_title)).check(matches(isDisplayed()));
                awaitBookTasks();
                onView(withText(R.string.pref_book_missing)).check(matches(isDisplayed()));
                pressBack();
            }

            // Supply one temporary entry only on an empty test installation.
            try (SQLiteDatabase db = context.openOrCreateDatabase("openings", Context.MODE_PRIVATE, null)) {
                String key = Position.key(Shogi.STARTING_SFEN);
                if (!configured) {
                    db.execSQL("INSERT INTO book VALUES(?, '7g7f', '3c3d', 12, 15, 50)", new Object[]{key});
                }
                try {
                    openBook();
                    onView(withText(R.string.book_dialog_title)).inRoot(isDialog()).check(matches(isDisplayed()));
                    onView(withText("閉じる")).inRoot(isDialog()).check((view, error) -> {
                        if (error != null) throw error;
                        assertEquals(view.getContext().getColor(R.color.accent_on_surface),
                                ((TextView) view).getCurrentTextColor());
                    }).perform(click());
                } finally {
                    if (!configured) db.delete("book", "pos=? AND move='7g7f'", new String[]{key});
                }
            }
        }
    }
}
