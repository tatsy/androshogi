package org.androshogi.ui.main;

import org.androshogi.R;
import org.androshogi.shogi.Board;
import org.androshogi.shogi.Move;
import org.androshogi.shogi.Shogi;

import org.androshogi.engine.EngineInfo;
import org.androshogi.engine.EngineUpdateListener;

import org.androshogi.kifu.MoveNotation;

import android.content.Context;
import android.text.Selection;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatTextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Shows the engine's search statistics and its candidate variations. */
public class EngineView extends AppCompatTextView implements EngineUpdateListener {
    /** Number of moves of each variation that is spelled out. */
    private static final int PV_MOVES_SHOWN = 10;

    /** True: scores from black's point of view. False: from the side to move, as the engine reports. */
    private boolean scoreFromBlack = true;
    /**
     * The move that led to the position being shown, so that a first variation
     * move onto the same square reads 同. The engine's board is built from an
     * SFEN and has no history of its own.
     */
    private int previousMove = Shogi.MOVE_NONE;

    public EngineView(Context context, AttributeSet attr) {
        super(context, attr);
    }

    public EngineView(Context context) {
        super(context);
    }

    interface CandidateListener {
        void open(List<List<String>> lines, int selected);
    }

    private CandidateListener candidateListener;

    void setCandidateListener(CandidateListener listener) {
        candidateListener = listener;
        setMovementMethod(new CandidateMovement());
    }

    // Keep the line under the finger even when the next engine update changes the ranking.
    private static final class CandidateMovement extends LinkMovementMethod {
        private ClickableSpan pressed;
        private float x, y;

        @Override public boolean onTouchEvent(TextView view, Spannable text, MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                x = event.getX();
                y = event.getY();
                super.onTouchEvent(view, text, event);
                int start = Selection.getSelectionStart(text);
                int end = Selection.getSelectionEnd(text);
                pressed = null;
                if (start >= 0 && end > start) {
                    ClickableSpan[] links = text.getSpans(start, end, ClickableSpan.class);
                    if (links.length == 1) pressed = links[0];
                }
            } else if (pressed != null) {
                if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN
                        || Math.hypot(event.getX() - x, event.getY() - y)
                        > ViewConfiguration.get(view.getContext()).getScaledTouchSlop()) {
                    pressed = null;
                    Selection.removeSelection(text);
                } else if (action == MotionEvent.ACTION_UP) {
                    ClickableSpan link = pressed;
                    pressed = null;
                    Selection.removeSelection(text);
                    link.onClick(view);
                }
            }
            return true;
        }
    }

    public void setScoreFromBlack(boolean fromBlack) {
        this.scoreFromBlack = fromBlack;
    }

    /** Sets the move that led to the position on screen, or {@link Shogi#MOVE_NONE}. */
    public void setPreviousMove(int move) {
        this.previousMove = move;
        if (getMovementMethod() instanceof CandidateMovement movement) {
            movement.pressed = null;
        }
    }

    @Override
    public void onEngineUpdated(Board board, List<EngineInfo> infos) {
        if (infos.isEmpty()) {
            // A new search has started, or the engine reported nothing at all.
            setText("");
            return;
        }

        SpannableStringBuilder msg = new SpannableStringBuilder();
        appendSearchStatistics(msg, infos.get(0));
        List<List<String>> lines = new ArrayList<>();
        for (EngineInfo info : infos) {
            int start = msg.length();
            msg.append(String.valueOf(info.multipv())).append(": ");
            appendScore(msg, board, info);
            msg.append("　");
            int first = msg.length();
            int end = appendVariation(msg, board, info);
            if (candidateListener != null && end > first) {
                int selected = lines.size();
                lines.add(info.pv());
                int flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE;
                msg.setSpan(new ClickableSpan() {
                    @Override public void onClick(View view) {
                        candidateListener.open(lines, selected);
                    }
                    @Override public void updateDrawState(TextPaint paint) {
                        // Only the first move is highlighted. The entire line is tappable.
                    }
                }, start, msg.length(), flags);
                msg.setSpan(new ForegroundColorSpan(getContext().getColor(R.color.accent_on_surface)),
                        first, end, flags);
                msg.setSpan(new UnderlineSpan(), first, end, flags);
            }
            msg.append("\n");
        }
        setText(msg);
    }

    /** Appends only the statistics the engine actually reported. */
    private void appendSearchStatistics(SpannableStringBuilder msg, EngineInfo info) {
        if (info.depth() != EngineInfo.NO_VALUE) {
            if (info.seldepth() != EngineInfo.NO_VALUE) {
                msg.append(String.format(Locale.JAPANESE, "深さ: %d/%d",
                        info.seldepth(), info.depth()));
            } else {
                msg.append(String.format(Locale.JAPANESE, "深さ: %d", info.depth()));
            }
            msg.append("　");
        }
        if (info.nodes() != EngineInfo.NO_VALUE) {
            msg.append(String.format(Locale.JAPANESE, "ノード数: %dk", info.nodes() / 1000));
            msg.append("　");
        }
        if (info.nps() != EngineInfo.NO_VALUE) {
            msg.append(String.format(Locale.JAPANESE, "(速度: %dk/s)", info.nps() / 1000));
        }
        msg.append("\n");
    }

    private void appendScore(SpannableStringBuilder msg, Board board, EngineInfo info) {
        if (!info.hasScore()) {
            return;
        }
        // The engine scores from the side to move; flip it for black's view if asked.
        int sign = (!scoreFromBlack || board.turn() == Shogi.BLACK) ? 1 : -1;
        int score = info.score() * sign;
        if (!info.isMate()) {
            msg.append(String.format(Locale.JAPANESE, "%d", score));
        } else if (info.isMateWithUnknownPly()) {
            msg.append(score < 0 ? "-詰" : "+詰");
        } else {
            msg.append(String.format(Locale.JAPANESE, "%s詰%d",
                    score < 0 ? "-" : "+", Math.abs(score)));
        }
    }

    private int appendVariation(SpannableStringBuilder msg, Board board, EngineInfo info) {
        int firstEnd = msg.length();
        List<String> pv = info.pv();
        Board copyBoard = board.copy();
        try {
            // The move that led to the position decides whether the first move is 同.
            int previous = previousMove;
            int numShow = Math.min(PV_MOVES_SHOWN, pv.size());
            for (int i = 0; i < numShow; i++) {
                int moveCode = Move.fromUSI(copyBoard, pv.get(i));
                if (moveCode == Shogi.MOVE_NONE) {
                    break;
                }
                msg.append(copyBoard.turn() == Shogi.BLACK ? "☗" : "☖");
                msg.append(MoveNotation.describe(copyBoard, moveCode, previous));
                if (i == 0) firstEnd = msg.length();
                msg.append(" ");
                copyBoard.push(moveCode);
                previous = moveCode;
            }
        } finally {
            // Release the native position right away instead of waiting for GC.
            copyBoard.cleanup();
        }
        return firstEnd;
    }
}
