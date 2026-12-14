package org.androshogi.shogi;

import java.util.ArrayList;
import java.util.List;

/** Snapshot in SFEN reading order. Pieces are signed PLNSGBRK codes (+8 when promoted). */
public final class Position {
    private final int[][] cells = new int[9][9];
    private final int[][] hands;
    public final int turn;

    public Position(Board board) {
        turn = board.turn();
        hands = new int[][] {board.piecesInHand(0), board.piecesInHand(1)};
        for (int sq = 0; sq < 81; sq++) {
            int piece = board.piece(sq);
            // Native order is PLNSBRGK, SFEN validation uses PLNSGBRK.
            int type = piece & 15;
            if (type == 7) type = 5;
            else if (type == 5 || type == 6 || type == 13 || type == 14) type++;
            cells[sq % 9][8 - sq / 9] = (piece < 16 ? 1 : -1) * type;
        }
    }

    public static String key(String sfen) {
        String[] parts = sfen.trim().split("\\s+");
        return parts[0] + " " + parts[1] + " " + parts[2];
    }

    public int piece(int sq) { return cells[sq % 9][8 - sq / 9]; }
    public int count(int side, Shogi.PieceType type) { return hands[side][type.toHandPieceIndex()]; }
    public int king(int side) {
        for (int sq = 0; sq < 81; sq++) if (piece(sq) == (side == 0 ? 8 : -8)) return sq;
        return -1;
    }

    public boolean attacked(int target, int side) {
        for (int sq = 0; sq < 81; sq++) {
            if (piece(sq) == 0 || (piece(sq) > 0 ? 0 : 1) != side) continue;
            if (attacks(cells, sq % 9, 8 - sq / 9, target % 9, 8 - target / 9)) return true;
        }
        return false;
    }

    public boolean inCheck() { return attacked(king(turn), 1 - turn); }

    /** Resolve untrusted text by matching generated moves before calling native push. */
    public static int resolve(Board board, String usi) {
        LegalMoveList moves = board.legalMoves();
        try {
            for (int move : moves) if (Move.toUSI(move).equals(usi)) return move;
            return Shogi.MOVE_NONE;
        } finally {
            moves.cleanup();
        }
    }

    public static List<Integer> line(String sfen, List<String> pv) {
        Board copy = new Board(sfen);
        List<Integer> result = new ArrayList<>();
        try {
            for (String usi : pv) {
                int move = resolve(copy, usi);
                if (move == Shogi.MOVE_NONE) break;
                result.add(move);
                copy.push(move);
            }
            return result;
        } finally {
            copy.cleanup();
        }
    }

    /** Geometric attacks only, used to reject an already capturable king, not to generate moves. */
    public static boolean attacks(int[][] board, int rank, int file, int toRank, int toFile) {
        if (rank == toRank && file == toFile) return false;
        int piece = board[rank][file];
        int type = Math.abs(piece);
        int dr = toRank - rank;
        int df = toFile - file;
        int forward = piece > 0 ? -1 : 1;
        int relativeRank = dr * forward;
        if (type >= 9 && type <= 12) type = 5; // と・成香・成桂・成銀 use gold attacks.
        switch (type) {
            case 1: return relativeRank == 1 && df == 0;
            case 2: if (relativeRank <= 0 || df != 0) return false; break;
            case 3: return relativeRank == 2 && Math.abs(df) == 1;
            case 4: return (relativeRank == 1 && Math.abs(df) <= 1)
                    || (relativeRank == -1 && Math.abs(df) == 1);
            case 5: return (relativeRank == 1 && Math.abs(df) <= 1)
                    || (dr == 0 && Math.abs(df) == 1) || (relativeRank == -1 && df == 0);
            case 8: return Math.max(Math.abs(dr), Math.abs(df)) == 1;
            case 14: if (Math.abs(dr) + Math.abs(df) == 1) return true; // 馬
            case 6: if (Math.abs(dr) != Math.abs(df)) return false; break;
            case 15: if (Math.abs(dr) == 1 && Math.abs(df) == 1) return true; // 竜
            case 7: if (dr != 0 && df != 0) return false; break;
            default: return false;
        }
        int stepRank = Integer.signum(dr);
        int stepFile = Integer.signum(df);
        for (int r = rank + stepRank, f = file + stepFile; r != toRank || f != toFile;
                r += stepRank, f += stepFile) {
            if (board[r][f] != 0) return false;
        }
        return true;
    }

}
