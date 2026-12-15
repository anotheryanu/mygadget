package com.mygadget.app;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.utils.InsetsHelper;

import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Layar pembayaran Midtrans Snap (Sandbox) berbasis WebView bawaan Android.
 * Hanya membuka redirect_url berawalan https:// yang diberikan oleh backend.
 * Tidak mendeteksi URL "selesai" secara rapuh; sinkronisasi status selalu dijalankan
 * oleh OrderDetailActivity setelah layar ini ditutup.
 */
public class PaymentWebViewActivity extends AppCompatActivity {

    public static final String EXTRA_REDIRECT_URL = "extra_redirect_url";
    public static final String EXTRA_ORDER_ID = "extra_order_id";

    private View rootView;
    private ViewGroup webViewContainer;
    private WebView webView;
    private ProgressBar progressBar;
    private Snackbar activeSnackbar;
    private String redirectUrl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_payment_webview);

        rootView = findViewById(R.id.rootPaymentWebView);
        MaterialToolbar toolbar = findViewById(R.id.toolbarPayment);
        View btnDone = findViewById(R.id.btnPaymentDone);
        progressBar = findViewById(R.id.progressPaymentWeb);
        webViewContainer = findViewById(R.id.webViewContainer);
        webView = findViewById(R.id.webViewPayment);

        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavBarInset(webViewContainer);

        toolbar.setNavigationOnClickListener(v -> finishWithResult());
        btnDone.setOnClickListener(v -> finishWithResult());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finishWithResult();
            }
        });

        String rawUrl = getIntent().getStringExtra(EXTRA_REDIRECT_URL);
        redirectUrl = rawUrl != null ? rawUrl.trim() : "";

        if (!isAllowedHttpsUrl(redirectUrl)) {
            Toast.makeText(this, R.string.payment_invalid_url, Toast.LENGTH_SHORT).show();
            setResult(RESULT_CANCELED);
            finish();
            return;
        }

        configureWebView();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(redirectUrl);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    /** Validasi ketat: hanya izinkan URL HTTPS dengan host yang sah. */
    private static boolean isAllowedHttpsUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        if (!url.toLowerCase(Locale.US).startsWith("https://")) return false;
        Uri uri = Uri.parse(url);
        return "https".equalsIgnoreCase(uri.getScheme())
                && uri.getHost() != null
                && !uri.getHost().trim().isEmpty();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        // Halaman Midtrans Snap berbasis aplikasi web JavaScript dan memerlukan JS + DOM Storage
        // agar pengguna dapat memilih metode pembayaran dan melanjutkan instruksi bayar.
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (isFinishing() || isDestroyed() || progressBar == null) return;
                if (newProgress < 100) {
                    progressBar.setVisibility(View.VISIBLE);
                    progressBar.setProgress(newProgress);
                } else {
                    progressBar.setVisibility(View.GONE);
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return false;
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.US) : "";

                if ("https".equals(scheme) || "http".equals(scheme)) {
                    return false;
                }

                // Skema khusus dompet digital (mis. gojek://, shopeeid://, intent://)
                openExternalScheme(uri);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (isFinishing() || isDestroyed() || progressBar == null) return;
                progressBar.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (isFinishing() || isDestroyed()) return;
                if (request != null && request.isForMainFrame()) {
                    if (progressBar != null) progressBar.setVisibility(View.GONE);
                    showRetrySnackbar();
                }
            }
        });
    }

    private void openExternalScheme(@NonNull Uri uri) {
        String url = uri.toString();
        try {
            Intent intent;
            if ("intent".equalsIgnoreCase(uri.getScheme())) {
                intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            } else {
                intent = new Intent(Intent.ACTION_VIEW, uri);
            }
            startActivity(intent);
        } catch (ActivityNotFoundException | URISyntaxException | SecurityException e) {
            showInfoSnackbar(getString(R.string.payment_external_app_unavailable));
        }
    }

    private void finishWithResult() {
        Intent data = new Intent();
        data.putExtra(EXTRA_ORDER_ID, getIntent().getIntExtra(EXTRA_ORDER_ID, 0));
        setResult(RESULT_OK, data);
        finish();
    }

    private void showInfoSnackbar(String message) {
        if (rootView == null || isFinishing() || isDestroyed()) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootView, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void showRetrySnackbar() {
        if (rootView == null || isFinishing() || isDestroyed()) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootView, R.string.payment_load_error, Snackbar.LENGTH_LONG)
                .setAction(R.string.action_retry, v -> {
                    if (webView != null) {
                        webView.reload();
                    }
                });
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null && activeSnackbar.isShown()) {
            activeSnackbar.dismiss();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(new WebViewClient());
            if (webViewContainer != null) {
                webViewContainer.removeView(webView);
            }
            webView.removeAllViews();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
