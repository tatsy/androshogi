package org.androshogi.opening;

import org.androshogi.game.GameRecord;
import org.androshogi.shogi.Board;
import org.androshogi.shogi.Move;
import org.androshogi.shogi.Position;
import org.androshogi.shogi.Shogi;

/** Selected route only. Coordinates below are file/rank pairs relative to the owner. */
public final class Opening {
    private static final int RANGING_LIMIT = 32;
    private static final int SILVER_LIMIT = 40;
    private final int[] rightSilver = {Shogi.Square.I3.ordinal(), Shogi.Square.A7.ordinal()};
    private final String[] silverPlans = {"", ""};
    private final boolean[] bishopAdvanced = new boolean[2];
    private int bishopExchangePly;
    private String strategy = "";
    private final String[] styles = {"", ""};
    private final String[] castles = {"", ""};
    private final int[] established = {-1, -1};
    private final boolean[] exchanged = new boolean[2];
    // A right silver retreating from 56 to 67 (54 to 43 for White) can
    // momentarily match the same three squares as a Gangi formation.
    private final int[] leftSilver = {Shogi.Square.I7.ordinal(), Shogi.Square.A3.ordinal()};
    private String common = "";
    private int commonPly;
    private final boolean partial;

    private Opening(boolean partial) { this.partial = partial; }

    public static Opening classify(GameRecord record, int through) {
        Opening result = new Opening(!Position.key(record.startSfen()).equals(Position.key(Shogi.STARTING_SFEN)));
        Board board = new Board(record.startSfen());
        try {
            int limit = Math.min(Math.min(60, through), record.length());
            int strategyPly = Math.min(limit, RANGING_LIMIT);
            for (int ply = 0; ply <= limit; ply++) {
                if (ply > 0) {
                    int move = record.move(ply - 1);
                    result.observeMove(board, move, ply);
                    board.push(move);
                }
                Position position = new Position(board);
                for (int side = 0; side < 2; side++) {
                    result.observeShape(position, side, ply);
                }
                if (ply == strategyPly) result.classifyStrategy(position, ply);
            }
            return result;
        } finally {
            board.cleanup();
        }
    }

    private void observeMove(Board board, int move, int ply) {
        if (Move.isDrop(move)) return;
        int side = board.turn();
        int dest = Move.dest(move);
        if (dest == leftSilver[1 - side]) leftSilver[1 - side] = -1;
        if (Move.source(move) == leftSilver[side]) {
            leftSilver[side] = Move.isProm(move) ? -1 : dest;
        }
        int target = board.piece(dest) & 15;
        int file = dest / 9 + 1;
        int rank = dest % 9 + 1;
        if (side == 1) { file = 10 - file; rank = 10 - rank; }
        int piece = Move.piece(move);
        if (!partial && ply <= SILVER_LIMIT) observeSilver(side, move, file, rank);
        if (piece == 6 && target == 1 && file == 2 && rank == 4 && ply <= 28) {
            exchanged[side] = true;
            if (exchanged[1 - side] && common.isEmpty()) setCommon("相掛かり", ply);
        }
        if (piece == 6 && target == 1 && file == 3 && rank == 4 && exchanged[side]
                && Math.abs(Move.source(move) - dest) == 9) setCommon("横歩取り", ply);
        if (piece == Shogi.PieceType.BISHOP.ordinal()) {
            int home = side == 0 ? Shogi.Square.H8.ordinal() : Shogi.Square.B2.ordinal();
            if (Move.source(move) == home && rank < 8 && target == 0) bishopAdvanced[side] = true;
            if (target == piece && ply <= 24 && bishopExchangePly == 0) {
                bishopExchangePly = ply;
                if (!exchanged[0] && !exchanged[1] && common.isEmpty()) setCommon("角換わり", ply);
            }
        }
    }

    // Follow the original right silver, ignoring drops and later retreats.
    private void observeSilver(int side, int move, int file, int rank) {
        int dest = Move.dest(move);
        if (dest == rightSilver[1 - side]) rightSilver[1 - side] = -1;
        if (Move.source(move) != rightSilver[side]) return;
        rightSilver[side] = Move.isProm(move) ? -1 : dest;
        int fromRank = Move.source(move) % 9 + 1;
        if (side == 1) fromRank = 10 - fromRank;
        if (rank >= fromRank || !silverPlans[side].isEmpty()) return;

        int square = file * 10 + rank;
        if (square == 27) silverPlans[side] = "棒銀";
        else if ("角換わり".equals(common)) {
            if (square == 56) silverPlans[side] = "腰掛け銀";
            if (square == 46) silverPlans[side] = "早繰り銀";
        }
    }

    // Only the static-rook player's original bishop distinguishes the two plans.
    private void classifyStrategy(Position position, int ply) {
        if (partial || ranging(0) == ranging(1) || bishopExchangePly != 0) return;
        int side = ranging(0) ? 1 : 0;
        if (bishopAdvanced[side]) strategy = "持久戦";
        else if (ply == RANGING_LIMIT && at(position, side, 88) == 6) strategy = "急戦";
    }

    private void setCommon(String label, int ply) { common = label; commonPly = ply; }

