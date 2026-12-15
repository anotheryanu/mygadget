package com.mygadget.app.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grafik batang pendapatan harian kustom berbasis Canvas bawaan Android (tanpa library).
 * Aman jika seluruh nilai 0 atau data kosong (tanpa pembagian dengan nol), serta
 * otomatis menjarangkan label tanggal pada periode 30 hari agar tidak saling bertumpuk.
 */
public class SimpleBarChartView extends View {

    public static final class BarEntry {
        public final String date;
        public final String shortLabel;
        public final long revenue;
        public final int orders;

        public BarEntry(@NonNull String date, @NonNull String shortLabel, long revenue, int orders) {
            this.date = date;
            this.shortLabel = shortLabel;
            this.revenue = Math.max(0L, revenue);
            this.orders = Math.max(0, orders);
        }
    }

    private final List<BarEntry> entries = new ArrayList<>();
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barZeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint yAxisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private float cornerRadiusPx;
    private float minNonZeroBarPx;
    private float labelPaddingTopPx;
    private float chartPaddingTopPx;
    private float chartPaddingSidePx;
    private float minLabelGapPx;

    public SimpleBarChartView(Context context) {
        super(context);
        init(context);
    }

    public SimpleBarChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SimpleBarChartView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        barPaint.setStyle(Paint.Style.FILL);
        barPaint.setColor(ContextCompat.getColor(context, R.color.primary_navy));

