package org.androshogi.ui.main;

import android.app.Application;
import androidx.lifecycle.AndroidViewModel;
import org.androshogi.game.GameRecord;
import org.androshogi.game.GameSession;
import org.androshogi.storage.GameStore;
import org.androshogi.storage.SavedGame;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Keeps the live record and serialized I/O queue across activity recreation. */
public final class MainViewModel extends AndroidViewModel {
    final ExecutorService io = Executors.newSingleThreadExecutor();
    final GameStore store;
    boolean restoring = true;
    GameSession game;

    public MainViewModel(Application application) {
        super(application);
        store = new GameStore(application);
    }

    GameSession session(GameRecord initial) {
        if (game == null) game = new GameSession(initial, GameStore::newId, System::currentTimeMillis);
        return game;
    }

    void save(Consumer<Boolean> result) {
        SavedGame snapshot = game.snapshot(System.currentTimeMillis());
        boolean scratch = game.isScratchGame();
        io.execute(() -> result.accept(store.save(snapshot, scratch)));
    }

    @Override protected void onCleared() {
        io.shutdown();
    }
}
