package com.mygadget.app.adapters;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.OrderStatusHelper;

import java.util.List;
import java.util.Map;

/**
 * Adapter daftar kartu Riwayat Pesanan (GET api/orders).
 */
public class OrderAdapter extends RecyclerView.Adapter<OrderAdapter.ViewHolder> {

    public interface OnOrderClickListener {
        void onOrderClick(int orderId);
    }

    private final Context context;
    private final List<Map<String, Object>> orders;
    private final OnOrderClickListener listener;

    public OrderAdapter(Context context, List<Map<String, Object>> orders, OnOrderClickListener listener) {
        this.context = context;
        this.orders = orders;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_order, parent, false);
        return new ViewHolder(view);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Map<String, Object> order = orders.get(position);
        int orderId = ApiUtils.getInt(order, "id");
        String orderCode = ApiUtils.getString(order, "order_code", "#" + orderId);
        String status = ApiUtils.getString(order, "status", "");
        String createdAt = ApiUtils.getString(order, "created_at", "");
        long totalPrice = ApiUtils.getLong(order, "total_price");
        int totalItems = ApiUtils.getInt(order, "total_items");
        int itemsCount = ApiUtils.getInt(order, "items_count");

        String previewName = "-";
        String previewImage = "";
        Object rawPreview = order.get("preview");
        if (rawPreview instanceof Map) {
            Map<String, Object> preview = (Map<String, Object>) rawPreview;
            previewName = ApiUtils.getString(preview, "product_name", "-");
            previewImage = ApiUtils.getString(preview, "image_url", "");
        }

        holder.tvOrderCode.setText(orderCode);
        OrderStatusHelper.applyStatusBadge(holder.tvOrderStatus, status);
        holder.tvOrderPreviewName.setText(previewName);

        int safeTotalItems = Math.max(totalItems, 0);
        if (itemsCount > 1) {
            holder.tvOrderMeta.setText(context.getString(
                    R.string.orders_item_count_with_more, safeTotalItems, itemsCount - 1));
        } else {
            holder.tvOrderMeta.setText(context.getString(R.string.orders_item_count, safeTotalItems));
        }

        holder.tvOrderDate.setText(OrderStatusHelper.formatOrderDate(createdAt));
        holder.tvOrderTotal.setText(ApiUtils.formatRupiah(totalPrice));

        if (canLoadImage(context)) {
            if (!previewImage.trim().isEmpty()) {
                Glide.with(context)
                        .load(previewImage)
                        .placeholder(R.drawable.ic_image_placeholder)
                        .error(R.drawable.ic_image_placeholder)
                        .centerCrop()
                        .into(holder.imgOrderPreview);
            } else {
                Glide.with(context).clear(holder.imgOrderPreview);
                holder.imgOrderPreview.setImageResource(R.drawable.ic_image_placeholder);
            }
        }

        holder.itemView.setOnClickListener(v -> {
            if (listener != null && orderId > 0) {
                listener.onOrderClick(orderId);
            }
        });
    }

    @Override
    public int getItemCount() {
        return orders.size();
    }

    private static boolean canLoadImage(Context ctx) {
        if (ctx instanceof Activity) {
            Activity activity = (Activity) ctx;
            return !activity.isFinishing() && !activity.isDestroyed();
        }
        return ctx != null;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvOrderCode;
        final TextView tvOrderStatus;
        final ImageView imgOrderPreview;
        final TextView tvOrderPreviewName;
        final TextView tvOrderMeta;
        final TextView tvOrderDate;
        final TextView tvOrderTotal;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvOrderCode = itemView.findViewById(R.id.tvOrderCode);
            tvOrderStatus = itemView.findViewById(R.id.tvOrderStatus);
            imgOrderPreview = itemView.findViewById(R.id.imgOrderPreview);
            tvOrderPreviewName = itemView.findViewById(R.id.tvOrderPreviewName);
            tvOrderMeta = itemView.findViewById(R.id.tvOrderMeta);
            tvOrderDate = itemView.findViewById(R.id.tvOrderDate);
            tvOrderTotal = itemView.findViewById(R.id.tvOrderTotal);
        }
    }
}
