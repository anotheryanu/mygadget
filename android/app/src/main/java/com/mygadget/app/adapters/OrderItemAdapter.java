package com.mygadget.app.adapters;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.mygadget.app.DetailProductActivity;
import com.mygadget.app.R;
import com.mygadget.app.ReviewFormActivity;
import com.mygadget.app.utils.ApiUtils;

import java.util.List;
import java.util.Map;

/**
 * Adapter daftar item produk pada layar Detail Pesanan.
 * Aman untuk item yang produknya sudah dihapus dari katalog (product_id == null):
 * tetap menampilkan nama salinan, gambar placeholder jika kosong, catatan halus, dan non-klik.
 */
public class OrderItemAdapter extends RecyclerView.Adapter<OrderItemAdapter.ViewHolder> {

    public interface OnReviewItemClickListener {
        void onReviewItemClick(int productId, @NonNull String productName);
    }

    private final Context context;
    private final List<Map<String, Object>> items;
    private final int selectableBgResId;
    private boolean allowReview = false;
    @Nullable
    private OnReviewItemClickListener reviewClickListener;

    public OrderItemAdapter(Context context, List<Map<String, Object>> items) {
        this.context = context;
        this.items = items;
        TypedValue outValue = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);
        this.selectableBgResId = outValue.resourceId;
    }

    public void setAllowReview(boolean allowReview) {
        this.allowReview = allowReview;
    }

    public void setOnReviewItemClickListener(@Nullable OnReviewItemClickListener listener) {
        this.reviewClickListener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_order_product, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Map<String, Object> item = items.get(position);

        Object rawPid = item.get("product_id");
        int productId = rawPid != null ? ApiUtils.getInt(item, "product_id") : 0;
        String productName = ApiUtils.getString(item, "product_name", "-");
        int quantity = ApiUtils.getInt(item, "quantity");
        long unitPrice = ApiUtils.getLong(item, "unit_price");
        long subtotal = ApiUtils.getLong(item, "subtotal");
        String imageUrl = ApiUtils.getString(item, "image_url", "");

        holder.tvName.setText(productName);
        holder.tvQtyPrice.setText(context.getString(
                R.string.orders_qty_price, quantity, ApiUtils.formatRupiah(unitPrice)));
        holder.tvSubtotal.setText(ApiUtils.formatRupiah(subtotal));

        int refundedQty = ApiUtils.getInt(item, "refunded_qty");
        int pendingQty = ApiUtils.getInt(item, "pending_qty");
        if (holder.tvRefundNote != null) {
            if (refundedQty > 0 && pendingQty > 0) {
                holder.tvRefundNote.setText(
                        context.getString(R.string.order_item_refunded_qty, refundedQty)
                                + " · "
                                + context.getString(R.string.order_item_pending_qty, pendingQty));
                holder.tvRefundNote.setVisibility(View.VISIBLE);
            } else if (refundedQty > 0) {
                holder.tvRefundNote.setText(context.getString(R.string.order_item_refunded_qty, refundedQty));
                holder.tvRefundNote.setVisibility(View.VISIBLE);
            } else if (pendingQty > 0) {
                holder.tvRefundNote.setText(context.getString(R.string.order_item_pending_qty, pendingQty));
                holder.tvRefundNote.setVisibility(View.VISIBLE);
            } else {
                holder.tvRefundNote.setVisibility(View.GONE);
            }
        }

        if (canLoadImage(context)) {
            if (!imageUrl.trim().isEmpty()) {
                Glide.with(context)
                        .load(imageUrl)
                        .placeholder(R.drawable.ic_image_placeholder)
                        .error(R.drawable.ic_image_placeholder)
                        .centerCrop()
                        .into(holder.imgProduct);
            } else {
                Glide.with(context).clear(holder.imgProduct);
                holder.imgProduct.setImageResource(R.drawable.ic_image_placeholder);
            }
        }

        if (productId > 0) {
            holder.tvDeletedNote.setVisibility(View.GONE);
            holder.itemView.setBackgroundResource(selectableBgResId);
            holder.itemView.setClickable(true);
            holder.itemView.setFocusable(true);
            holder.itemView.setOnClickListener(v -> {
                Intent intent = new Intent(context, DetailProductActivity.class);
                intent.putExtra("product_id", productId);
                context.startActivity(intent);
            });
            if (allowReview && holder.btnReview != null) {
                holder.btnReview.setVisibility(View.VISIBLE);
                holder.btnReview.setOnClickListener(v -> {
                    if (reviewClickListener != null) {
                        reviewClickListener.onReviewItemClick(productId, productName);
                    } else {
                        Intent intent = new Intent(context, ReviewFormActivity.class);
                        intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_ID, productId);
                        intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_NAME, productName);
                        context.startActivity(intent);
                    }
                });
            } else if (holder.btnReview != null) {
                holder.btnReview.setVisibility(View.GONE);
                holder.btnReview.setOnClickListener(null);
            }
        } else {
            holder.tvDeletedNote.setVisibility(View.VISIBLE);
            holder.itemView.setBackground(null);
            holder.itemView.setOnClickListener(null);
            holder.itemView.setClickable(false);
            holder.itemView.setFocusable(false);
            if (holder.btnReview != null) {
                holder.btnReview.setVisibility(View.GONE);
                holder.btnReview.setOnClickListener(null);
            }
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static boolean canLoadImage(Context ctx) {
        if (ctx instanceof Activity) {
            Activity activity = (Activity) ctx;
            return !activity.isFinishing() && !activity.isDestroyed();
        }
        return ctx != null;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgProduct;
        final TextView tvName;
        final TextView tvQtyPrice;
        final TextView tvDeletedNote;
        final TextView tvRefundNote;
        final TextView tvSubtotal;
        final MaterialButton btnReview;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            imgProduct = itemView.findViewById(R.id.imgOrderItem);
            tvName = itemView.findViewById(R.id.tvOrderItemName);
            tvQtyPrice = itemView.findViewById(R.id.tvOrderItemQtyPrice);
            tvDeletedNote = itemView.findViewById(R.id.tvOrderItemDeletedNote);
            tvRefundNote = itemView.findViewById(R.id.tvOrderItemRefundNote);
            tvSubtotal = itemView.findViewById(R.id.tvOrderItemSubtotal);
            btnReview = itemView.findViewById(R.id.btnOrderItemReview);
        }
    }
}
