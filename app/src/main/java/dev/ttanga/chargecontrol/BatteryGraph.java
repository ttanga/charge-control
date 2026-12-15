package dev.ttanga.chargecontrol;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

final class BatteryGraph extends View {
    private static final int CAPACITY = 120;
    private final List<Float> currents = new ArrayList<>();
    private final List<Integer> socs = new ArrayList<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    BatteryGraph(Context context) { super(context); setBackgroundColor(Color.rgb(29,34,41)); }

    void add(float currentMa, int soc) {
        currents.add(currentMa);
        socs.add(soc);
        if (currents.size() > CAPACITY) { currents.remove(0); socs.remove(0); }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight(), left = 13, right = w - 13;
        float top = 18, bottom = h - 24, height = bottom - top;
        p.setStrokeWidth(1);
        p.setColor(Color.rgb(64,73,82));
        for (int k = 0; k <= 4; k++) {
            float y = top + height * k / 4f;
            canvas.drawLine(left, y, right, y, p);
        }
        p.setTextSize(21);
        p.setColor(Color.rgb(163,173,185));
        canvas.drawText("−600 mA", left + 3, h - 5, p);
        canvas.drawText("+600 mA", right - 110, h - 5, p);
        if (currents.size() < 2) {
            canvas.drawText("Collecting samples…", left + 12, h / 2, p);
            return;
        }
        drawLine(canvas, true, Color.rgb(115,220,160), left, right, top, height);
        drawLine(canvas, false, Color.rgb(245,172,80), left, right, top, height);
    }

    private void drawLine(Canvas c, boolean current, int color, float left, float right, float top, float height) {
        Path path = new Path();
        int count = currents.size();
        for (int i = 0; i < count; i++) {
            float x = left + (right - left) * i / (CAPACITY - 1f);
            float normalized;
            if (current) {
                float ma = Math.max(-600, Math.min(600, currents.get(i)));
                normalized = (600f - ma) / 1200f;
            } else {
                normalized = (100f - socs.get(i)) / 100f;
            }
            float y = top + normalized * height;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        p.setColor(color);
        p.setStrokeWidth(3f);
        p.setStyle(Paint.Style.STROKE);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }
}
