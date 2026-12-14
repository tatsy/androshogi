package org.androshogi.shogi;

import static org.junit.Assert.*;
import org.junit.Test;
import java.util.Arrays;

public class PositionTest {
    @Test public void replayStopsBeforeIllegalMoveAndDoesNotTouchOriginal() {
        Board board = new Board(Shogi.STARTING_SFEN);
        try {
            Position pos = new Position(board);
            assertEquals(Shogi.Square.I5.ordinal(), pos.king(0));
            assertEquals(7, pos.piece(Shogi.Square.H2.ordinal()));
            assertFalse(pos.inCheck());
            assertEquals(2, Position.line(board.getSFEN(), Arrays.asList("7g7f", "3c3d", "invalid")).size());
            assertEquals(Shogi.STARTING_SFEN, board.getSFEN());
        } finally {
            board.cleanup();
        }
    }
}
