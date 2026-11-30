package com.mygadget.app.utils;

import android.content.Context;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.mygadget.app.R;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Helper terpusat untuk memetakan status pesanan dari server ke label Indonesia + warna tema,
 * format metode pembayaran, serta format tanggal Indonesia yang aman dari nilai tak dikenal.
 */
public final class OrderStatusHelper {

    public static final String STATUS_WAITING = "menunggu_pembayaran";
    public static final String STATUS_PAID = "dibayar";
    public static final String STATUS_SHIPPED = "dikirim";
    public static final String STATUS_DONE = "selesai";
    public static final String STATUS_CANCELLED = "dibatalkan";

    public static final String PAYMENT_TRANSFER_BANK = "transfer_bank";
    public static final String PAYMENT_E_WALLET = "e_wallet";
    public static final String PAYMENT_COD = "cod";

    private OrderStatusHelper() {
    }

    /** Terapkan teks label bahasa Indonesia dan gaya warna badge ke TextView status. */
    public static void applyStatusBadge(@Nullable TextView badgeView, @Nullable String rawStatus) {
        if (badgeView == null) return;
        Context ctx = badgeView.getContext();
        String status = rawStatus != null ? rawStatus.trim() : "";

        switch (status) {
            case STATUS_WAITING:
                badgeView.setText(R.string.order_status_waiting);
                badgeView.setBackgroundResource(R.drawable.bg_badge_warning);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning_text));
                break;
            case STATUS_PAID:
                badgeView.setText(R.string.order_status_paid);
                badgeView.setBackgroundResource(R.drawable.bg_badge_blue);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.primary_navy));
                break;
            case STATUS_SHIPPED:
                badgeView.setText(R.string.order_status_shipped);
                badgeView.setBackgroundResource(R.drawable.bg_badge_blue);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.primary_blue));
                break;
            case STATUS_DONE:
                badgeView.setText(R.string.order_status_done);
                badgeView.setBackgroundResource(R.drawable.bg_badge_success);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.status_success_text));
                break;
            case STATUS_CANCELLED:
                badgeView.setText(R.string.order_status_cancelled);
                badgeView.setBackgroundResource(R.drawable.bg_badge_error);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.status_error_text));
                break;
            default:
                badgeView.setText(status.isEmpty() ? "-" : status);
                badgeView.setBackgroundResource(R.drawable.bg_badge_neutral);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
                break;
        }
    }

    /** Keterangan ramah untuk status selain menunggu_pembayaran (saat tombol aksi disembunyikan). */
    @NonNull
    public static String getFriendlyStatusNote(@NonNull Context ctx, @Nullable String rawStatus) {
        return getFriendlyStatusNote(ctx, rawStatus, null);
    }

    /** Keterangan ramah dengan dukungan asal pelunasan paid_via ("midtrans" / "simulasi" / null). */
    @NonNull
    public static String getFriendlyStatusNote(@NonNull Context ctx, @Nullable String rawStatus, @Nullable String paidVia) {
        String status = rawStatus != null ? rawStatus.trim() : "";
        String via = paidVia != null ? paidVia.trim() : "";
        switch (status) {
            case STATUS_PAID:
                if ("midtrans".equalsIgnoreCase(via)) {
                    return ctx.getString(R.string.order_note_paid_midtrans);
                }
                if ("simulasi".equalsIgnoreCase(via)) {
                    return ctx.getString(R.string.order_note_paid_simulasi);
                }
                return ctx.getString(R.string.order_note_paid);
            case STATUS_SHIPPED:
                return ctx.getString(R.string.order_note_shipped);
            case STATUS_DONE:
                return ctx.getString(R.string.order_note_done);
            case STATUS_CANCELLED:
                return ctx.getString(R.string.order_note_cancelled);
            default:
                return status.isEmpty() ? "-" : status;
        }
    }

    @NonNull
    public static String formatPaymentMethod(@NonNull Context ctx, @Nullable String rawMethod) {
        String method = rawMethod != null ? rawMethod.trim() : "";
        switch (method) {
            case PAYMENT_TRANSFER_BANK:
                return ctx.getString(R.string.payment_transfer_bank);
            case PAYMENT_E_WALLET:
                return ctx.getString(R.string.payment_e_wallet);
            case PAYMENT_COD:
                return ctx.getString(R.string.payment_cod);
            default:
                return method.isEmpty() ? "-" : method;
        }
    }

    /** Format timestamp MySQL ("yyyy-MM-dd HH:mm:ss") ke format Indonesia ("30 Nov 2026, 09:40"). */
    @NonNull
    public static String formatOrderDate(@Nullable String rawDate) {
        if (rawDate == null || rawDate.trim().isEmpty()) {
            return "-";
        }
        String trimmed = rawDate.trim();
        String[] patterns = {"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss"};
        for (String pattern : patterns) {
            try {
                SimpleDateFormat parser = new SimpleDateFormat(pattern, Locale.US);
                Date parsed = parser.parse(trimmed);
                if (parsed != null) {
                    SimpleDateFormat out = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"));
                    return out.format(parsed);
                }
            } catch (ParseException ignored) {
            }
        }
        return trimmed;
    }
}
