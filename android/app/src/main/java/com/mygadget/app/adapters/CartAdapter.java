package com.mygadget.app.adapters;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.mygadget.app.DetailProductActivity;
import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Adapter daftar item keranjang untuk CartActivity.
 * Memakai data mentah Map<String, Object> konsisten dengan ProductAdapter.
 */
public class CartAdapter extends RecyclerView.Adapter<CartAdapter.ViewHolder> {

    public interface OnCartItemActionListener {
        void onQuantityChange(int cartItemId, int newQuantity);
        void onDeleteRequested(int cartItemId, String productName);
    }

    private final List<Map<String, Object>> cartList;
    private final OnCartItemActionListener listener;
    private final Set<Integer> busyIds = new HashSet<>();

    public CartAdapter(List<Map<String, Object>> cartList, OnCartItemActionListener listener) {
        this.cartList = cartList;
        this.listener = listener;
    }

    public void setItemBusy(int cartItemId, boolean busy) {
        if (busy) {
            busyIds.add(cartItemId);
        } else {
            busyIds.remove(cartItemId);
        }
        int pos = findPositionById(cartItemId);
        if (pos >= 0) {
            notifyItemChanged(pos);
        }
    }

    public boolean isItemBusy(int cartItemId) {
        return busyIds.contains(cartItemId);
    }

    public void clearBusy() {
        busyIds.clear();
    }

    public int findPositionById(int cartItemId) {
        for (int i = 0; i < cartList.size(); i++) {
            if (ApiUtils.getInt(cartList.get(i), "id") == cartItemId) {
                return i;
            }
        }
        return -1;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_cart, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Map<String, Object> item = cartList.get(position);
        Context context = holder.itemView.getContext();

        int cartItemId = ApiUtils.getInt(item, "id");
        int productId = ApiUtils.getInt(item, "product_id");
        String name = ApiUtils.getString(item, "name", "-");
        String brand = ApiUtils.getString(item, "brand", "-");
        long unitPrice = ApiUtils.getLong(item, "price");
        int quantity = ApiUtils.getInt(item, "quantity");
        int stock = ApiUtils.getInt(item, "stock");
        long subtotal = item.containsKey("subtotal")
                ? ApiUtils.getLong(item, "subtotal")
                : unitPrice * quantity;
        String imageUrl = ApiUtils.getString(item, "image_url", "");

        holder.tvName.setText(name);
        holder.tvBrand.setText(brand);
        holder.tvUnitPrice.setText(ApiUtils.formatRupiah(unitPrice));
        holder.tvQty.setText(String.valueOf(quantity));
        holder.tvSubtotal.setText(ApiUtils.formatRupiah(subtotal));

        if (quantity > stock) {
            holder.tvStockWarning.setText(context.getString(R.string.cart_stock_remaining, Math.max(0, stock)));
            holder.tvStockWarning.setVisibility(View.VISIBLE);
        } else {
            holder.tvStockWarning.setVisibility(View.GONE);
        }

        if (!imageUrl.isEmpty() && canLoadGlide(context)) {
            Glide.with(context)
                    .load(imageUrl)
                    .placeholder(R.drawable.ic_image_placeholder)
                    .error(R.drawable.ic_image_placeholder)
                    .into(holder.imgProduct);
        } else {
            holder.imgProduct.setImageResource(R.drawable.ic_image_placeholder);
        }

        boolean busy = busyIds.contains(cartItemId);
        boolean canDecrease = !busy && quantity > 1;
        boolean canIncrease = !busy && quantity < stock;

        holder.btnMinus.setEnabled(canDecrease);
        holder.btnMinus.setAlpha(canDecrease ? 1.0f : 0.35f);

        holder.btnPlus.setEnabled(canIncrease);
        holder.btnPlus.setAlpha(canIncrease ? 1.0f : 0.35f);

        holder.btnDelete.setEnabled(!busy);
        holder.btnDelete.setAlpha(busy ? 0.35f : 1.0f);

        holder.btnMinus.setOnClickListener(v -> {
            if (listener != null && !busyIds.contains(cartItemId) && quantity > 1) {
                listener.onQuantityChange(cartItemId, quantity - 1);
            }
        });

        holder.btnPlus.setOnClickListener(v -> {
            if (listener != null && !busyIds.contains(cartItemId) && quantity < stock) {
                listener.onQuantityChange(cartItemId, quantity + 1);
            }
        });

        holder.btnDelete.setOnClickListener(v -> {
            if (listener != null && !busyIds.contains(cartItemId)) {
                listener.onDeleteRequested(cartItemId, name);
            }
        });

        View.OnClickListener openDetail = v -> {
            if (productId > 0) {
                Intent intent = new Intent(context, DetailProductActivity.class);
                intent.putExtra("product_id", productId);
                context.startActivity(intent);
            }
        };
        holder.cardThumb.setOnClickListener(openDetail);
        holder.layoutInfo.setOnClickListener(openDetail);
    }

    private boolean canLoadGlide(Context context) {
        if (context instanceof Activity) {
            Activity act = (Activity) context;
            return !act.isFinishing() && !act.isDestroyed();
        }
        return context != null;
    }

    @Override
    public int getItemCount() {
        return cartList.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final View cardThumb;
        final View layoutInfo;
        final ImageView imgProduct;
        final TextView tvName;
        final TextView tvBrand;
        final TextView tvUnitPrice;
        final TextView tvStockWarning;
        final TextView tvQty;
        final TextView tvSubtotal;
        final ImageButton btnMinus;
        final ImageButton btnPlus;
        final ImageButton btnDelete;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            cardThumb = itemView.findViewById(R.id.cardCartThumb);
            layoutInfo = itemView.findViewById(R.id.layoutCartProductInfo);
            imgProduct = itemView.findViewById(R.id.imgCartProduct);
            tvName = itemView.findViewById(R.id.tvCartProductName);
            tvBrand = itemView.findViewById(R.id.tvCartProductBrand);
            tvUnitPrice = itemView.findViewById(R.id.tvCartUnitPrice);
            tvStockWarning = itemView.findViewById(R.id.tvCartStockWarning);
            tvQty = itemView.findViewById(R.id.tvCartQty);
            tvSubtotal = itemView.findViewById(R.id.tvCartSubtotal);
            btnMinus = itemView.findViewById(R.id.btnQtyMinus);
            btnPlus = itemView.findViewById(R.id.btnQtyPlus);
            btnDelete = itemView.findViewById(R.id.btnCartDelete);
        }
    }
}
