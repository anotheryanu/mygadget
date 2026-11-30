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
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.mygadget.app.DetailProductActivity;
import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;

import java.util.List;
import java.util.Map;

/**
 * Adapter daftar item produk pada layar Detail Pesanan.
 * Aman untuk item yang produknya sudah dihapus dari katalog (product_id == null):
 * tetap menampilkan nama salinan, gambar placeholder jika kosong, catatan halus, dan non-klik.
 */
public class OrderItemAdapter extends RecyclerView.Adapter<OrderItemAdapter.ViewHolder> {

    private final Context context;
    private final List<Map<String, Object>> items;
    private final int selectableBgResId;

    public OrderItemAdapter(Context context, List<Map<String, Object>> items) {
        this.context = context;
        this.items = items;
        TypedValue outValue = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);
        this.selectableBgResId = outValue.resourceId;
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
        } else {
            holder.tvDeletedNote.setVisibility(View.VISIBLE);
            holder.itemView.setBackground(null);
            holder.itemView.setOnClickListener(null);
            holder.itemView.setClickable(false);
            holder.itemView.setFocusable(false);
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
        final TextView tvSubtotal;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            imgProduct = itemView.findViewById(R.id.imgOrderItem);
            tvName = itemView.findViewById(R.id.tvOrderItemName);
            tvQtyPrice = itemView.findViewById(R.id.tvOrderItemQtyPrice);
            tvDeletedNote = itemView.findViewById(R.id.tvOrderItemDeletedNote);
            tvSubtotal = itemView.findViewById(R.id.tvOrderItemSubtotal);
        }
    }
}
