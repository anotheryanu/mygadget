package com.mygadget.app.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RatingBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.OrderStatusHelper;

import java.util.List;
import java.util.Map;

/**
 * Adapter daftar ulasan produk.
 * Menampilkan komentar sebagai teks polos (bukan HTML), badge "Ulasanmu" untuk pemilik,
 * tombol Edit/Hapus untuk pemilik, dan tombol Hapus moderasi untuk admin.
 */
public class ReviewAdapter extends RecyclerView.Adapter<ReviewAdapter.ViewHolder> {

    public interface OnReviewActionListener {
        void onEditReview(@NonNull Map<String, Object> review);
        void onDeleteReview(int reviewId);
    }

    private final Context context;
    private final List<Map<String, Object>> reviews;
    private final boolean isAdmin;
    @Nullable
    private final OnReviewActionListener listener;

    public ReviewAdapter(@NonNull Context context,
                         @NonNull List<Map<String, Object>> reviews,
                         boolean isAdmin,
                         @Nullable OnReviewActionListener listener) {
        this.context = context;
        this.reviews = reviews;
        this.isAdmin = isAdmin;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_review, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Map<String, Object> review = reviews.get(position);
        bindReviewView(context, holder, review, isAdmin, listener);
    }

    @Override
    public int getItemCount() {
        return reviews.size();
    }

    /** Dipakai ulang juga untuk merender pratinjau ulasan terbaru di DetailProductActivity. */
    public static void bindReviewView(@NonNull Context context,
                                      @NonNull ViewHolder holder,
                                      @NonNull Map<String, Object> review,
                                      boolean isAdmin,
                                      @Nullable OnReviewActionListener listener) {
        int reviewId = ApiUtils.getInt(review, "id");
        String userName = ApiUtils.getString(review, "user_name", "Pengguna");
        int rating = Math.max(0, Math.min(5, ApiUtils.getInt(review, "rating")));
        String comment = ApiUtils.getString(review, "comment", "").trim();
        String createdAt = ApiUtils.getString(review, "created_at", "");
        boolean isMine = Boolean.TRUE.equals(review.get("is_mine"));

        holder.tvUserName.setText(userName);
        holder.tvMineBadge.setVisibility(isMine ? View.VISIBLE : View.GONE);

        holder.ratingBar.setRating(rating);
        holder.ratingBar.setContentDescription(context.getString(R.string.review_rating_out_of, rating));
        holder.tvDate.setText(OrderStatusHelper.formatOrderDate(createdAt));

        if (!comment.isEmpty()) {
            // Tampilkan komentar sebagai teks biasa (tanpa Html.fromHtml) agar aman terhadap XSS/tag HTML
            holder.tvComment.setText(comment);
            holder.tvComment.setVisibility(View.VISIBLE);
        } else {
            holder.tvComment.setVisibility(View.GONE);
        }

        boolean showEdit = listener != null && isMine && reviewId > 0;
        boolean showDelete = listener != null && (isMine || isAdmin) && reviewId > 0;

        if (showEdit || showDelete) {
            holder.layoutActions.setVisibility(View.VISIBLE);
            if (showEdit) {
                holder.btnEdit.setVisibility(View.VISIBLE);
                holder.btnEdit.setOnClickListener(v -> listener.onEditReview(review));
            } else {
                holder.btnEdit.setVisibility(View.GONE);
                holder.btnEdit.setOnClickListener(null);
            }
            if (showDelete) {
                holder.btnDelete.setVisibility(View.VISIBLE);
                holder.btnDelete.setOnClickListener(v -> listener.onDeleteReview(reviewId));
            } else {
                holder.btnDelete.setVisibility(View.GONE);
                holder.btnDelete.setOnClickListener(null);
            }
        } else {
            holder.layoutActions.setVisibility(View.GONE);
            holder.btnEdit.setOnClickListener(null);
            holder.btnDelete.setOnClickListener(null);
        }
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvUserName;
        final TextView tvMineBadge;
        final RatingBar ratingBar;
        final TextView tvDate;
        final TextView tvComment;
        final View layoutActions;
        final MaterialButton btnEdit;
        final MaterialButton btnDelete;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvUserName = itemView.findViewById(R.id.tvReviewUserName);
            tvMineBadge = itemView.findViewById(R.id.tvReviewMineBadge);
            ratingBar = itemView.findViewById(R.id.ratingBarReviewItem);
            tvDate = itemView.findViewById(R.id.tvReviewDate);
            tvComment = itemView.findViewById(R.id.tvReviewComment);
            layoutActions = itemView.findViewById(R.id.layoutReviewActions);
            btnEdit = itemView.findViewById(R.id.btnReviewEdit);
            btnDelete = itemView.findViewById(R.id.btnReviewDelete);
        }
    }
}
