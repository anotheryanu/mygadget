package com.mygadget.app.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.OrderStatusHelper;

import java.util.List;
import java.util.Map;

/**
 * Adapter kartu daftar semua pesanan untuk layar Admin Kelola Pesanan (GET api/admin/orders).
 */
public class AdminOrderAdapter extends RecyclerView.Adapter<AdminOrderAdapter.ViewHolder> {

    public interface OnAdminOrderClickListener {
        void onOrderClick(@NonNull Map<String, Object> order);
    }

    private final Context context;
    private final List<Map<String, Object>> orders;
    private final OnAdminOrderClickListener listener;

    public AdminOrderAdapter(Context context, List<Map<String, Object>> orders, OnAdminOrderClickListener listener) {
        this.context = context;
        this.orders = orders;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_admin_order, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Map<String, Object> order = orders.get(position);
        int orderId = ApiUtils.getInt(order, "id");
        String orderCode = ApiUtils.getString(order, "order_code", "#" + orderId);
        String status = ApiUtils.getString(order, "status", "");
        String customerName = ApiUtils.getString(order, "customer_name", "-");
        String createdAt = ApiUtils.getString(order, "created_at", "");
        String trackingNumber = ApiUtils.getString(order, "tracking_number", "").trim();
        long totalPrice = ApiUtils.getLong(order, "total_price");

        int totalItems = ApiUtils.getInt(order, "total_items");
        if (totalItems <= 0 && order.get("items") instanceof List) {
            totalItems = computeTotalItems((List<?>) order.get("items"));
        }

        holder.tvOrderCode.setText(orderCode);
        OrderStatusHelper.applyStatusBadge(holder.tvOrderStatus, status);
        holder.tvCustomer.setText(customerName);
        holder.tvDate.setText(OrderStatusHelper.formatOrderDate(createdAt));
        holder.tvItemCount.setText(context.getString(R.string.orders_item_count, Math.max(totalItems, 0)));
        if (!trackingNumber.isEmpty()) {
            holder.tvTracking.setText(context.getString(R.string.admin_order_tracking_row, trackingNumber));
            holder.tvTracking.setVisibility(View.VISIBLE);
        } else {
            holder.tvTracking.setVisibility(View.GONE);
        }
        holder.tvTotal.setText(ApiUtils.formatRupiah(totalPrice));

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onOrderClick(order);
            }
        });
    }

    @Override
    public int getItemCount() {
        return orders.size();
    }

    @SuppressWarnings("unchecked")
    private static int computeTotalItems(List<?> rawItems) {
        int sum = 0;
        for (Object obj : rawItems) {
            if (obj instanceof Map) {
                sum += ApiUtils.getInt((Map<String, Object>) obj, "quantity");
            }
        }
        return sum;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvOrderCode;
        final TextView tvOrderStatus;
        final TextView tvCustomer;
        final TextView tvDate;
        final TextView tvItemCount;
        final TextView tvTracking;
        final TextView tvTotal;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvOrderCode = itemView.findViewById(R.id.tvAdminOrderCode);
            tvOrderStatus = itemView.findViewById(R.id.tvAdminOrderStatus);
            tvCustomer = itemView.findViewById(R.id.tvAdminOrderCustomer);
            tvDate = itemView.findViewById(R.id.tvAdminOrderDate);
            tvItemCount = itemView.findViewById(R.id.tvAdminOrderItemCount);
            tvTracking = itemView.findViewById(R.id.tvAdminOrderTracking);
            tvTotal = itemView.findViewById(R.id.tvAdminOrderTotal);
        }
    }
}
