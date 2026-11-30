package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.mygadget.app.utils.TokenManager;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_OPEN_CATALOG = "extra_open_catalog";

    private TokenManager tokenManager;
    private BottomNavigationView bottomNav;
    private String pendingCatalogSearch;
    private String pendingCatalogCategory;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        tokenManager = new TokenManager(this);

        // CEK TOKEN: Jika belum login, arahkan ke LoginActivity
        if (!tokenManager.isLoggedIn()) {
            startActivity(new Intent(MainActivity.this, LoginActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_main);

        bottomNav = findViewById(R.id.bottom_navigation);

        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.fragment_container, new HomeFragment())
                    .commit();
        }

        bottomNav.setOnItemSelectedListener(item -> {
            Fragment selectedFragment = null;
            int id = item.getItemId();

            if (id == R.id.nav_home) {
                selectedFragment = new HomeFragment();
            } else if (id == R.id.nav_favorite) {
                selectedFragment = new FavoriteFragment();
            } else if (id == R.id.nav_product) {
                selectedFragment = ProductFragment.newInstance(pendingCatalogSearch, pendingCatalogCategory);
                pendingCatalogSearch = null;
                pendingCatalogCategory = null;
            } else if (id == R.id.nav_profile) {
                selectedFragment = new ProfileFragment();
            }

            if (selectedFragment != null) {
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.fragment_container, selectedFragment)
                        .commit();
            }
            return true;
        });

        handleNavigationIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleNavigationIntent(intent);
    }

    private void handleNavigationIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra(EXTRA_OPEN_CATALOG, false)) {
            intent.removeExtra(EXTRA_OPEN_CATALOG);
            openCatalog(null, null);
        }
    }

    /** Dipanggil dari HomeFragment (search bar / kategori / banner) untuk membuka tab Katalog. */
    public void openCatalog(String search, String category) {
        pendingCatalogSearch = search;
        pendingCatalogCategory = category;
        if (bottomNav != null) {
            if (bottomNav.getSelectedItemId() == R.id.nav_product) {
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.fragment_container, ProductFragment.newInstance(search, category))
                        .commit();
                pendingCatalogSearch = null;
                pendingCatalogCategory = null;
            } else {
                bottomNav.setSelectedItemId(R.id.nav_product);
            }
        }
    }

    /** Dipanggil dari HomeFragment (ikon profil di header) untuk membuka tab Profil. */
    public void openProfile() {
        if (bottomNav != null && bottomNav.getSelectedItemId() != R.id.nav_profile) {
            bottomNav.setSelectedItemId(R.id.nav_profile);
        }
    }
}
