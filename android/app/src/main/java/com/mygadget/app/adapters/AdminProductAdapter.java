package com.mygadget.app.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Adapter daftar produk untuk Admin Kelola Produk.
 * Setiap baris punya aksi Edit dan Hapus.
 */
public class AdminProductAdapter extends RecyclerView.Adapter<AdminProductAdapter.ViewHolder> {

    public interface Listener {
        void onEdit(Map<String, Object> product);

        void onDelete(Map<String, Object> product);
    }

    private final List<Map<String, Object>> items;
    private final Listener listener;

    public AdminProductAdapter(List<Map<String, Object>> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_admin_product, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        try {
            Map<String, Object> product = items.get(position);

            String category = ApiUtils.getString(product, "category", "Gadget");
            holder.tvCategory.setText(category.isEmpty() ? "Gadget" : category);
            holder.tvName.setText(ApiUtils.getString(product, "name", "Tanpa Nama"));
            holder.tvBrand.setText(ApiUtils.getString(product, "brand", "-"));

            Locale localeID = Locale.forLanguageTag("id-ID");
            NumberFormat rupiah = NumberFormat.getCurrencyInstance(localeID);
            holder.tvPrice.setText(rupiah.format(ApiUtils.getLong(product, "price")).replace(",00", ""));

            int stock = ApiUtils.getInt(product, "stock");
            holder.tvStock.setText("Stok: " + stock);
            holder.tvStock.setTextColor(ContextCompat.getColor(
                    holder.itemView.getContext(),
                    stock > 0 ? R.color.status_success_text : R.color.status_error_text
            ));

            String imageUrl = ApiUtils.getString(product, "image_url", "");
            if (!imageUrl.isEmpty()) {
                Glide.with(holder.itemView.getContext())
                        .load(imageUrl)
                        .placeholder(R.drawable.ic_image_placeholder)
                        .error(R.drawable.ic_image_placeholder)
                        .into(holder.imgProduct);
            } else {
                holder.imgProduct.setImageResource(R.drawable.ic_image_placeholder);
            }

            holder.btnEdit.setOnClickListener(v -> listener.onEdit(product));
            holder.btnDelete.setOnClickListener(v -> listener.onDelete(product));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public int getItemCount() {
        return items != null ? items.size() : 0;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgProduct;
        final TextView tvCategory, tvName, tvBrand, tvPrice, tvStock;
        final MaterialButton btnEdit, btnDelete;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            imgProduct = itemView.findViewById(R.id.imgAdminProduct);
            tvCategory = itemView.findViewById(R.id.tvAdminProductCategory);
            tvName = itemView.findViewById(R.id.tvAdminProductName);
            tvBrand = itemView.findViewById(R.id.tvAdminProductBrand);
            tvPrice = itemView.findViewById(R.id.tvAdminProductPrice);
            tvStock = itemView.findViewById(R.id.tvAdminProductStock);
            btnEdit = itemView.findViewById(R.id.btnEditProduct);
            btnDelete = itemView.findViewById(R.id.btnDeleteProduct);
        }
    }
}
