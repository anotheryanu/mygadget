package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.models.ApiResponse;
import com.mygadget.app.models.LoginRequest;
import com.mygadget.app.models.LoginResponse;
import com.mygadget.app.models.User;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.lang.reflect.Type;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class LoginActivity extends AppCompatActivity {

    public static final String EXTRA_PREFILL_EMAIL = "prefill_email";

    private TextInputEditText etEmail, etPassword;
    private MaterialButton btnLogin;
    private ProgressBar progressBar;
    private TokenManager tokenManager;
    private ApiService apiService;
    private Call<ResponseBody> loginCall;

    private final ActivityResultLauncher<Intent> registerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    String registeredEmail = result.getData().getStringExtra(EXTRA_PREFILL_EMAIL);
                    if (registeredEmail != null && !registeredEmail.trim().isEmpty()) {
                        etEmail.setText(registeredEmail.trim());
                        etPassword.requestFocus();
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applySystemBarsAndImePadding(findViewById(R.id.rootLogin));

        tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        progressBar = findViewById(R.id.progressBar);
        TextView tvRegister = findViewById(R.id.tvRegister);

        String prefillEmail = getIntent().getStringExtra(EXTRA_PREFILL_EMAIL);
        if (prefillEmail != null && !prefillEmail.trim().isEmpty()) {
            etEmail.setText(prefillEmail.trim());
        }

        etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                doLogin();
                return true;
            }
            return false;
        });

        btnLogin.setOnClickListener(v -> doLogin());

        tvRegister.setOnClickListener(v ->
                registerLauncher.launch(new Intent(LoginActivity.this, RegisterActivity.class)));
    }

    private void doLogin() {
        etEmail.setError(null);
        etPassword.setError(null);

        String email = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
        String password = etPassword.getText() != null ? etPassword.getText().toString() : "";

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
        if (password.trim().isEmpty()) {
            etPassword.setError("Password wajib diisi");
            etPassword.requestFocus();
            return;
        }

        progressBar.setVisibility(View.VISIBLE);
        btnLogin.setEnabled(false);

        LoginRequest request = new LoginRequest(email, password);
        if (loginCall != null) {
            loginCall.cancel();
        }
        loginCall = apiService.login(request);

        loginCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                progressBar.setVisibility(View.GONE);
                btnLogin.setEnabled(true);

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        // Ambil teks mentah tanpa mencetak ke log karena mengandung JWT
                        String rawJson = response.body().string();
                        if (rawJson.startsWith("\uFEFF")) {
                            rawJson = rawJson.substring(1);
                        }
                        if (rawJson.startsWith("\\")) {
                            rawJson = rawJson.substring(1);
                        }

                        Type type = new TypeToken<ApiResponse<LoginResponse>>() {}.getType();
                        Gson gson = new GsonBuilder().setLenient().create();
                        ApiResponse<LoginResponse> apiResponse = gson.fromJson(rawJson, type);

                        if (apiResponse != null && apiResponse.isStatus()
                                && apiResponse.getData() != null
                                && apiResponse.getData().getToken() != null
                                && !apiResponse.getData().getToken().trim().isEmpty()) {
                            String token = apiResponse.getData().getToken();
                            tokenManager.saveToken(token);

                            // Simpan informasi akun & role dari respons autentikasi backend
                            User user = apiResponse.getData().getUser();
                            String role = "user";
                            if (user != null) {
                                role = user.getRole() != null ? user.getRole() : "user";
                                tokenManager.saveUserSession(
                                        user.getId(),
                                        user.getName(),
                                        user.getEmail(),
                                        role
                                );
                            }

                            Toast.makeText(LoginActivity.this, "Login Berhasil!", Toast.LENGTH_SHORT).show();
                            Class<?> destination = "admin".equalsIgnoreCase(role)
                                    ? AdminDashboardActivity.class
                                    : MainActivity.class;
                            Intent intent = new Intent(LoginActivity.this, destination);
                            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            startActivity(intent);
                            finish();
                        } else {
                            String msg = apiResponse != null && apiResponse.getMessage() != null
                                    ? apiResponse.getMessage()
                                    : "Login gagal";
                            Toast.makeText(LoginActivity.this, msg, Toast.LENGTH_LONG).show();
                        }
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) {
                            Log.e("LOGIN_ERROR", "Gagal parsing respons login");
                        }
                        Toast.makeText(LoginActivity.this, "Format data server tidak valid", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String message;
                    if (response.code() == 401) {
                        message = ApiUtils.getString(error, "message", "Email atau password salah");
                    } else if (response.code() == 400) {
                        message = ApiUtils.errorMessage(error, "Data login tidak valid");
                    } else {
                        message = ApiUtils.errorMessage(error, "Login gagal (HTTP " + response.code() + ")");
                    }
                    Toast.makeText(LoginActivity.this, message, Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                progressBar.setVisibility(View.GONE);
                btnLogin.setEnabled(true);
                Toast.makeText(LoginActivity.this, "Koneksi gagal, periksa jaringan Anda", Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (loginCall != null) {
            loginCall.cancel();
            loginCall = null;
        }
        super.onDestroy();
    }
}
