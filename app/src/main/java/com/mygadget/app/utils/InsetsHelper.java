package com.mygadget.app.utils;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.mygadget.app.R;

/**
 * Helper WindowInsets untuk menangani edge-to-edge (wajib aktif pada Android 15+ / targetSdk 35+).
 * Memastikan header berwarna & MaterialToolbar tidak tertimpa jam/ikon status bar,
 * serta konten bawah tidak tertimpa navigation/gesture bar.
 */
public final class InsetsHelper {

    private InsetsHelper() {
    }

    /**
     * Tambahkan tinggi status bar ke paddingTop sebuah header container (wrap_content)
     * tanpa menghilangkan padding bawaan dari XML.
     */
    public static void applyTopStatusBarInset(View view) {
        if (view == null) return;
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(initialLeft, initialTop + bars.top, initialRight, initialBottom);
            return insets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    /**
     * Khusus MaterialToolbar dengan tinggi tetap (?attr/actionBarSize):
     * memperluas tinggi toolbar sebesar status bar + menambahkan paddingTop
     * agar judul & tombol Back tetap berada tepat di tengah area 56dp di bawah status bar.
     */
    public static void applyToolbarStatusBarInset(View toolbar) {
        if (toolbar == null) return;
        final int initialLeft = toolbar.getPaddingLeft();
        final int initialTop = toolbar.getPaddingTop();
        final int initialRight = toolbar.getPaddingRight();
        final int initialBottom = toolbar.getPaddingBottom();
        final ViewGroup.LayoutParams initialLp = toolbar.getLayoutParams();
        final int initialHeight = initialLp != null ? initialLp.height : ViewGroup.LayoutParams.WRAP_CONTENT;

        ViewCompat.setOnApplyWindowInsetsListener(toolbar, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(initialLeft, initialTop + bars.top, initialRight, initialBottom);
            if (initialHeight > 0) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp != null && lp.height != initialHeight + bars.top) {
                    lp.height = initialHeight + bars.top;
                    v.setLayoutParams(lp);
                }
            }
            return insets;
        });
        requestApplyInsetsWhenAttached(toolbar);
    }

    /** Tambahkan tinggi navigation bar ke paddingBottom sebuah view. */
    public static void applyBottomNavBarInset(View view) {
        if (view == null) return;
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
            v.setPadding(initialLeft, initialTop, initialRight, initialBottom + bars.bottom);
            return insets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    /**
     * Tambahkan tinggi navigation bar ATAU keyboard (IME) ke paddingBottom sebuah ScrollView,
     * agar tombol bawah tetap dapat di-scroll dan tidak tertutup keyboard di Android 15+ edge-to-edge.
     */
    public static void applyBottomNavAndImeInset(View view) {
        if (view == null) return;
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.navigationBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(initialLeft, initialTop, initialRight, initialBottom + bars.bottom);
            return insets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    /** Tambahkan tinggi navigation bar ke bottomMargin (cocok untuk FloatingActionButton). */
    public static void applyBottomNavBarMargin(View view) {
        if (view == null || !(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
        ViewGroup.MarginLayoutParams initialLp = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        final int initialBottomMargin = initialLp.bottomMargin;

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            if (lp != null && lp.bottomMargin != initialBottomMargin + bars.bottom) {
                lp.bottomMargin = initialBottomMargin + bars.bottom;
                v.setLayoutParams(lp);
            }
            return insets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    /** Terapkan padding top (status bar) dan bottom (navigation bar) untuk layar penuh (Splash). */
    public static void applySystemBarsPadding(View view) {
        if (view == null) return;
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(
                    initialLeft + bars.left,
                    initialTop + bars.top,
                    initialRight + bars.right,
                    initialBottom + bars.bottom
            );
            return insets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    /**
     * Terapkan padding system bars + keyboard (IME) untuk layar form penuh (Login),
     * sehingga tombol submit tetap dapat dijangkau saat keyboard terbuka.
     */
    public static void applySystemBarsAndImePadding(View view) {
        if (view == null) return;
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout()
                            | WindowInsetsCompat.Type.ime());
            v.setPadding(
                    initialLeft + bars.left,
                    initialTop + bars.top,
                    initialRight + bars.right,
                    initialBottom + bars.bottom
            );
            return insets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    /**
     * Atur warna ikon status bar (jam, baterai, sinyal):
     * - darkIcons = true  -> ikon gelap (untuk header putih / background terang)
     * - darkIcons = false -> ikon putih (untuk header navy / splash gelap)
     * Pada Android 14 ke bawah (API < 35), warna latar status bar ikut diselaraskan
     * agar kontras ikon tetap terjaga.
     */
    @SuppressWarnings("deprecation")
    public static void setDarkStatusBarIcons(Activity activity, boolean darkIcons) {
        if (activity == null || activity.getWindow() == null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            int barColor = ContextCompat.getColor(
                    activity, darkIcons ? R.color.surface_white : R.color.primary_navy);
            activity.getWindow().setStatusBarColor(barColor);
        }
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(darkIcons);
            controller.setAppearanceLightNavigationBars(true);
        }
    }

    private static void requestApplyInsetsWhenAttached(@NonNull View view) {
        if (view.isAttachedToWindow()) {
            ViewCompat.requestApplyInsets(view);
        } else {
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(@NonNull View v) {
                    v.removeOnAttachStateChangeListener(this);
                    ViewCompat.requestApplyInsets(v);
                }

                @Override
                public void onViewDetachedFromWindow(@NonNull View v) {
                }
            });
        }
    }
}
