package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.HashMap;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Halaman Registrasi Pengguna: POST api/register.
 * Kontrak body backend: name (2-100), email (valid), password (>=8), password_confirmation.
 */
public class RegisterActivity extends AppCompatActivity {

    private TextInputEditText etName, etEmail, etPassword, etConfirmPassword;
    private MaterialButton btnRegister;
    private ProgressBar progressBar;

    private ApiService apiService;
    private Call<ResponseBody> registerCall;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_register);

        MaterialToolbar toolbar = findViewById(R.id.toolbarRegister);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavAndImeInset(findViewById(R.id.scrollRegister));

        etName = findViewById(R.id.etRegName);
        etEmail = findViewById(R.id.etRegEmail);
        etPassword = findViewById(R.id.etRegPassword);
        etConfirmPassword = findViewById(R.id.etRegConfirmPassword);
        btnRegister = findViewById(R.id.btnRegister);
        progressBar = findViewById(R.id.progressRegister);
        TextView tvBackToLogin = findViewById(R.id.tvBackToLogin);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        etConfirmPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                doRegister();
                return true;
            }
            return false;
        });

        btnRegister.setOnClickListener(v -> doRegister());
        tvBackToLogin.setOnClickListener(v -> finish());
    }

    private void doRegister() {
        etName.setError(null);
        etEmail.setError(null);
        etPassword.setError(null);
        etConfirmPassword.setError(null);

        String name = textOf(etName).trim();
        String email = textOf(etEmail).trim();
        String password = textOf(etPassword);
        String confirm = textOf(etConfirmPassword);

        if (name.length() < 2 || name.length() > 100) {
            etName.setError("Nama lengkap harus 2–100 karakter");
            etName.requestFocus();
            return;
        }
        if (email.isEmpty()) {
            etEmail.setError("Email wajib diisi");
            etEmail.requestFocus();
            return;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etEmail.setError("Format email tidak valid");
            etEmail.requestFocus();
            return;
        }
        if (password.length() < 8) {
            etPassword.setError("Password minimal 8 karakter");
            etPassword.requestFocus();
            return;
        }
        if (!password.equals(confirm)) {
            etConfirmPassword.setError("Konfirmasi password tidak cocok");
            etConfirmPassword.requestFocus();
            return;
        }

        setLoading(true);

        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("email", email);
        body.put("password", password);
        body.put("password_confirmation", confirm);

        if (registerCall != null) {
            registerCall.cancel();
        }
        registerCall = apiService.register(body);
        registerCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);

                if (response.isSuccessful() && response.body() != null) {
                    String successMsg = "Registrasi berhasil! Silakan masuk.";
                    try {
                        Map<String, Object> parsed = ApiUtils.readJson(response.body());
                        if (parsed != null && parsed.get("message") != null) {
                            successMsg = parsed.get("message").toString() + ". Silakan masuk.";
                        }
                    } catch (Exception ignored) {
                    }
                    Toast.makeText(RegisterActivity.this, successMsg, Toast.LENGTH_LONG).show();

                    Intent result = new Intent();
                    result.putExtra(LoginActivity.EXTRA_PREFILL_EMAIL, email);
                    setResult(RESULT_OK, result);
                    finish();
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg;
                    if (response.code() == 409) {
                        msg = ApiUtils.getString(error, "message", "Email sudah terdaftar");
                        etEmail.setError(msg);
                        etEmail.requestFocus();
                    } else if (response.code() == 400) {
                        msg = ApiUtils.errorMessage(error, "Data registrasi tidak valid");
                    } else {
                        msg = ApiUtils.errorMessage(error, "Registrasi gagal (HTTP " + response.code() + ")");
                    }
                    Toast.makeText(RegisterActivity.this, msg, Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);
                Toast.makeText(RegisterActivity.this, "Koneksi gagal, periksa jaringan Anda", Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnRegister.setEnabled(!loading);
    }

    private static String textOf(TextInputEditText field) {
        return field.getText() != null ? field.getText().toString() : "";
    }

    @Override
    protected void onDestroy() {
        if (registerCall != null) {
            registerCall.cancel();
            registerCall = null;
        }
        super.onDestroy();
    }
}