        barZeroPaint.setStyle(Paint.Style.FILL);
        barZeroPaint.setColor(ContextCompat.getColor(context, R.color.border_default));

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(1f));
        gridPaint.setColor(ContextCompat.getColor(context, R.color.border_default));

        labelPaint.setColor(ContextCompat.getColor(context, R.color.text_secondary));
        labelPaint.setTextSize(sp(10f));
        labelPaint.setTextAlign(Paint.Align.CENTER);

        yAxisPaint.setColor(ContextCompat.getColor(context, R.color.text_hint));
        yAxisPaint.setTextSize(sp(10f));
        yAxisPaint.setTextAlign(Paint.Align.LEFT);

        emptyPaint.setColor(ContextCompat.getColor(context, R.color.text_secondary));
        emptyPaint.setTextSize(sp(12.5f));
        emptyPaint.setTextAlign(Paint.Align.CENTER);

        cornerRadiusPx = dp(4f);
        minNonZeroBarPx = dp(4f);
        labelPaddingTopPx = dp(6f);
        chartPaddingTopPx = dp(18f);
        chartPaddingSidePx = dp(4f);
        minLabelGapPx = dp(40f);
    }

    public void setEntries(@Nullable List<BarEntry> newEntries) {
        entries.clear();
        if (newEntries != null) {
            entries.addAll(newEntries);
        }
        updateAccessibilityDescription();
        invalidate();
    }

    private void updateAccessibilityDescription() {
        Context ctx = getContext();
        int count = entries.size();
        if (count == 0) {
            setContentDescription(ctx.getString(R.string.stats_chart_cd_empty, 0));
            return;
        }
        long total = 0L;
        long maxVal = 0L;
        String maxLabel = "";
        for (BarEntry e : entries) {
            total += e.revenue;
            if (e.revenue > maxVal) {
                maxVal = e.revenue;
                maxLabel = e.shortLabel;
            }
        }
        if (maxVal <= 0L) {
            setContentDescription(ctx.getString(R.string.stats_chart_cd_empty, count));
        } else {
            setContentDescription(ctx.getString(
                    R.string.stats_chart_cd_data,
                    count,
                    ApiUtils.formatRupiah(total),
                    ApiUtils.formatRupiah(maxVal),
                    maxLabel
            ));
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        float left = getPaddingLeft() + chartPaddingSidePx;
        float right = width - getPaddingRight() - chartPaddingSidePx;
        float top = getPaddingTop() + chartPaddingTopPx;
        float labelHeight = labelPaint.getTextSize() + labelPaddingTopPx + dp(4f);
        float bottom = height - getPaddingBottom() - labelHeight;

        if (right <= left || bottom <= top) return;

        // Garis dasar & garis bantu tengah/atas
        float midY = top + (bottom - top) * 0.5f;
        canvas.drawLine(left, top, right, top, gridPaint);
        canvas.drawLine(left, midY, right, midY, gridPaint);
        canvas.drawLine(left, bottom, right, bottom, gridPaint);

        int count = entries.size();
        if (count == 0) {
            canvas.drawText(
                    getContext().getString(R.string.stats_chart_empty),
                    (left + right) * 0.5f,
                    midY,
                    emptyPaint
            );
            return;
        }

        long maxRevenue = 0L;
        for (BarEntry e : entries) {
            if (e.revenue > maxRevenue) maxRevenue = e.revenue;
        }

        // Label skala atas (maksimum) bila ada pendapatan
        if (maxRevenue > 0L) {
            canvas.drawText(formatCompactRupiah(maxRevenue), left, top - dp(4f), yAxisPaint);
        }

        float chartWidth = right - left;
        float chartHeight = bottom - top;
        float slotWidth = chartWidth / count;
        float barRatio = count <= 7 ? 0.54f : 0.68f;
        float barWidth = Math.max(dp(2f), slotWidth * barRatio);
        float barRadius = Math.min(cornerRadiusPx, barWidth * 0.5f);

        // Tentukan langkah label X agar tidak saling bertumpuk (khususnya untuk 30 hari)
        int labelStep = 1;
        if (count > 7) {
            labelStep = Math.max(5, (int) Math.ceil(minLabelGapPx / Math.max(1f, slotWidth)));
        }

        float labelY = bottom + labelPaddingTopPx + labelPaint.getTextSize();
        float lastDrawnLabelCenterX = -1000f;

        for (int i = 0; i < count; i++) {
            BarEntry entry = entries.get(i);
            float centerX = left + slotWidth * (i + 0.5f);
            float barLeft = centerX - barWidth * 0.5f;
            float barRight = centerX + barWidth * 0.5f;

            if (maxRevenue > 0L && entry.revenue > 0L) {
                float proportion = (float) entry.revenue / (float) maxRevenue;
                float barH = Math.max(minNonZeroBarPx, proportion * chartHeight);
                barRect.set(barLeft, bottom - barH, barRight, bottom);
                canvas.drawRoundRect(barRect, barRadius, barRadius, barPaint);
            } else {
                // Tanda datar halus saat nilai 0 (hindari pembagian dengan nol)
                barRect.set(barLeft, bottom - dp(2f), barRight, bottom);
                canvas.drawRect(barRect, barZeroPaint);
            }

            boolean isFirstOrStepped = (i % labelStep == 0);
            boolean isLast = (i == count - 1);
            boolean shouldDrawLabel = (count <= 7) || isFirstOrStepped || isLast;
            if (shouldDrawLabel && (count <= 7 || (centerX - lastDrawnLabelCenterX) >= minLabelGapPx)) {
                // Jaga agar label paling kanan/kiri tidak terpotong tepi view
                float textHalf = labelPaint.measureText(entry.shortLabel) * 0.5f;
                float drawX = Math.max(left + textHalf, Math.min(right - textHalf, centerX));
                canvas.drawText(entry.shortLabel, drawX, labelY, labelPaint);
                lastDrawnLabelCenterX = centerX;
            }
        }

        if (maxRevenue == 0L) {
            canvas.drawText(
                    getContext().getString(R.string.stats_chart_empty),
                    (left + right) * 0.5f,
                    midY - dp(4f),
                    emptyPaint
            );
        }
    }

    @NonNull
    private static String formatCompactRupiah(long amount) {
        Locale idLocale = Locale.forLanguageTag("id-ID");
        if (amount >= 1_000_000_000L) {
            return String.format(idLocale, "Rp %.1f M", amount / 1_000_000_000.0);
        }
        if (amount >= 1_000_000L) {
            return String.format(idLocale, "Rp %.1f jt", amount / 1_000_000.0);
        }
        if (amount >= 1_000L) {
            return String.format(idLocale, "Rp %.0f rb", amount / 1_000.0);
        }
        return ApiUtils.formatRupiah(amount);
    }

    private float dp(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private float sp(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, value, getResources().getDisplayMetrics());
    }
}
