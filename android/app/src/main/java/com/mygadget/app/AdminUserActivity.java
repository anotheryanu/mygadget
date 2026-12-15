package com.mygadget.app;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.mygadget.app.adapters.AdminUserAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Admin Kelola User:
 * - GET api/users?page=&limit=&search=&role=
 * - PUT api/users/{id}/role
 * - DELETE api/users/{id}
 */
public class AdminUserActivity extends AppCompatActivity {

    private static final int PAGE_LIMIT = 20;
    private static final long DEBOUNCE_MS = 400L;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private TextInputEditText etSearch;
    private ChipGroup chipGroupRole;
    private TextView tvCount, tvEmptyTitle, tvEmpty;
    private View layoutEmpty, btnRetry;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvUsers;
    private ProgressBar progressBar, progressLoadMore;
    private Snackbar activeSnackbar;

    private int currentAdminId;
    private String currentAdminEmail = "";

    private LinearLayoutManager layoutManager;
    private AdminUserAdapter adapter;
    private final List<Map<String, Object>> users = new ArrayList<>();
    private final Set<Integer> loadedUserIds = new HashSet<>();

    private ApiService apiService;
    private Call<ResponseBody> loadCall;
    private Call<ResponseBody> actionCall;

    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final Runnable searchRunnable = this::refreshUsers;

