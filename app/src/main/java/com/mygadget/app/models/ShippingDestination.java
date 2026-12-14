package com.mygadget.app.models;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.mygadget.app.utils.ApiUtils;

import java.util.Map;

/**
 * Model hasil pencarian tujuan RajaOngkir dari GET api/shipping/destinations.
 * Hanya berisi {@code id} (integer) dan {@code label} (teks tujuan lengkap) sesuai kontrak backend.
 */
public class ShippingDestination {

    private final int id;
    @NonNull
    private final String label;

    public ShippingDestination(int id, @NonNull String label) {
        this.id = id;
        this.label = label;
    }

    @Nullable
    public static ShippingDestination fromMap(@Nullable Map<String, Object> map) {
        if (map == null) return null;
        int id = ApiUtils.getInt(map, "id");
        if (id <= 0) return null;
        String label = ApiUtils.getString(map, "label", "").trim();
        if (label.isEmpty()) return null;
        return new ShippingDestination(id, label);
    }

    public int getId() {
        return id;
    }

    @NonNull
    public String getLabel() {
        return label;
    }

    @NonNull
    @Override
    public String toString() {
        return label;
    }
}
