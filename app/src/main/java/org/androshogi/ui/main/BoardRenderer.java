package org.androshogi.ui.main;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Shared by the record, engine, variation and opening book overlays. */
final class BoardRenderer {
    static int coordinate(float offset, float size, boolean flipped) {
        int cell = Math.min(8, Math.max(0, (int) (offset / size)));
        return flipped ? 8 - cell : cell;
    }

    static void arrow(Canvas canvas, Paint strokePaint, Paint fillPaint, int color,
                      float cellSize, float startX, float startY, float endX, float endY) {
        float arrowLength = (float)Math.hypot(endX - startX, endY - startY);
        if (arrowLength <= 0.0f) {
            // Would divide by zero below; nothing sensible to draw anyway.
            return;
        }
        float ux = (endX - startX) / arrowLength;
        float uy = (endY - startY) / arrowLength;

        // Stop the shaft short of the head so the two do not overlap.
        canvas.drawLine(startX, startY,
                startX + ux * (arrowLength - cellSize * 0.2f),
                startY + uy * (arrowLength - cellSize * 0.2f), strokePaint);

        fillPaint.setColor(color);
        Path triangle = new Path();
        for (int j = 0; j < 3; j++) {
            double theta = 2.0 * Math.PI * j / 3.0;
            double cosTheta = Math.cos(theta) * cellSize * 0.4;
            double sinTheta = Math.sin(theta) * cellSize * 0.4;
            double px = ux * cosTheta - uy * sinTheta + endX;
            double py = ux * sinTheta + uy * cosTheta + endY;
            if (j == 0) {
                triangle.moveTo((float) px, (float) py);
            } else {
                triangle.lineTo((float) px, (float) py);
            }
        }
        triangle.close();
        canvas.drawPath(triangle, fillPaint);
    }

}
