package org.androshogi.opening;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import org.androshogi.game.GameRecord;
import org.androshogi.kifu.MoveNotation;
import org.androshogi.shogi.Board;
import org.androshogi.shogi.Move;
import org.androshogi.shogi.Position;
import org.androshogi.shogi.Shogi;
import org.androshogi.storage.GameStore;
import org.androshogi.storage.GameSummary;
import org.androshogi.storage.SavedGame;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** Index user-supplied YaneuraOu text on the I/O executor. Never open an imported database as SQLite. */
public final class Book implements AutoCloseable {
    // Settings can close while an import is running. Serialize all book access across screens.
    public static final Executor IO = Executors.newSingleThreadExecutor();
    private final SQLiteDatabase db;
    private static final Pattern USI = Pattern.compile("([1-9][a-i][1-9][a-i]\\+?|[PLNSGBR]\\*[1-9][a-i])");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    public Book(Context context) {
        this(context.openOrCreateDatabase("openings", Context.MODE_PRIVATE, null));
    }

    Book(SQLiteDatabase database) {
        db = database;
        db.execSQL("CREATE TABLE IF NOT EXISTS book (pos TEXT, move TEXT, reply TEXT, score INTEGER,"
                + " depth INTEGER, frequency INTEGER, PRIMARY KEY(pos,move)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE IF NOT EXISTS book_source (name TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS personal (pos TEXT, move TEXT, note TEXT,"
                + " PRIMARY KEY(pos,move)) WITHOUT ROWID");
    }

    public void close() { db.close(); }

    /** An empty database may already exist for personal moves. Older imports have no source name. */
    public boolean hasEntries() {
        try (Cursor c = db.rawQuery("SELECT 1 FROM book LIMIT 1", null)) {
            return c.moveToFirst();
        }
    }

    public String sourceName() {
        try (Cursor c = db.rawQuery("SELECT name FROM book_source LIMIT 1", null)) {
            return c.moveToFirst() ? c.getString(0) : "";
        }
    }

    public int replace(InputStream input) throws IOException {
        return replace(input, "");
    }