    private String selectedRole = null; // null = semua, "admin", atau "user"
    private int currentPage = 0;
    private boolean isLoading = false;
    private boolean hasMorePages = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_user);

        MaterialToolbar toolbar = findViewById(R.id.toolbarAdminUsers);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        etSearch = findViewById(R.id.etUserSearch);
        chipGroupRole = findViewById(R.id.chipGroupUserRole);
        tvCount = findViewById(R.id.tvAdminUserCount);
        layoutEmpty = findViewById(R.id.layoutAdminUsersEmpty);
        tvEmptyTitle = findViewById(R.id.tvAdminUsersEmptyTitle);
        tvEmpty = findViewById(R.id.tvAdminUsersEmpty);
        btnRetry = findViewById(R.id.btnAdminUsersRetry);
        swipeRefresh = findViewById(R.id.swipeRefreshAdminUsers);
        rvUsers = findViewById(R.id.rvAdminUsers);
        InsetsHelper.applyBottomNavBarInset(rvUsers);
        progressBar = findViewById(R.id.progressAdminUsers);
        progressLoadMore = findViewById(R.id.progressLoadMoreUsers);

        if (btnRetry != null) {
            btnRetry.setOnClickListener(v -> refreshUsers());
        }

        TokenManager tokenManager = new TokenManager(this);
        currentAdminId = tokenManager.getUserId();
        currentAdminEmail = tokenManager.getUserEmail() != null ? tokenManager.getUserEmail().trim() : "";
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        layoutManager = new LinearLayoutManager(this);
        rvUsers.setLayoutManager(layoutManager);

        adapter = new AdminUserAdapter(users, currentAdminId, currentAdminEmail, new AdminUserAdapter.Listener() {
            @Override
            public void onChangeRole(Map<String, Object> user) {
                showChangeRoleDialog(user);
            }

            @Override
            public void onDelete(Map<String, Object> user) {
                confirmDeleteUser(user);
            }
        });
        rvUsers.setAdapter(adapter);

        swipeRefresh.setColorSchemeResources(R.color.primary_navy);
        swipeRefresh.setOnRefreshListener(this::refreshUsers);

        setupSearchAndFilter();

        rvUsers.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || isLoading || !hasMorePages) return;
                int total = layoutManager.getItemCount();
                int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (total > 0 && lastVisible >= total - 4) {
                    loadUsers(currentPage + 1, false);
                }
            }
        });

        refreshUsers();
    }

    private void setupSearchAndFilter() {
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                searchHandler.removeCallbacks(searchRunnable);
                searchHandler.postDelayed(searchRunnable, DEBOUNCE_MS);
            }
        });

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchHandler.removeCallbacks(searchRunnable);
                hideKeyboard();
                refreshUsers();
                return true;
            }
            return false;
        });

        chipGroupRole.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chipRoleAdmin) {
                selectedRole = "admin";
            } else if (id == R.id.chipRoleUser) {
                selectedRole = "user";
            } else {
                selectedRole = null;
            }
            hideKeyboard();
            refreshUsers();
        });
    }

    private void refreshUsers() {
        currentPage = 0;
        hasMorePages = true;
        loadUsers(1, swipeRefresh != null && swipeRefresh.isRefreshing());
    }

    private void loadUsers(final int requestedPage, final boolean fromPullToRefresh) {
        if (isFinishing() || isDestroyed()) return;
        if (isLoading && requestedPage > 1) return;

        String keyword = etSearch.getText() != null ? etSearch.getText().toString().trim() : "";
        String searchParam = keyword.isEmpty() ? null : keyword;

        if (loadCall != null) loadCall.cancel();
        isLoading = true;
        if (requestedPage == 1) {
            progressLoadMore.setVisibility(View.GONE);
            if (users.isEmpty() && !fromPullToRefresh) {
                showState(UiState.LOADING, null, null);
            } else {
                dismissSnackbar();
                if (!fromPullToRefresh && !users.isEmpty() && !swipeRefresh.isRefreshing()) {
                    swipeRefresh.setRefreshing(true);
                }
            }
        } else {
            progressBar.setVisibility(View.GONE);
            progressLoadMore.setVisibility(View.VISIBLE);
        }

        loadCall = apiService.getUsers(requestedPage, PAGE_LIMIT, searchParam, selectedRole);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                stopLoadingIndicators();

                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> result = ApiUtils.readJson(response.body());
                        if (result != null && result.get("data") instanceof List) {
                            List<Map<String, Object>> data = (List<Map<String, Object>>) result.get("data");

                            int totalUsers = data.size();
                            int responsePage = requestedPage;
                            if (result.get("meta") instanceof Map) {
                                Map<String, Object> meta = (Map<String, Object>) result.get("meta");
                                int metaPage = ApiUtils.getInt(meta, "page");
                                int metaTotalPages = ApiUtils.getInt(meta, "total_pages");
                                totalUsers = ApiUtils.getInt(meta, "total");
                                if (metaPage > 0) responsePage = metaPage;
                                hasMorePages = responsePage < Math.max(0, metaTotalPages);
                            } else {
                                hasMorePages = data.size() >= PAGE_LIMIT;
                            }

                            currentPage = responsePage;

                            if (requestedPage == 1) {
                                users.clear();
                                loadedUserIds.clear();
                                for (Map<String, Object> u : data) {
                                    int id = ApiUtils.getInt(u, "id");
                                    if (id <= 0 || loadedUserIds.add(id)) {
                                        users.add(u);
                                    }
                                }
                                adapter.notifyDataSetChanged();
                            } else {
                                int start = users.size();
                                int added = 0;
                                for (Map<String, Object> u : data) {
                                    int id = ApiUtils.getInt(u, "id");
                                    if (id <= 0 || loadedUserIds.add(id)) {
                                        users.add(u);
                                        added++;
                                    }
                                }
                                if (added > 0) {
                                    adapter.notifyItemRangeInserted(start, added);
                                } else {
                                    hasMorePages = false;
                                }
                            }

                            tvCount.setText(totalUsers + " pengguna ditemukan");
                            tvCount.setVisibility(View.VISIBLE);
                            if (users.isEmpty()) {
                                showState(UiState.EMPTY, "Tidak Ada Pengguna",
                                        "Tidak ada pengguna yang sesuai pencarian atau filter.");
                            } else {
                                showState(UiState.CONTENT, null, null);
                            }
                        } else {
                            handleLoadError(requestedPage, "Gagal Memuat Data",
                                    "Format data pengguna tidak dikenali.", "Gagal memuat data");
                        }
                    } catch (Exception e) {
                        handleLoadError(requestedPage, "Gagal Membaca Data",
                                "Terjadi kendala saat memproses daftar pengguna.", "Gagal membaca data");
                    }
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat pengguna (HTTP " + response.code() + ")");
                    handleLoadError(requestedPage, "Gagal Memuat Pengguna", msg, msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                stopLoadingIndicators();
                handleLoadError(requestedPage, "Koneksi Gagal",
                        "Periksa jaringan Anda lalu coba muat ulang.", "Koneksi gagal");
            }
        });
    }

    private void showState(UiState state, String title, String message) {
        if (isFinishing() || isDestroyed()) return;

        if (state != UiState.LOADING && swipeRefresh != null && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
        if (state == UiState.CONTENT || state == UiState.EMPTY || state == UiState.LOADING) {
            dismissSnackbar();
        }

        progressBar.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        rvUsers.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);
        if (layoutEmpty != null) {
            boolean showOverlay = (state == UiState.EMPTY || state == UiState.ERROR);
            layoutEmpty.setVisibility(showOverlay ? View.VISIBLE : View.GONE);
            if (showOverlay) {
                if (tvEmptyTitle != null && title != null) tvEmptyTitle.setText(title);
                if (tvEmpty != null && message != null) tvEmpty.setText(message);
                if (btnRetry != null) {
                    btnRetry.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
                }
            }
        }
    }

    private void handleLoadError(int failedPage, String title, String detailMessage, String snackbarMessage) {
        if (isFinishing() || isDestroyed()) return;
        if (users.isEmpty()) {
            showState(UiState.ERROR, title, detailMessage);
        } else {
            showState(UiState.CONTENT, null, null);
            showErrorSnackbar(snackbarMessage, () -> {
                if (failedPage <= 1) {
                    refreshUsers();
                } else {
                    loadUsers(failedPage, false);
                }
            });
        }
    }

    private void showErrorSnackbar(String message, Runnable retryAction) {
        View root = findViewById(android.R.id.content);
        if (root == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(root, message, Snackbar.LENGTH_LONG)
                .setAction("Coba Lagi", v -> retryAction.run());
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
    }

    private void stopLoadingIndicators() {
        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
        progressBar.setVisibility(View.GONE);
        progressLoadMore.setVisibility(View.GONE);
    }

    private boolean isSelfAccount(Map<String, Object> user) {
        if (user == null) return false;
        int userId = ApiUtils.getInt(user, "id");
        if (currentAdminId > 0 && userId == currentAdminId) {
            return true;
        }
        String email = ApiUtils.getString(user, "email", "").trim();
        return !currentAdminEmail.isEmpty() && !email.isEmpty()
                && currentAdminEmail.equalsIgnoreCase(email);
    }

    private void showChangeRoleDialog(Map<String, Object> user) {
        if (isSelfAccount(user)) {
            Toast.makeText(this, "Tidak dapat mengubah role akun Anda sendiri", Toast.LENGTH_SHORT).show();
            return;
        }
        int userId = ApiUtils.getInt(user, "id");
        String name = ApiUtils.getString(user, "name", "pengguna ini");
        String currentRole = ApiUtils.getString(user, "role", "user");

        final String[] labels = {"User", "Admin"};
        final String[] values = {"user", "admin"};
        final int[] selectedIndex = {"admin".equalsIgnoreCase(currentRole) ? 1 : 0};

        new AlertDialog.Builder(this)
                .setTitle("Ubah Role — " + name)
                .setSingleChoiceItems(labels, selectedIndex[0], (dialog, which) -> selectedIndex[0] = which)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (dialog, which) -> {
                    String newRole = values[selectedIndex[0]];
                    if (newRole.equalsIgnoreCase(currentRole)) {
                        Toast.makeText(this, "Role tidak berubah", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    updateUserRole(userId, newRole);
                })
                .show();
    }

    private void updateUserRole(int userId, String newRole) {
        progressBar.setVisibility(View.VISIBLE);

        Map<String, Object> body = new HashMap<>();
        body.put("role", newRole);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.updateUserRole(userId, body);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                progressBar.setVisibility(View.GONE);
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    Toast.makeText(AdminUserActivity.this, "Role pengguna berhasil diperbarui", Toast.LENGTH_SHORT).show();
                    refreshUsers();
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(AdminUserActivity.this,
                            ApiUtils.errorMessage(error, "Gagal mengubah role (HTTP " + response.code() + ")"),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                progressBar.setVisibility(View.GONE);
                Toast.makeText(AdminUserActivity.this, "Koneksi gagal, role belum diperbarui", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void confirmDeleteUser(Map<String, Object> user) {
        if (isSelfAccount(user)) {
            Toast.makeText(this, "Tidak dapat menghapus akun Anda sendiri", Toast.LENGTH_SHORT).show();
            return;
        }
        int userId = ApiUtils.getInt(user, "id");
        String name = ApiUtils.getString(user, "name", "pengguna ini");

        new AlertDialog.Builder(this)
                .setTitle("Hapus Pengguna")
                .setMessage("Yakin ingin menghapus akun \"" + name + "\"? Tindakan ini tidak dapat dibatalkan.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (dialog, which) -> deleteUser(userId))
                .show();
    }

    private void deleteUser(int userId) {
        progressBar.setVisibility(View.VISIBLE);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.deleteUser(userId);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                progressBar.setVisibility(View.GONE);
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    Toast.makeText(AdminUserActivity.this, "Pengguna berhasil dihapus", Toast.LENGTH_SHORT).show();
                    refreshUsers();
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(AdminUserActivity.this,
                            ApiUtils.errorMessage(error, "Gagal menghapus pengguna (HTTP " + response.code() + ")"),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                progressBar.setVisibility(View.GONE);
                Toast.makeText(AdminUserActivity.this, "Koneksi gagal, pengguna belum terhapus", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void hideKeyboard() {
        View current = getCurrentFocus();
        if (current == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(current.getWindowToken(), 0);
    }

    @Override
    protected void onDestroy() {
        dismissSnackbar();
        searchHandler.removeCallbacks(searchRunnable);
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
        if (actionCall != null) {
            actionCall.cancel();
            actionCall = null;
        }
        super.onDestroy();
    }
}
