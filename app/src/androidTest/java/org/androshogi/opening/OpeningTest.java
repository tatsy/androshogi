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
            assertEquals(1,b.replace(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8))));
            try {
                b.replace(new ByteArrayInputStream((data + "bad\n").getBytes(StandardCharsets.UTF_8)));
                fail();
            } catch (IOException expected) { }
            GameRecord r = route("2g2f");
            r.seekStart();
            Book.Result result = b.lookup(r, null);
            assertEquals(Arrays.asList("7g7f","3c3d"), result.lines.get(0));
            assertTrue(result.summary.contains("1手目で登録手から外れました"));
            assertEquals(0, r.currentPly());
        }
    }
}
