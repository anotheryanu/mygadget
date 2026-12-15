package com.mygadget.app.models;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.mygadget.app.utils.ApiUtils;

import java.util.Map;

/**
 * Model opsi pengiriman dari GET api/shipping/options.
 *
 * Revisi 5/6 (RajaOngkir): opsi asli memakai {@code code} berformat "kurir:service"
 * (mis. "jne:REG") dan menyertakan {@code service}, {@code description}, serta
 * {@code source} ("rajaongkir" atau "simulasi"). Semua field baru null-safe.
 */
public class ShippingOption {

    public static final String SOURCE_RAJAONGKIR = "rajaongkir";
    public static final String SOURCE_SIMULASI = "simulasi";

    private final String code;
    private final String name;
    private final String estimateDays;
    private final long cost;
    @Nullable
    private final String service;
    @Nullable
    private final String description;
    @NonNull
    private final String source;

    public ShippingOption(@NonNull String code,
                          @NonNull String name,
                          @NonNull String estimateDays,
                          long cost) {
        this(code, name, estimateDays, cost, null, null, SOURCE_SIMULASI);
    }

    public ShippingOption(@NonNull String code,
                          @NonNull String name,
                          @NonNull String estimateDays,
                          long cost,
                          @Nullable String service,
                          @Nullable String description,
                          @Nullable String source) {
        this.code = code;
        this.name = name;
        this.estimateDays = estimateDays;
        this.cost = cost;
        this.service = service;
        this.description = description;
        this.source = normalizeSource(source);
    }

    @Nullable
    public static ShippingOption fromMap(@Nullable Map<String, Object> map) {
        if (map == null) return null;
        String code = ApiUtils.getString(map, "code", "").trim();
        if (code.isEmpty()) return null;
        String name = ApiUtils.getString(map, "name", code).trim();
        String estimateDays = ApiUtils.getString(map, "estimate_days", "-").trim();
        long cost = Math.max(0L, ApiUtils.getLong(map, "cost"));
        String service = trimToNull(ApiUtils.getString(map, "service", ""));
        String description = trimToNull(ApiUtils.getString(map, "description", ""));
        String source = ApiUtils.getString(map, "source", "");
        return new ShippingOption(code, name, estimateDays, cost, service, description, source);
    }

    @NonNull
    private static String normalizeSource(@Nullable String raw) {
        String value = raw != null ? raw.trim().toLowerCase(java.util.Locale.US) : "";
        return SOURCE_RAJAONGKIR.equals(value) ? SOURCE_RAJAONGKIR : SOURCE_SIMULASI;
    }

    @Nullable
    private static String trimToNull(@Nullable String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @NonNull
    public String getCode() {
        return code;
    }

    @NonNull
    public String getName() {
        return name;
    }

    @NonNull
    public String getEstimateDays() {
        return estimateDays;
    }

    public long getCost() {
        return cost;
    }

    @Nullable
    public String getService() {
        return service;
    }

    @Nullable
    public String getDescription() {
        return description;
    }

    @NonNull
    public String getSource() {
        return source;
    }

    /** True bila tarif berasal dari tabel simulasi (perlu label "Perkiraan"). */
    public boolean isSimulasi() {
        return SOURCE_SIMULASI.equals(source);
    }
}
