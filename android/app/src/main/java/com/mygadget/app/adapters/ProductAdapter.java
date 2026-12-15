package com.mygadget.app.adapters;

import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.mygadget.app.DetailProductActivity;
import com.mygadget.app.R;
import com.mygadget.app.utils.ApiUtils;

import java.text.NumberFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ProductAdapter extends RecyclerView.Adapter<ProductAdapter.ViewHolder> {

    /**
     * Key tambahan yang hanya dipakai layar Favorit.
     * Nilainya = id baris tabel `favorites` (BUKAN id produk),
     * karena DELETE api/favorites/{id} memakai id favorit.
     */
    public static final String KEY_FAVORITE_ID = "favorite_id";

    /** Callback long-press / klik ikon hati khusus daftar favorit. */
    public interface OnFavoriteDeleteListener {
        void onFavoriteDeleteRequested(int favoriteId);
    }

    /** Callback klik ikon hati di Home / Katalog untuk toggle favorit langsung. */
    public interface OnFavoriteToggleListener {
        void onFavoriteToggle(int productId, int currentFavoriteId);
    }

    private final List<Map<String, Object>> productList;
    private final OnFavoriteDeleteListener deleteListener;
    private final int itemLayoutRes;
    private OnFavoriteToggleListener toggleListener;

    /** Map productId -> favoriteId untuk menampilkan status favorit akurat di Home/Katalog. */
    private final Map<Integer, Integer> favoriteMap = new HashMap<>();

    public ProductAdapter(List<Map<String, Object>> productList) {
        this(productList, null, R.layout.item_product);
    }

    public ProductAdapter(List<Map<String, Object>> productList, OnFavoriteDeleteListener deleteListener) {
        this(productList, deleteListener, R.layout.item_product);
    }

    public ProductAdapter(List<Map<String, Object>> productList,
                          OnFavoriteDeleteListener deleteListener,
                          int itemLayoutRes) {
        this.productList = productList;
        this.deleteListener = deleteListener;
        this.itemLayoutRes = itemLayoutRes;
    }

    public void setOnFavoriteToggleListener(OnFavoriteToggleListener listener) {
        this.toggleListener = listener;
    }

    public void updateFavoriteMap(Map<Integer, Integer> newMap) {
        favoriteMap.clear();
        if (newMap != null) {
            favoriteMap.putAll(newMap);
        }
        notifyDataSetChanged();
    }

    public void setProductFavorite(int productId, int favoriteId) {
        if (favoriteId > 0) {
            favoriteMap.put(productId, favoriteId);
        } else {
            favoriteMap.remove(productId);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(itemLayoutRes, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        try {
            Map<String, Object> product = productList.get(position);

            int productId = ApiUtils.getInt(product, "id");
            String name = ApiUtils.getString(product, "name", "Tanpa Nama");
            String brand = ApiUtils.getString(product, "brand", "-");
            long price = ApiUtils.getLong(product, "price");
            int stock = ApiUtils.getInt(product, "stock");
            boolean hasStockField = product.containsKey("stock");

            holder.tvName.setText(name);
            holder.tvBrand.setText(brand);

            Locale localeID = Locale.forLanguageTag("id-ID");
            NumberFormat formatRupiah = NumberFormat.getCurrencyInstance(localeID);
            holder.tvPrice.setText(formatRupiah.format(price).replace(",00", ""));

            holder.tvStockBadge.setVisibility(hasStockField && stock <= 0 ? View.VISIBLE : View.GONE);

            // Rating ringkas produk (aman bila field avg_rating / review_count belum ada)
            if (holder.tvRating != null) {
                int reviewCount = ApiUtils.getInt(product, "review_count");
                double avgRating = ApiUtils.getDouble(product, "avg_rating", 0.0);
                if (reviewCount > 0 && avgRating > 0.0) {
                    if (holder.imgStar != null) holder.imgStar.setVisibility(View.VISIBLE);
                    String avgFormatted = String.format(localeID, "%.1f", avgRating);
                    holder.tvRating.setText(holder.itemView.getContext().getString(
                            R.string.review_rating_compact, avgFormatted, reviewCount));
                    holder.tvRating.setTextColor(ContextCompat.getColor(
                            holder.itemView.getContext(), R.color.text_primary));
                } else {
                    if (holder.imgStar != null) holder.imgStar.setVisibility(View.GONE);
                    holder.tvRating.setText(R.string.review_no_reviews_short);
                    holder.tvRating.setTextColor(ContextCompat.getColor(
                            holder.itemView.getContext(), R.color.text_hint));
                }
            }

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

            // Tentukan status favorit (dari item KEY_FAVORITE_ID di tab Favorit, atau dari favoriteMap di Home/Katalog)
            int itemFavId = getFavoriteId(position);
            int resolvedFavId = itemFavId > 0
                    ? itemFavId
                    : (favoriteMap.containsKey(productId) ? favoriteMap.get(productId) : 0);
            boolean isFavorited = resolvedFavId > 0;

            holder.btnCardFavorite.setImageResource(
                    isFavorited ? R.drawable.ic_favorite_filled : R.drawable.ic_favorite_border);

            if (deleteListener != null && itemFavId > 0) {
                holder.btnCardFavorite.setVisibility(View.VISIBLE);
                holder.btnCardFavorite.setOnClickListener(v -> deleteListener.onFavoriteDeleteRequested(itemFavId));
            } else if (toggleListener != null && productId > 0) {
                holder.btnCardFavorite.setVisibility(View.VISIBLE);
                final int currentFavId = resolvedFavId;
                holder.btnCardFavorite.setOnClickListener(v -> toggleListener.onFavoriteToggle(productId, currentFavId));
            } else {
                holder.btnCardFavorite.setVisibility(isFavorited ? View.VISIBLE : View.GONE);
                holder.btnCardFavorite.setOnClickListener(null);
            }

            // Aksi saat produk diklik
            final int extraFavId = resolvedFavId;
            holder.itemView.setOnClickListener(v -> {
                Intent intent = new Intent(holder.itemView.getContext(), DetailProductActivity.class);
                intent.putExtra("product_id", productId);
                if (extraFavId > 0) {
                    intent.putExtra(KEY_FAVORITE_ID, extraFavId);
                }
                holder.itemView.getContext().startActivity(intent);
            });
            holder.itemView.setOnLongClickListener(null);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public int getItemCount() {
        return productList != null ? productList.size() : 0;
    }

    /** @return id baris favorit, atau 0 kalau item bukan favorit. */
    public int getFavoriteId(int position) {
        if (productList == null || position < 0 || position >= productList.size()) return 0;
        return ApiUtils.getInt(productList.get(position), KEY_FAVORITE_ID);
    }

    public int findPositionByFavoriteId(int favoriteId) {
        if (productList == null) return -1;
        for (int i = 0; i < productList.size(); i++) {
            if (getFavoriteId(i) == favoriteId) return i;
        }
        return -1;
    }

    public int removeByFavoriteId(int favoriteId) {
        int position = findPositionByFavoriteId(favoriteId);
        if (position < 0) return -1;
        productList.remove(position);
        notifyItemRemoved(position);
        notifyItemRangeChanged(position, productList.size());
        return position;
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgProduct;
        final ImageView imgStar;
        final ImageButton btnCardFavorite;
        final TextView tvName, tvBrand, tvPrice, tvStockBadge, tvRating;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            imgProduct = itemView.findViewById(R.id.imgProduct);
            imgStar = itemView.findViewById(R.id.imgProductStar);
            btnCardFavorite = itemView.findViewById(R.id.btnCardFavorite);
            tvName = itemView.findViewById(R.id.tvProductName);
            tvBrand = itemView.findViewById(R.id.tvProductBrand);
            tvPrice = itemView.findViewById(R.id.tvProductPrice);
            tvStockBadge = itemView.findViewById(R.id.tvProductStockBadge);
            tvRating = itemView.findViewById(R.id.tvProductRating);
        }
    }
}
