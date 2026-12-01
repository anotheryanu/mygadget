package com.mygadget.app.utils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;

import okhttp3.ResponseBody;

/**
 * Helper parsing JSON mentah dari backend PHP.
 * Server kadang mengembalikan escape '\' di awal body, jadi selalu dibersihkan dulu
 * sebelum di-parse dengan Gson lenient (sesuai aturan proyek).
 */
public final class ApiUtils {

    private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() {}.getType();
    private static final Gson GSON = new GsonBuilder().setLenient().create();

    private ApiUtils() {
    }

    public static Map<String, Object> readJson(ResponseBody body) throws IOException {
        String raw = body.string();
        return parseJsonMap(raw);
    }

    /** Urai string JSON objek menjadi Map dengan membersihkan BOM / backslash pembuka bila ada. */
    public static Map<String, Object> parseJsonMap(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        if (raw.startsWith("\uFEFF")) {
            raw = raw.substring(1);
        }
        if (raw.startsWith("\\")) {
            raw = raw.substring(1);
        }
        return GSON.fromJson(raw, MAP_TYPE);
    }

    /** Serialisasi objek Map/List ke string JSON (mis. untuk meneruskan data lewat Intent extra). */
    public static String toJson(Object value) {
        return GSON.toJson(value);
    }

    public static Map<String, Object> readError(ResponseBody errorBody) {
        if (errorBody == null) return null;
        try {
            return readJson(errorBody);
        } catch (Exception e) {
            return null;
        }
    }

    public static String getString(Map<String, Object> map, String key, String fallback) {
        if (map == null) return fallback;
        Object value = map.get(key);
        return value != null ? value.toString() : fallback;
    }

    public static int getInt(Map<String, Object> map, String key) {
        if (map == null) return 0;
        Object value = map.get(key);
        if (value instanceof Number) return ((Number) value).intValue();
        if (value != null) {
            try {
                return (int) Double.parseDouble(value.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    public static long getLong(Map<String, Object> map, String key) {
        if (map == null) return 0L;
        Object value = map.get(key);
        if (value instanceof Number) return ((Number) value).longValue();
        if (value != null) {
            try {
                return (long) Double.parseDouble(value.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0L;
    }

    public static double getDouble(Map<String, Object> map, String key, double fallback) {
        if (map == null) return fallback;
        Object value = map.get(key);
        if (value instanceof Number) return ((Number) value).doubleValue();
        if (value != null) {
            try {
                return Double.parseDouble(value.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    /** Ambil "message" + detail "errors" agar pesan validasi backend bisa ditampilkan utuh. */
    public static String errorMessage(Map<String, Object> map, String fallback) {
        if (map == null) return fallback;
        String message = getString(map, "message", fallback);
        Object errors = map.get("errors");
        if (errors instanceof Map) {
            StringBuilder detail = new StringBuilder();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) errors).entrySet()) {
                if (detail.length() > 0) detail.append(", ");
                detail.append(entry.getKey()).append(": ").append(entry.getValue());
            }
            if (detail.length() > 0) {
                return message + " (" + detail + ")";
            }
        }
        return message;
    }

    /** Format angka ke Rupiah dengan pola yang sama seperti ProductAdapter & DetailProductActivity. */
    public static String formatRupiah(long amount) {
        Locale localeID = Locale.forLanguageTag("id-ID");
        NumberFormat formatRupiah = NumberFormat.getCurrencyInstance(localeID);
        return formatRupiah.format(amount).replace(",00", "");
    }
}
