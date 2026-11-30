package com.xiaoman.ledger.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Lightweight native chart renderer for locally computed finance tool results. */
public final class FinanceChartView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private JSONObject spec;
    private final int[] palette = new int[]{0xFF2F8061, 0xFF6EA58C, 0xFFE2A45B, 0xFF6689B5,
            0xFFB77A88, 0xFF8E82B8, 0xFF8C9B62, 0xFF9C9C9C};

    public FinanceChartView(Context context) { super(context); init(); }
    public FinanceChartView(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public FinanceChartView(Context context, AttributeSet attrs, int style) { super(context, attrs, style); init(); }

    private void init() {
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setMinimumHeight(220);
    }

    public void setChart(JSONObject data) {
        spec = data;
        setVisibility(data == null ? GONE : VISIBLE);
        invalidate();
    }

    public void clearChart() {
        spec = null;
        setVisibility(GONE);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (spec == null) return;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        canvas.drawColor(0xFFFFFFFF);
        String title = spec.optString("title", "账本分析");
        drawText(canvas, title, 18, 28, 0xFF244536, 16, true);
        String type = spec.optString("chart_type", "line");
        JSONArray labels = spec.optJSONArray("labels");
        JSONArray values = spec.optJSONArray("values");
        if (labels == null || values == null || labels.length() == 0 || values.length() == 0) {
            drawText(canvas, "暂无足够数据", 18, 70, 0xFF777777, 13, false);
            return;
        }
        if ("pie".equals(type)) drawPie(canvas, labels, values, w, h);
        else if ("bar".equals(type)) drawBars(canvas, labels, values, w, h);
        else drawLine(canvas, labels, values, w, h);
    }

    private void drawLine(Canvas c, JSONArray labels, JSONArray values, float w, float h) {
        int n = Math.min(labels.length(), values.length());
        if (n == 0) return;
        float left = 46, right = w - 18, top = 52, bottom = h - 40;
        double max = max(values, n);
        if (max <= 0) max = 1;
        paint.setColor(0xFFE6ECE8); paint.setStrokeWidth(1);
        for (int i = 0; i <= 3; i++) {
            float y = bottom - (bottom - top) * i / 3f;
            c.drawLine(left, y, right, y, paint);
            drawText(c, String.format(Locale.CHINA, "%.0f", max * i / 3), 4, y + 4, 0xFF87948C, 9, false);
        }
        Path path = new Path();
        for (int i = 0; i < n; i++) {
            float x = n == 1 ? (left + right) / 2 : left + (right - left) * i / (n - 1);
            float y = bottom - (float)(values.optDouble(i) / max) * (bottom - top);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        paint.setColor(0xFF2F8061); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3);
        c.drawPath(path, paint); paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < n; i++) {
            float x = n == 1 ? (left + right) / 2 : left + (right - left) * i / (n - 1);
            float y = bottom - (float)(values.optDouble(i) / max) * (bottom - top);
            paint.setColor(0xFF2F8061); c.drawCircle(x, y, 4, paint);
            if (n <= 8 || i % Math.max(1, n / 6) == 0) drawText(c, labels.optString(i), x - 16, h - 15, 0xFF68776F, 9, false);
        }
    }

    private void drawBars(Canvas c, JSONArray labels, JSONArray values, float w, float h) {
        int n = Math.min(Math.min(labels.length(), values.length()), 10);
        double max = max(values, n); if (max <= 0) max = 1;
        float left = 100, right = w - 22, top = 52, row = Math.min(28, (h - 64) / Math.max(1, n));
        for (int i = 0; i < n; i++) {
            float y = top + i * row;
            drawText(c, shorten(labels.optString(i), 12), 8, y + 14, 0xFF68776F, 10, false);
            float bar = (float)(values.optDouble(i) / max) * (right - left);
            paint.setColor(palette[i % palette.length]);
            c.drawRoundRect(left, y, left + Math.max(2, bar), y + 16, 6, 6, paint);
            drawText(c, String.format(Locale.CHINA, "%.0f", values.optDouble(i)), Math.min(left + bar + 5, right - 34), y + 13, 0xFF52635A, 9, false);
        }
    }

    private void drawPie(Canvas c, JSONArray labels, JSONArray values, float w, float h) {
        int n = Math.min(Math.min(labels.length(), values.length()), 8);
        double total = 0; for (int i = 0; i < n; i++) total += Math.max(0, values.optDouble(i));
        if (total <= 0) { drawText(c, "暂无支出数据", 18, 70, 0xFF777777, 13, false); return; }
        float size = Math.min(150, h - 70);
        RectF oval = new RectF(14, 48, 14 + size, 48 + size);
        float start = -90;
        for (int i = 0; i < n; i++) {
            float sweep = (float)(Math.max(0, values.optDouble(i)) / total * 360);
            paint.setColor(palette[i % palette.length]);
            c.drawArc(oval, start, sweep, true, paint);
            start += sweep;
            float y = 62 + i * 22;
            paint.setColor(palette[i % palette.length]); c.drawRoundRect(size + 32, y - 9, size + 44, y + 3, 3, 3, paint);
            String label = shorten(labels.optString(i), 10) + "  " + String.format(Locale.CHINA, "%.0f%%", values.optDouble(i) * 100 / total);
            drawText(c, label, size + 50, y + 1, 0xFF52635A, 11, false);
        }
    }

    private double max(JSONArray values, int n) {
        double result = 0;
        for (int i = 0; i < n; i++) result = Math.max(result, values.optDouble(i));
        return result;
    }

    private String shorten(String value, int max) {
        return value.length() > max ? value.substring(0, max - 1) + "…" : value;
    }

    private void drawText(Canvas c, String value, float x, float y, int color, float size, boolean bold) {
        paint.setColor(color); paint.setTextSize(size);
        paint.setTypeface(bold ? android.graphics.Typeface.create("sans-serif-medium", 0)
                : android.graphics.Typeface.create("sans-serif", 0));
        paint.setStyle(Paint.Style.FILL);
        c.drawText(value == null ? "" : value, x, y, paint);
    }
}
