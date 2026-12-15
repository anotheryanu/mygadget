package com.mygadget.app.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;

import java.util.List;
import java.util.Map;

/**
 * Adapter daftar pengguna untuk Admin Kelola User (GET api/users).
 * Menyembunyikan aksi ubah role & hapus untuk akun admin sendiri (ID + fallback email sesi).
 */
public class AdminUserAdapter extends RecyclerView.Adapter<AdminUserAdapter.ViewHolder> {

    public interface Listener {
        void onChangeRole(Map<String, Object> user);

        void onDelete(Map<String, Object> user);
    }

    private final List<Map<String, Object>> users;
    private final int currentAdminId;
    private final String currentAdminEmail;
    private final Listener listener;

    public AdminUserAdapter(List<Map<String, Object>> users,
                            int currentAdminId,
                            String currentAdminEmail,
                            Listener listener) {
        this.users = users;
        this.currentAdminId = currentAdminId;
        this.currentAdminEmail = currentAdminEmail != null ? currentAdminEmail.trim() : "";
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_admin_user, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Map<String, Object> user = users.get(position);
        int userId = ApiUtils.getInt(user, "id");
        String name = ApiUtils.getString(user, "name", "-");
        String email = ApiUtils.getString(user, "email", "-");
        String role = ApiUtils.getString(user, "role", "user");
        boolean isAdmin = "admin".equalsIgnoreCase(role);
        boolean isSelf = isSelfUser(userId, email);

        holder.tvName.setText(name);
        holder.tvEmail.setText(email);
        holder.tvRoleBadge.setText(isAdmin ? "Admin" : "User");

        if (isAdmin) {
            holder.tvRoleBadge.setBackgroundResource(R.drawable.bg_badge_blue);
            holder.tvRoleBadge.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.primary_navy));
        } else {
            holder.tvRoleBadge.setBackgroundResource(R.drawable.bg_badge_success);
            holder.tvRoleBadge.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.status_success_text));
        }

        if (isSelf) {
            holder.layoutActions.setVisibility(View.GONE);
            holder.tvSelfNote.setVisibility(View.VISIBLE);
            holder.btnChangeRole.setOnClickListener(null);
            holder.btnDelete.setOnClickListener(null);
        } else {
            holder.layoutActions.setVisibility(View.VISIBLE);
            holder.tvSelfNote.setVisibility(View.GONE);
            holder.btnChangeRole.setOnClickListener(v -> listener.onChangeRole(user));
            holder.btnDelete.setOnClickListener(v -> listener.onDelete(user));
        }
    }

    private boolean isSelfUser(int userId, String email) {
        if (currentAdminId > 0 && userId == currentAdminId) {
            return true;
        }
        return !currentAdminEmail.isEmpty()
                && email != null
                && currentAdminEmail.equalsIgnoreCase(email.trim());
    }

    @Override
    public int getItemCount() {
        return users != null ? users.size() : 0;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvName, tvEmail, tvRoleBadge, tvSelfNote;
        final View layoutActions;
        final MaterialButton btnChangeRole, btnDelete;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tvUserName);
            tvEmail = itemView.findViewById(R.id.tvUserEmail);
            tvRoleBadge = itemView.findViewById(R.id.tvUserRoleBadge);
            tvSelfNote = itemView.findViewById(R.id.tvSelfAccountNote);
            layoutActions = itemView.findViewById(R.id.layoutUserActions);
            btnChangeRole = itemView.findViewById(R.id.btnChangeUserRole);
            btnDelete = itemView.findViewById(R.id.btnDeleteUser);
        }
    }
}
