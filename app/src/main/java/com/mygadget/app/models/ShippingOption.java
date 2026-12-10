package com.mygadget.app.models;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.mygadget.app.utils.ApiUtils;

import java.util.Map;

/**
 * Model opsi pengiriman dari GET api/shipping/options.
 */
public class ShippingOption {

    private final String code;
    private final String name;
    private final String estimateDays;
    private final long cost;

    public ShippingOption(@NonNull String code,
                          @NonNull String name,
                          @NonNull String estimateDays,
                          long cost) {
        this.code = code;
        this.name = name;
        this.estimateDays = estimateDays;
        this.cost = cost;
    }

    @Nullable
    public static ShippingOption fromMap(@Nullable Map<String, Object> map) {
        if (map == null) return null;
        String code = ApiUtils.getString(map, "code", "").trim();
        if (code.isEmpty()) return null;
        String name = ApiUtils.getString(map, "name", code).trim();
        String estimateDays = ApiUtils.getString(map, "estimate_days", "-").trim();
        long cost = Math.max(0L, ApiUtils.getLong(map, "cost"));
        return new ShippingOption(code, name, estimateDays, cost);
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
}
