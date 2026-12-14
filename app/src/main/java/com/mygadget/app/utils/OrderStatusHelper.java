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

    public static final String REFUND_STATUS_PENDING = "diajukan";
    public static final String REFUND_STATUS_APPROVED = "disetujui";
    public static final String REFUND_STATUS_REJECTED = "ditolak";

    public static final String REFUND_REASON_DEFECT = "cacat_produk";
    public static final String REFUND_REASON_SHIPPING_DAMAGE = "rusak_pengiriman";
    public static final String REFUND_REASON_WRONG_ITEM = "salah_barang";
    public static final String REFUND_REASON_OTHER = "lainnya";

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

    /** Label bahasa Indonesia untuk status pesanan; status tak dikenal ditampilkan apa adanya. */
    @NonNull
    public static String getStatusLabel(@NonNull Context ctx, @Nullable String rawStatus) {
        String status = rawStatus != null ? rawStatus.trim() : "";
        switch (status) {
            case STATUS_WAITING:
                return ctx.getString(R.string.order_status_waiting);
            case STATUS_PAID:
                return ctx.getString(R.string.order_status_paid);
            case STATUS_SHIPPED:
                return ctx.getString(R.string.order_status_shipped);
            case STATUS_DONE:
                return ctx.getString(R.string.order_status_done);
            case STATUS_CANCELLED:
                return ctx.getString(R.string.order_status_cancelled);
            default:
                return status.isEmpty() ? "-" : status;
        }
    }

    /** Label pelaku perubahan status (pelanggan / admin / sistem) untuk timeline. */
    @NonNull
    public static String formatActorRole(@NonNull Context ctx, @Nullable String rawActor) {
        String actor = rawActor != null ? rawActor.trim().toLowerCase(Locale.US) : "";
        switch (actor) {
            case "pelanggan":
                return ctx.getString(R.string.order_actor_customer);
            case "admin":
                return ctx.getString(R.string.order_actor_admin);
            case "sistem":
                return ctx.getString(R.string.order_actor_system);
            default:
                return actor;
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

    // ---------------- RajaOngkir (Revisi 6) ----------------

    public static final String SHIPPING_SOURCE_RAJAONGKIR = "rajaongkir";
    public static final String SHIPPING_SOURCE_SIMULASI = "simulasi";

    /**
     * Ubah estimasi dari RajaOngkir (bahasa Inggris, mis. "2-3 day" / "1 days" / "2-3 day(s)")
     * menjadi bahasa Indonesia ("2-3 hari"). Teks yang sudah berbahasa Indonesia dibiarkan.
     * Null / kosong menjadi "-".
     */
    @NonNull
    public static String formatShippingEtd(@Nullable String rawEtd) {
        if (rawEtd == null) return "-";
        String etd = rawEtd.trim();
        if (etd.isEmpty()) return "-";

        // Samakan bentuk: "day", "days", "day(s)" -> "hari"; "hour(s)" -> "jam".
        String normalized = etd.replaceAll("(?i)\\bday\\(s\\)", "hari")
                .replaceAll("(?i)\\bdays\\b", "hari")
                .replaceAll("(?i)\\bday\\b", "hari")
                .replaceAll("(?i)\\bhour\\(s\\)", "jam")
                .replaceAll("(?i)\\bhours\\b", "jam")
                .replaceAll("(?i)\\bhour\\b", "jam")
                .replaceAll("(?i)\\bweeks?\\b", "minggu")
                .replaceAll("\\s+", " ")
                .trim();
        return normalized.isEmpty() ? "-" : normalized;
    }

    /** Label sumber ongkir: "Tarif RajaOngkir" atau "Tarif perkiraan". */
    @NonNull
    public static String getShippingSourceLabel(@NonNull Context ctx, @Nullable String rawSource) {
        String source = rawSource != null ? rawSource.trim().toLowerCase(Locale.US) : "";
        return SHIPPING_SOURCE_RAJAONGKIR.equals(source)
                ? ctx.getString(R.string.shipping_source_rajaongkir)
                : ctx.getString(R.string.shipping_source_simulasi);
    }

    /** True bila opsi/pesanan memakai tarif asli RajaOngkir. */
    public static boolean isRajaOngkirSource(@Nullable String rawSource) {
        return rawSource != null && SHIPPING_SOURCE_RAJAONGKIR.equalsIgnoreCase(rawSource.trim());
    }

    /**
     * Nama kurir untuk ditampilkan. Bila nama sudah memuat layanan (mis. "JNE REG") cukup pakai itu;
     * bila belum dan layanan tersedia, gabungkan menjadi "JNE REG".
     */
    @NonNull
    public static String formatCourierWithService(@Nullable String courierName,
                                                  @Nullable String service) {
        String name = courierName != null ? courierName.trim() : "";
        String svc = service != null ? service.trim() : "";
        if (name.isEmpty()) return svc.isEmpty() ? "-" : svc;
        if (svc.isEmpty()) return name;
        if (name.toUpperCase(Locale.US).contains(svc.toUpperCase(Locale.US))) return name;
        return name + " " + svc;
    }

    /** Format berat dalam gram menjadi label singkat Indonesia ("500 g", "1 kg", "2,4 kg"). */
    @NonNull
    public static String formatWeight(int weightGram) {
        if (weightGram <= 0) {
            return "-";
        }
        if (weightGram < 1000) {
            return weightGram + " g";
        }
        if (weightGram % 1000 == 0) {
            return (weightGram / 1000) + " kg";
        }
        Locale localeID = Locale.forLanguageTag("id-ID");
        if (weightGram % 100 == 0) {
            return String.format(localeID, "%.1f kg", weightGram / 1000.0);
        }
        return String.format(localeID, "%.2f kg", weightGram / 1000.0);
    }

    /** Validasi nomor resi: 8-30 karakter, hanya huruf, angka, dan tanda minus. */
    public static boolean isValidTrackingNumber(@Nullable String raw) {
        if (raw == null) return false;
        String trimmed = raw.trim();
        return trimmed.matches("^[A-Za-z0-9-]{8,30}$");
    }

    /** Terapkan label & warna badge untuk status refund (diajukan=kuning, disetujui=hijau, ditolak=merah). */
    public static void applyRefundStatusBadge(@Nullable TextView badgeView, @Nullable String rawStatus) {
        if (badgeView == null) return;
        Context ctx = badgeView.getContext();
        String status = rawStatus != null ? rawStatus.trim().toLowerCase(Locale.US) : "";

        switch (status) {
            case REFUND_STATUS_PENDING:
                badgeView.setText(R.string.refund_status_pending);
                badgeView.setBackgroundResource(R.drawable.bg_badge_warning);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning_text));
                break;
            case REFUND_STATUS_APPROVED:
                badgeView.setText(R.string.refund_status_approved);
                badgeView.setBackgroundResource(R.drawable.bg_badge_success);
                badgeView.setTextColor(ContextCompat.getColor(ctx, R.color.status_success_text));
                break;
            case REFUND_STATUS_REJECTED:
                badgeView.setText(R.string.refund_status_rejected);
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

    /** Label bahasa Indonesia untuk status refund. */
    @NonNull
    public static String getRefundStatusLabel(@NonNull Context ctx, @Nullable String rawStatus) {
        String status = rawStatus != null ? rawStatus.trim().toLowerCase(Locale.US) : "";
        switch (status) {
            case REFUND_STATUS_PENDING:
                return ctx.getString(R.string.refund_status_pending);
            case REFUND_STATUS_APPROVED:
                return ctx.getString(R.string.refund_status_approved);
            case REFUND_STATUS_REJECTED:
                return ctx.getString(R.string.refund_status_rejected);
            default:
                return status.isEmpty() ? "-" : status;
        }
    }

    /** Label bahasa Indonesia untuk alasan refund dari enum backend. */
    @NonNull
    public static String formatRefundReason(@NonNull Context ctx, @Nullable String rawReason) {
        String reason = rawReason != null ? rawReason.trim().toLowerCase(Locale.US) : "";
        switch (reason) {
            case REFUND_REASON_DEFECT:
                return ctx.getString(R.string.refund_reason_defect);
            case REFUND_REASON_SHIPPING_DAMAGE:
                return ctx.getString(R.string.refund_reason_shipping_damage);
            case REFUND_REASON_WRONG_ITEM:
                return ctx.getString(R.string.refund_reason_wrong_item);
            case REFUND_REASON_OTHER:
                return ctx.getString(R.string.refund_reason_other);
            default:
                return reason.isEmpty() ? "-" : reason;
        }
    }
}
