package org.androshogi.opening;

import static org.junit.Assert.*;
import org.androshogi.game.GameRecord;
import org.androshogi.kifu.KifWriter;
import org.androshogi.kifu.KifParser;
import org.androshogi.shogi.Position;
import org.androshogi.shogi.Shogi;
import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class OpeningTest {
    private GameRecord route(String... usi) {
        GameRecord r = new GameRecord(Shogi.STARTING_SFEN, "B", "W");
        for (int code : Position.line(r.startSfen(), Arrays.asList(usi))) r.playVariation(code);
        assertEquals(usi.length, r.length());
        return r;
    }

    @Test public void classificationUsesObservedHistoryAndBothOrientations() {
        GameRecord r = route("7g7f", "3c3d", "8h2b+", "3a2b");
        assertEquals("", Opening.classify(r, 2).label());
        assertEquals("角換わり", Opening.classify(r, 4).label());
        assertEquals("先手四間飛車", Opening.classify(route("7g7f","3c3d","2h6h"), 3).label());
        assertEquals("後手四間飛車", Opening.classify(route("7g7f","3c3d","2g2f","8b4b"), 4).label());
        assertEquals("", Opening.classify(route("2g2f","8c8d"), 2).label());
    }

    @Test public void bishopExchangeKeepsItsLabelWhenWhiteRetreatsTo43() {
        GameRecord r = route(
                "2g2f", "8c8d", "2f2e", "8d8e", "7g7f", "4a3b", "8h7g", "3c3d", "7i8h", "2b7g+",
                "8h7g", "3a2b", "3i4h", "2b3c", "4g4f", "7a6b", "4h4g", "6c6d", "3g3f", "6b6c",
                "2i3g", "4c4d", "6i7h", "6c5d", "5i6h", "6a5b", "4i4h", "5a4a", "2h2i", "7c7d",
                "9g9f", "1c1d", "1g1f", "9c9d", "6g6f", "5b6c", "4g5f", "5d4c", "6h7i", "3b4b",
                "7i8h", "4a3b", "4f4e", "4d4e", "5f4e", "P*4d", "4e5f", "6c5d", "B*6c", "B*9b",
                "9f9e", "9d9e", "9i9e", "P*9c", "9e9c+", "8a9c", "P*9d", "9b8a", "6c8a+", "8b8a");
        for (int ply : new int[]{10, 38, 40, 60}) {
            Opening result = Opening.classify(r, ply);
            assertEquals("角換わり", result.label());
            assertFalse(result.details(), result.details().contains("雁木"));
        }
    }

    @Test public void rightSilversDoNotMakeGangiOnEitherSide() {
        GameRecord r = route("7g7f", "3c3d", "8h2b+", "3a2b", "6i7h", "4a3b",
                "6g6f", "4c4d", "4g4f", "6c6d", "3i4h", "7a6b", "4h4g", "6b6c",
                "4g5f", "6c5d", "5f6g", "5d4c");
        Opening result = Opening.classify(r, r.length());
        assertEquals("角換わり", result.label());
        assertFalse(result.details(), result.details().contains("雁木"));
    }

    @Test public void leftSilversStillClassifyAsGangi() {
        GameRecord r = route("7g7f", "3c3d", "6g6f", "4c4d", "7i6h", "3a4b",
                "6h6g", "4b4c", "6i7h", "4a3b");
        assertEquals("相雁木", Opening.classify(r, r.length()).label());
    }

    @Test public void openingHeaderRoundTrip() throws Exception {
        GameRecord r = route("7g7f");
        r.setLabels("name", "矢倉");
        assertEquals("矢倉", KifParser.parse(KifWriter.write(r, 0)).opening());
        r.setLabels("", "");
        assertFalse(KifWriter.write(r, 0).contains("戦型："));
    }

    @Test public void bookIgnoresPlyAndKeepsPreviousIndexOnBadImport() throws Exception {
        try (Book b = new Book(android.database.sqlite.SQLiteDatabase.create(null))) {
            String data = "#YANEURAOU-DB2016 1.00\nsfen " + Shogi.STARTING_SFEN.replace(" 1", " 9")
                    + "\n7g7f 3c3d 12 15 50\n";
            assertFalse(b.hasEntries());
            b.register(Shogi.STARTING_SFEN, "2g2f", "personal");
            assertFalse(b.hasEntries());
            assertEquals(1, b.replace(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8))));
            assertTrue(b.hasEntries());
            assertEquals("", b.sourceName());
            assertEquals(1, b.replace(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)), "first.db"));
            try {
                b.replace(new ByteArrayInputStream((data + "bad\n").getBytes(StandardCharsets.UTF_8)), "bad.db");
                fail();
            } catch (IOException expected) { }
            assertTrue(b.hasEntries());
            assertEquals("first.db", b.sourceName());
            GameRecord r = route("2g2f");
            r.seekStart();
            Book.Result result = b.lookup(r, null);
            assertEquals(Arrays.asList("7g7f","3c3d"), result.lines.get(0));
            assertTrue(result.summary.contains("1手目で登録手から外れました"));
            assertEquals(0, r.currentPly());
            r.seek(1);
            assertTrue(b.lookup(r, null).summary.contains("この局面の登録手はありません"));
        }
    }
}
