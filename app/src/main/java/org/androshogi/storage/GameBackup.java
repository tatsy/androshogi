package org.androshogi.storage;

import android.content.Context;
import org.androshogi.R;
import android.content.SharedPreferences;
import androidx.preference.PreferenceManager;
import org.androshogi.game.GameNode;
import org.androshogi.game.GameRecord;
import org.androshogi.game.PositionAnalysis;
import org.androshogi.engine.EngineInfo;
import org.androshogi.kifu.SfenParser;
import org.androshogi.shogi.Board;
import org.androshogi.shogi.LegalMoveList;
import org.androshogi.shogi.Position;
import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/** Worker-thread archive. Archive names are never used as extraction paths. */
public final class GameBackup {
    private static final int MAX_ENTRY = 16 << 20;
    private static final long MAX_BYTES = 512L << 20;
    private final GameStore store;
    private final Context context;
    private final SharedPreferences preferences;

    public GameBackup(Context context) {
        this.context = context.getApplicationContext();
        store = new GameStore(context);
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
    }

    private static boolean portable(String key) {
        return key.matches("app_theme|startup_screen|score_perspective|win_rate_scale|engine_(kind|think_time|multipv|threads|hash_mb|fv_scale(_halfkp_[0-9_]+)?)|analysis_(time_ms|multipv)");
    }

    private boolean allowed(String key, String value) {
        if (key.equals("engine_threads")) {
            return value.matches("[1-9][0-9]?") && Integer.parseInt(value) <= Runtime.getRuntime().availableProcessors();
        }
        int values = switch (key) {
            case "app_theme" -> R.array.theme_values;
            case "startup_screen" -> R.array.startup_values;
            case "score_perspective" -> R.array.score_perspective_values;
            case "engine_kind" -> R.array.engine_kind_values;
            case "engine_think_time" -> R.array.think_time_values;
            case "analysis_time_ms" -> R.array.consider_time_values;
            case "engine_hash_mb" -> R.array.hash_mb_values;
            case "engine_multipv", "analysis_multipv" -> R.array.multipv_values;
            case "win_rate_scale" -> R.array.win_rate_scale_values;
            default -> R.array.fv_scale_values;
        };
        return Arrays.asList(context.getResources().getStringArray(values)).contains(value);
    }

    public int write(OutputStream stream) throws Exception {
        if (stream == null) throw new IOException();
        try (ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(stream))) {
            JSONObject settings = new JSONObject();
            for (Map.Entry<String,?> entry : preferences.getAll().entrySet()) {
                if (portable(entry.getKey())) settings.put(entry.getKey(), entry.getValue());
            }
            List<GameSummary> games = store.list(() -> { throw new IllegalStateException("unreadable game"); });
            long bytes = 0;
            for (GameSummary summary : games) {
                SavedGame game = store.load(summary.id);
                if (game == null) throw new IOException();
                byte[] data = GameJson.write(game).getBytes(StandardCharsets.UTF_8);
                bytes += data.length;
                if (data.length > MAX_ENTRY || bytes > MAX_BYTES - MAX_ENTRY) throw new IOException();
                out.putNextEntry(new ZipEntry("games/" + game.id + ".json"));
                out.write(data);
                out.closeEntry();
            }
            JSONObject manifest = new JSONObject().put("version", 1).put("count", games.size())
                    .put("settings", settings);
            out.putNextEntry(new ZipEntry("manifest.json"));
            out.write(manifest.toString().getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            return games.size();
        }
    }

    public String restore(InputStream stream) throws Exception {
        if (stream == null) throw new IOException();
        List<File> staged = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        JSONObject manifest = null;
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(stream))) {
            long total = 0;
            byte[] buffer = new byte[16384];
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (manifest != null) throw new IOException();
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                int n;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > MAX_BYTES || data.size() + n > MAX_ENTRY) throw new IOException();
                    data.write(buffer, 0, n);
                }
                String json = data.toString("UTF-8");
                if (entry.getName().equals("manifest.json")) {
                    manifest = new JSONObject(json);
                    continue;
                }
                SavedGame game = GameJson.read(json);
                if (!game.id.matches("[A-Za-z0-9_-]{1,128}") || !ids.add(game.id)
                        || !entry.getName().equals("games/" + game.id + ".json")) throw new IOException();
                validate(game);
                File temp = File.createTempFile("restore", ".tmp", context.getCacheDir());
                staged.add(temp);
                Files.write(temp.toPath(), data.toByteArray());
            }
            if (manifest == null || manifest.getInt("version") != 1
                    || manifest.getInt("count") != staged.size()) throw new IOException();
            SharedPreferences.Editor editor = preferences.edit();
            JSONObject settings = manifest.getJSONObject("settings");
            Iterator<String> keys = settings.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!portable(key)) continue;
                String value = settings.getString(key);
                if (!allowed(key, value)) continue;
                if (key.startsWith("analysis_")) editor.putInt(key, Integer.parseInt(value));
                else editor.putString(key, value);
            }
            int added = 0;
            for (File file : staged) {
                String json = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                if (store.importNew(GameJson.read(json))) added++;
            }
            if (!editor.commit()) throw new IOException();
            return added + "件を復元、重複 " + (staged.size() - added) + "件をスキップしました";
        } finally {
            for (File file : staged) file.delete();
        }
    }

    /** Match encoded moves to legal moves before sending them to JNI, including side branches. */
    static void validate(SavedGame game) throws IOException {
        GameRecord record = game.record;
        Board board = new Board(SfenParser.parse(record.startSfen()));
        try {
            Deque<Iterator<Long>> stack = new ArrayDeque<>();
            GameNode node = record.node(GameRecord.ROOT_ID);
            while (true) {
                PositionAnalysis result = game.analysis.getByNode(node.id());
                if (result != null) {
                    if (!Position.key(board.getSFEN()).equals(Position.key(result.sfen()))) throw new IOException();
                    for (EngineInfo info : result.infos()) {
                        if (Position.line(board.getSFEN(), info.pv()).size() != info.pv().size()) throw new IOException();
                    }
                }
                stack.push(node.childIds().iterator());
                while (!stack.peek().hasNext()) {
                    stack.pop();
                    if (stack.isEmpty()) return;
                    board.pop();
                }
                node = record.node(stack.peek().next());
                LegalMoveList legal = board.legalMoves();
                boolean found = false;
                try {
                    for (int move : legal) if (move == node.move()) { found = true; break; }
                } finally {
                    legal.cleanup();
                }
                if (!found) throw new IOException("invalid move");
                board.push(node.move());
            }
        } finally {
            board.cleanup();
        }
    }
}
