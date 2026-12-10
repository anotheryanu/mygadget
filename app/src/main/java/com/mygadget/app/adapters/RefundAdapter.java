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
 * Adapter daftar pengajuan refund, digunakan oleh RefundListActivity (pelanggan)
 * maupun AdminRefundsActivity (admin, dengan isAdmin = true untuk menampilkan nama pelanggan).
 */
public class RefundAdapter extends RecyclerView.Adapter<RefundAdapter.ViewHolder> {

    public interface OnRefundClickListener {
        void onRefundClick(int refundId);
    }

    private final Context context;
    private final List<Map<String, Object>> refunds;
    private final boolean isAdmin;
    private final OnRefundClickListener listener;

    public RefundAdapter(@NonNull Context context,
                         @NonNull List<Map<String, Object>> refunds,
                         boolean isAdmin,
                         @NonNull OnRefundClickListener listener) {
        this.context = context;
        this.refunds = refunds;
        this.isAdmin = isAdmin;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_refund, parent, false);
        return new ViewHolder(view);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Map<String, Object> refund = refunds.get(position);
        int refundId = ApiUtils.getInt(refund, "id");
        String refundCode = ApiUtils.getString(refund, "refund_code", "#" + refundId);
        String orderCode = ApiUtils.getString(refund, "order_code", "-");
        String status = ApiUtils.getString(refund, "status", "");
        String reason = ApiUtils.getString(refund, "reason", "");
        String createdAt = ApiUtils.getString(refund, "created_at", "");
        long totalRefund = ApiUtils.getLong(refund, "total_refund");

        holder.tvCode.setText(refundCode);
        OrderStatusHelper.applyRefundStatusBadge(holder.tvStatus, status);
        holder.tvOrderDate.setText(context.getString(R.string.refund_item_order_code, orderCode)
                + " · " + OrderStatusHelper.formatOrderDate(createdAt));

        if (isAdmin) {
            String customerName = ApiUtils.getString(refund, "customer_name", "").trim();
            if (!customerName.isEmpty()) {
                holder.tvCustomer.setText(customerName);
                holder.tvCustomer.setVisibility(View.VISIBLE);
            } else {
                holder.tvCustomer.setVisibility(View.GONE);
            }
        } else {
            holder.tvCustomer.setVisibility(View.GONE);
        }

        String previewName = "-";
        int itemsCount = 1;
        Object rawPreview = refund.get("preview");
        if (rawPreview instanceof Map) {
            Map<String, Object> preview = (Map<String, Object>) rawPreview;
            previewName = ApiUtils.getString(preview, "product_name", "-");
            itemsCount = Math.max(1, ApiUtils.getInt(preview, "items_count"));
        }
        if (itemsCount > 1) {
            holder.tvPreview.setText(context.getString(
                    R.string.refund_item_preview_multi, previewName, itemsCount - 1));
        } else {
            holder.tvPreview.setText(context.getString(R.string.refund_item_preview_single, previewName));
        }

        holder.tvReason.setText(OrderStatusHelper.formatRefundReason(context, reason));
        holder.tvTotal.setText(ApiUtils.formatRupiah(totalRefund));

        holder.itemView.setOnClickListener(v -> {
            if (refundId > 0) {
                listener.onRefundClick(refundId);
            }
        });
    }

    @Override
    public int getItemCount() {
        return refunds.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvCode;
        final TextView tvStatus;
        final TextView tvOrderDate;
        final TextView tvCustomer;
        final TextView tvPreview;
        final TextView tvReason;
        final TextView tvTotal;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvCode = itemView.findViewById(R.id.tvRefundItemCode);
            tvStatus = itemView.findViewById(R.id.tvRefundItemStatus);
            tvOrderDate = itemView.findViewById(R.id.tvRefundItemOrderDate);
            tvCustomer = itemView.findViewById(R.id.tvRefundItemCustomer);
            tvPreview = itemView.findViewById(R.id.tvRefundItemPreview);
            tvReason = itemView.findViewById(R.id.tvRefundItemReason);
            tvTotal = itemView.findViewById(R.id.tvRefundItemTotal);
        }
    }
}