    private static int at(Position pos, int side, int coordinate) {
        int square = (coordinate / 10 - 1) * 9 + coordinate % 10 - 1;
        return side == 0 ? pos.piece(square) : -pos.piece(80 - square);
    }

    private void observeShape(Position p, int side, int ply) {
        String style = "";
        if (ply <= RANGING_LIMIT) {
            String[] types = {"中飛車", "四間飛車", "三間飛車", "向かい飛車"};
            for (int f = 5; f <= 8; f++) {
                if (at(p, side, f * 10 + 8) == 7) style = types[f - 5];
            }
        }
        int king = p.king(side);
        if (side == 1) king = 80 - king;
        int k = (king / 9 + 1) * 10 + king % 9 + 1;
        boolean yagura = at(p, side, 77) == 4 && at(p, side, 67) == 5;
        // A game imported mid-way has no reliable history of the two silvers.
        int silverSquare = side == 0 ? Shogi.Square.G6.ordinal() : Shogi.Square.C4.ordinal();
        boolean ganki = (partial || leftSilver[side] == silverSquare)
                && at(p, side, 67) == 4 && at(p, side, 78) == 5 && at(p, side, 66) == 1;
        if (style.isEmpty() && !ranging(side)) {
            if (yagura) style = "矢倉";
            else if (ganki) style = "雁木";
        }
        if (!style.isEmpty() && !style.equals(styles[side])) {
            styles[side] = style;
            established[side] = ply;
        }

        String castle = "";
        if ((k == 99 && at(p,side,98) == 2) || (k == 19 && at(p,side,18) == 2)) {
            castle = "穴熊" + complete(at(p,side,k == 99 ? 88 : 28) == 4
                    && at(p,side,k == 99 ? 79 : 39) == 5);
        } else if (k == 28 && at(p,side,27) == 4) {
            if ("棒銀".equals(silverPlans[side])) silverPlans[side] = "";
            castle = "銀冠" + complete(at(p,side,38) == 5 && at(p,side,47) == 5);
        } else if (k == 28 && at(p,side,38) == 4) {
            castle = at(p,side,47) == 5 ? "高美濃" + complete(at(p,side,37) == 3)
                    : "美濃" + complete(at(p,side,49) == 5 && at(p,side,58) == 5);
        } else if (k == 88 && at(p,side,78) == 4) {
            castle = "左美濃" + complete(at(p,side,69) == 5 && at(p,side,58) == 5);
        } else if (yagura) {
            boolean full = at(p,side,78) == 5;
            castle = (full ? "矢倉" : "片矢倉") + complete(full ? k == 88 : k == 78);
        } else if (ganki) {
            castle = "雁木" + complete(k == 79 || k == 69);
        } else if (k == 78 && at(p,side,58) == 5 && at(p,side,79) == 4) {
            castle = "舟囲い" + complete(at(p,side,69) == 5);
        }
        if (!castle.isEmpty()) castles[side] = castle;
    }

    private static String complete(boolean done) { return done ? "" : "（組みかけ）"; }

    private boolean ranging(int side) { return styles[side].endsWith("飛車"); }

    private String styleName(int side) {
        return bishopExchangePly != 0 && ranging(side) ? "角交換振り飛車" : styles[side];
    }

    private String silverPlan(int side) {
        if (ranging(0) || ranging(1) || !"角換わり".equals(common)) {
            return "棒銀".equals(silverPlans[side]) ? "棒銀" : "";
        }
        return silverPlans[side];
    }

    private static String pairedLabel(String black, String white) {
        if (black.isEmpty()) return white.isEmpty() ? "" : "後手" + white;
        if (white.isEmpty()) return "先手" + black;
        if (black.equals(white)) return "相" + black;
        return "先手" + black + "／後手" + white;
    }

    public String label() {
        String name;
        if (!common.isEmpty() && !ranging(0) && !ranging(1)) name = common;
        else if (bishopExchangePly != 0 && ranging(0) && ranging(1)) name = styleName(0);
        else name = pairedLabel(styleName(0), styleName(1));
        String silver = pairedLabel(silverPlan(0), silverPlan(1));
        if (name.isEmpty()) return silver;
        if (!silver.isEmpty()) name += "（" + silver + "）";
        if (!strategy.isEmpty()) name += (ranging(0) ? "（後手" : "（先手") + strategy + "）";
        return name + (partial ? "（途中局面からの推定）" : "");
    }

    public String details() {
        String name = label();
        StringBuilder text = new StringBuilder(name.isEmpty() ? "戦型を判定できません" : name);
        if (!common.isEmpty() && !ranging(0) && !ranging(1)) {
            text.append(name.equals(common) ? "　" : "\n" + common + "成立　").append(commonPly).append("手目");
        }
        for (int side = 0; side < 2; side++) {
            if (styles[side].isEmpty() && castles[side].isEmpty()) continue;
            text.append(side == 0 ? "\n先手　" : "\n後手　");
            if (established[side] >= 0) {
                int ply = established[side];
                if (ranging(side)) ply = Math.max(ply, bishopExchangePly);
                text.append(styleName(side)).append("（").append(ply).append("手目） ");
            }
            if (!castles[side].isEmpty()) text.append("囲い　").append(castles[side]);
        }
        return text.toString();
    }
}
