package com.mygadget.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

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
 * Tab Profil: menampilkan data profil pengguna (GET api/profile),
 * Edit Profil (PUT api/profile), akses Panel Admin (khusus role admin), dan Logout dengan konfirmasi.
 */
public class ProfileFragment extends Fragment {

    private TextView tvName, tvEmail, tvRole, tvProfileError;
    private View rowEditProfile, rowOrderHistory, rowAboutApp, btnAdminMode, dividerAdminMode, btnLogout, layoutProfileError;
    private ProgressBar progressProfile;

    private TokenManager tokenManager;
    private ApiService apiService;
    private Call<ResponseBody> profileCall;
    private Call<ResponseBody> updateProfileCall;

    private String currentName = "";
    private String currentEmail = "";
    private String currentRole = "user";
    private int currentUserId = 0;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile, container, false);
        InsetsHelper.applyTopStatusBarInset(view.findViewById(R.id.headerProfile));

        tokenManager = new TokenManager(requireContext());
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        tvName = view.findViewById(R.id.tvProfileName);
        tvEmail = view.findViewById(R.id.tvProfileEmail);
        tvRole = view.findViewById(R.id.tvProfileRole);
        tvProfileError = view.findViewById(R.id.tvProfileError);
        progressProfile = view.findViewById(R.id.progressProfile);
        layoutProfileError = view.findViewById(R.id.layoutProfileError);
        rowEditProfile = view.findViewById(R.id.rowEditProfile);
        rowOrderHistory = view.findViewById(R.id.rowOrderHistory);
        View rowMyRefunds = view.findViewById(R.id.rowMyRefunds);
        rowAboutApp = view.findViewById(R.id.rowAboutApp);
        btnAdminMode = view.findViewById(R.id.btnAdminMode);
        dividerAdminMode = view.findViewById(R.id.dividerAdminMode);
        btnLogout = view.findViewById(R.id.btnLogout);
        View btnProfileRetry = view.findViewById(R.id.btnProfileRetry);

        // Tampilkan data cache sesi sementara profil dimuat dari server
        currentUserId = tokenManager.getUserId();
        currentName = tokenManager.getUserName();
        currentEmail = tokenManager.getUserEmail();
        currentRole = tokenManager.getUserRole();
        if (!currentName.isEmpty()) tvName.setText(currentName);
        if (!currentEmail.isEmpty()) tvEmail.setText(currentEmail);

        // Default tersembunyi sampai GET /api/profile memverifikasi role admin
        btnAdminMode.setVisibility(View.GONE);
        dividerAdminMode.setVisibility(View.GONE);

        rowEditProfile.setOnClickListener(v -> showEditProfileDialog());
        if (rowOrderHistory != null) {
            rowOrderHistory.setOnClickListener(v -> {
                if (!isAdded()) return;
                startActivity(new Intent(requireActivity(), OrderHistoryActivity.class));
            });
        }
        if (rowMyRefunds != null) {
            rowMyRefunds.setOnClickListener(v -> {
                if (!isAdded()) return;
                startActivity(new Intent(requireActivity(), RefundListActivity.class));
            });
        }
        if (rowAboutApp != null) {
            rowAboutApp.setOnClickListener(v -> showAboutDialog());
        }
        if (btnProfileRetry != null) {
            btnProfileRetry.setOnClickListener(v -> loadProfile());
        }

        btnAdminMode.setOnClickListener(v -> {
            if (!isAdded()) return;
            startActivity(new Intent(requireActivity(), AdminDashboardActivity.class));
        });

        btnLogout.setOnClickListener(v -> showLogoutConfirmation());

        loadProfile();

        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(getActivity(), true);
    }

    private void showAboutDialog() {
        if (!isAdded() || getContext() == null) return;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.app_name)
                .setMessage(getString(R.string.app_tagline)
                        + "\n\nVersi " + BuildConfig.VERSION_NAME)
                .setPositiveButton("Tutup", null)
                .show();
    }

    // ---------------- EDIT PROFIL (PUT api/profile) ----------------

    private void showEditProfileDialog() {
        if (!isAdded() || getContext() == null) return;

        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_edit_profile, null);
        TextInputEditText etName = dialogView.findViewById(R.id.etEditProfileName);
        TextInputEditText etEmail = dialogView.findViewById(R.id.etEditProfileEmail);
        ProgressBar progress = dialogView.findViewById(R.id.progressEditProfile);

        etName.setText(currentName);
        etEmail.setText(currentEmail);

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle("Edit Profil")
                .setView(dialogView)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", null)
                .create();

        dialog.setOnShowListener(d -> {
            Button btnSave = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button btnCancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            btnSave.setOnClickListener(v -> {
                etName.setError(null);
                etEmail.setError(null);

                String newName = etName.getText() != null ? etName.getText().toString().trim() : "";
                String newEmail = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";

                if (newName.length() < 2 || newName.length() > 100) {
                    etName.setError("Nama lengkap harus 2–100 karakter");
                    etName.requestFocus();
                    return;
                }
                if (newEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()) {
                    etEmail.setError("Format email tidak valid");
                    etEmail.requestFocus();
                    return;
                }

                submitProfileUpdate(newName, newEmail, dialog, progress, btnSave, btnCancel, etEmail);
            });
        });

        dialog.show();
    }

    private void submitProfileUpdate(String newName, String newEmail,
                                     AlertDialog dialog, ProgressBar progress,
                                     Button btnSave, Button btnCancel,
                                     TextInputEditText etEmail) {
        if (!isAdded() || apiService == null) return;

        progress.setVisibility(View.VISIBLE);
        btnSave.setEnabled(false);
        btnCancel.setEnabled(false);

        Map<String, Object> body = new HashMap<>();
        body.put("name", newName);
        body.put("email", newEmail);

        if (updateProfileCall != null) {
            updateProfileCall.cancel();
        }
        updateProfileCall = apiService.updateProfile(body);
        updateProfileCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                progress.setVisibility(View.GONE);
                btnSave.setEnabled(true);
                btnCancel.setEnabled(true);

                if (response.code() == 401) {
                    dialog.dismiss();
                    return;
                }

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> map = ApiUtils.readJson(response.body());
                        if (map != null && map.get("data") instanceof Map) {
                            Map<String, Object> user = (Map<String, Object>) map.get("data");
                            applyUserData(user);
                        } else {
                            currentName = newName;
                            currentEmail = newEmail;
                            tvName.setText(currentName);
                            tvEmail.setText(currentEmail);
                            tokenManager.saveUserSession(currentUserId, currentName, currentEmail, currentRole);
                        }
                        toast("Profil berhasil diperbarui");
                        dialog.dismiss();
                    } catch (Exception e) {
                        toast("Gagal membaca respons profil");
                    }
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg;
                    if (response.code() == 409) {
                        msg = ApiUtils.getString(error, "message", "Email sudah digunakan");
                        etEmail.setError(msg);
                        etEmail.requestFocus();
                    } else {
                        msg = ApiUtils.errorMessage(error, "Gagal memperbarui profil (HTTP " + response.code() + ")");
                    }
                    toast(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                progress.setVisibility(View.GONE);
                btnSave.setEnabled(true);
                btnCancel.setEnabled(true);
                toast("Koneksi gagal, profil belum diperbarui");
            }
        });
    }

    // ---------------- LOGOUT ----------------

    private void showLogoutConfirmation() {
        if (!isAdded() || getContext() == null) return;

        new AlertDialog.Builder(requireContext())
                .setTitle("Konfirmasi Logout")
                .setMessage("Apakah Anda yakin ingin keluar dari akun ini?")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Logout", (dialog, which) -> performLogout())
                .show();
    }

    private void performLogout() {
        if (!isAdded()) return;

        if (profileCall != null) {
            profileCall.cancel();
            profileCall = null;
        }
        if (updateProfileCall != null) {
            updateProfileCall.cancel();
            updateProfileCall = null;
        }

        tokenManager.clearToken();
        toast("Berhasil Logout");

        Intent intent = new Intent(requireActivity(), LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        requireActivity().finish();
    }

    // ---------------- MUAT PROFIL ----------------

    private void loadProfile() {
        if (!isAdded() || apiService == null) return;

        if (layoutProfileError != null) layoutProfileError.setVisibility(View.GONE);
        if (progressProfile != null) progressProfile.setVisibility(View.VISIBLE);

        if (profileCall != null) {
            profileCall.cancel();
        }
        profileCall = apiService.getProfile();
        profileCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                if (progressProfile != null) progressProfile.setVisibility(View.GONE);
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> responseMap = ApiUtils.readJson(response.body());
                        if (responseMap != null && responseMap.get("data") instanceof Map) {
                            Map<String, Object> user = (Map<String, Object>) responseMap.get("data");
                            applyUserData(user);
                            if (layoutProfileError != null) layoutProfileError.setVisibility(View.GONE);
                        } else {
                            showProfileError("Format data profil tidak dikenali.");
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                        showProfileError("Gagal membaca data profil.");
                    }
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    showProfileError(ApiUtils.errorMessage(error, "Gagal memuat profil (HTTP " + response.code() + ")"));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                if (progressProfile != null) progressProfile.setVisibility(View.GONE);
                showProfileError("Koneksi gagal, periksa jaringan Anda.");
                toast("Gagal memuat profil");
            }
        });
    }

    private void showProfileError(String message) {
        if (tvProfileError != null) tvProfileError.setText(message);
        if (layoutProfileError != null) layoutProfileError.setVisibility(View.VISIBLE);
    }

    private void applyUserData(Map<String, Object> user) {
        if (!isAdded() || tvName == null) return;

        currentUserId = ApiUtils.getInt(user, "id");
        currentName = ApiUtils.getString(user, "name", "-");
        currentEmail = ApiUtils.getString(user, "email", "-");
        currentRole = ApiUtils.getString(user, "role", "user");

        tokenManager.saveUserSession(currentUserId, currentName, currentEmail, currentRole);

        tvName.setText(currentName);
        tvEmail.setText(currentEmail);

        boolean isAdmin = "admin".equalsIgnoreCase(currentRole);
        tvRole.setText(isAdmin ? "Administrator" : "User");
        btnAdminMode.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        dividerAdminMode.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
    }

    private void toast(String message) {
        Context context = getContext();
        if (context != null) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (profileCall != null) {
            profileCall.cancel();
            profileCall = null;
        }
        if (updateProfileCall != null) {
            updateProfileCall.cancel();
            updateProfileCall = null;
        }
        tvName = null;
        tvEmail = null;
        tvRole = null;
        tvProfileError = null;
        progressProfile = null;
        layoutProfileError = null;
        rowEditProfile = null;
        rowOrderHistory = null;
        rowAboutApp = null;
        btnAdminMode = null;
        dividerAdminMode = null;
        btnLogout = null;
    }
}