    public int replace(InputStream input, String name) throws IOException {
        if (input == null) throw new IOException();
        db.beginTransaction();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
             SQLiteStatement insert = db.compileStatement("INSERT OR REPLACE INTO book VALUES(?,?,?,?,?,?)")) {
            String first = in.readLine();
            if (first == null || !first.replace("\uFEFF", "").trim().equals("#YANEURAOU-DB2016 1.00"))
                throw new IOException("unknown book");
            db.delete("book", null, null);
            String key = null;
            int count = 0;
            String row;
            while ((row = in.readLine()) != null) {
                row = row.trim();
                if (row.isEmpty() || row.startsWith("#") || row.startsWith("//")) continue;
                if (row.startsWith("sfen ")) {
                    String[] f = SPACE.split(row);
                    if (f.length != 5 || !f[2].matches("[bw]") || f[1].split("/").length != 9)
                        throw new IOException("invalid SFEN");
                    key = f[1] + " " + f[2] + " " + f[3];
                    continue;
                }
                String[] f = SPACE.split(row);
                if (key == null || f.length != 5) throw new IOException("invalid entry");
                if (f[0].equals("none") || f[0].equals("resign") || f[0].equals("win")) continue;
                if (!USI.matcher(f[0]).matches()) throw new IOException("invalid move");
                insert.bindString(1, key);
                insert.bindString(2, f[0]);
                insert.bindString(3, USI.matcher(f[1]).matches() ? f[1] : "");
                for (int i = 2; i <= 4; i++) insert.bindLong(i + 2, Long.parseLong(f[i]));
                insert.execute();
                count++;
            }
            if (count == 0) throw new IOException("empty book");
            db.delete("book_source", null, null);
            db.execSQL("INSERT INTO book_source(name) VALUES(?)", new Object[]{name});
            db.setTransactionSuccessful();
            return count;
        } finally {
            db.endTransaction();
        }
    }

    public static final class Result {
        public String summary;
        public final List<String> labels = new ArrayList<>();
        public final List<List<String>> lines = new ArrayList<>();
        public final List<Integer> arrows = new ArrayList<>();
    }

    public Result lookup(GameRecord record, GameStore personal) {
        Board board = new Board(record.startSfen());
        Result result = new Result();
        try {
            String departure = "";
            for (int ply = 0; ply < record.currentPly(); ply++) {
                String played = Move.toUSI(record.move(ply));
                if (personal == null && departure.isEmpty()) {
                    try (Cursor c = moves(board)) {
                        boolean match = false;
                        while (c.moveToNext()) if (played.equals(c.getString(0))) match = true;
                        if (!match && c.getCount() > 0) departure = (ply + 1) + "手目で登録手から外れました";
                    }
                }
                board.push(record.move(ply));
            }
            String sfen = board.getSFEN();
            String next = record.isAtEnd() ? "" : Move.toUSI(record.nextMove());
            if (personal != null) {
                ownMoves(result, personal, board, next);
            } else {
                try (Cursor c = moves(board)) {
                    while (c.moveToNext()) {
                        String move = c.getString(0);
                        String reply = c.getString(1);
                        List<String> line = new ArrayList<>();
                        line.add(move);
                        if (!reply.isEmpty()) line.add(reply);
                        List<Integer> legal = Position.line(sfen, line);
                        if (legal.isEmpty()) continue;
                        line = new ArrayList<>(line.subList(0, legal.size()));
                        Board replay = new Board(sfen);
                        try {
                            for (int code : legal) replay.push(code);
                            while (line.size() < 20) {
                                try (Cursor following = moves(replay)) {
                                    if (!following.moveToFirst()) break;
                                    String usi = following.getString(0);
                                    int code = Position.resolve(replay, usi);
                                    if (code == Shogi.MOVE_NONE) break;
                                    line.add(usi);
                                    replay.push(code);
                                }
                            }
                        } finally { replay.cleanup(); }
                        String description = "評価 " + c.getLong(2) + "　深さ " + c.getLong(3)
                                + "　回数 " + c.getLong(4);
                        append(result, board, line, legal.get(0), next, description);
                    }
                }
                if (departure.isEmpty() && !next.isEmpty() && !result.lines.isEmpty()) {
                    boolean match = false;
                    for (List<String> line : result.lines) if (next.equals(line.get(0))) match = true;
                    if (!match) departure = (record.currentPly() + 1) + "手目で登録手から外れました";
                }
            }
            result.summary = Opening.classify(record, record.currentPly()).details()
                    + (departure.isEmpty() ? "" : "\n" + departure)
                    + (result.lines.isEmpty() ? "\nこの局面の登録手はありません" : "\n候補を選ぶと継ぎ盤で再生できます");
            return result;
        } finally { board.cleanup(); }
    }

    private Cursor moves(Board board) {
        return db.rawQuery("SELECT move,reply,score,depth,frequency FROM book WHERE pos=? "
                + "ORDER BY frequency DESC,score DESC", new String[]{Position.key(board.getSFEN())});
    }

    public void register(String sfen, String move, String note) {
        db.execSQL("INSERT OR REPLACE INTO personal VALUES(?,?,?)",
                new Object[]{Position.key(sfen), move, note});
    }

    private void ownMoves(Result result, GameStore store, Board current, String next) {
        String key = Position.key(current.getSFEN());
        Map<String,Integer> counts = new LinkedHashMap<>();
        Map<String,String> notes = new HashMap<>();
        try (Cursor c = db.rawQuery("SELECT move,note FROM personal WHERE pos=?", new String[]{key})) {
            while (c.moveToNext()) {
                counts.put(c.getString(0), 0);
                notes.put(c.getString(0), c.getString(1));
            }
        }
        for (GameSummary game : store.list()) {
            if (!game.saved) continue;
            SavedGame saved = store.load(game.id);
            if (saved == null) continue;
            GameRecord r = saved.record;
            Board b = new Board(r.startSfen());
            try {
                for (int i = 0; i < r.length(); i++) {
                    if (key.equals(Position.key(b.getSFEN())))
                        counts.merge(Move.toUSI(r.move(i)), 1, Integer::sum);
                    b.push(r.move(i));
                }
            } finally { b.cleanup(); }
        }
        for (String move : counts.keySet()) {
            int code = Position.resolve(current, move);
            if (code != Shogi.MOVE_NONE) append(result, current, Collections.singletonList(move),
                    code, next, "保存済み " + counts.get(move) + "回　" + notes.getOrDefault(move, ""));
        }
    }

    private void append(Result result, Board board, List<String> line, int move, String next, String detail) {
        result.lines.add(line);
        result.arrows.add(move);
        result.labels.add(MoveNotation.describe(board, move, Shogi.MOVE_NONE)
                + (next.equals(line.get(0)) ? "（棋譜の手）" : "") + "\n" + detail);
    }
}
