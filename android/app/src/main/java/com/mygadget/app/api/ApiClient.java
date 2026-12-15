package com.mygadget.app.api;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mygadget.app.BuildConfig;
import com.mygadget.app.LoginActivity;
import com.mygadget.app.utils.Constants;
import com.mygadget.app.utils.TokenManager;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class ApiClient {
    private static volatile Retrofit retrofit = null;
    private static final Object UNAUTHORIZED_LOCK = new Object();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final long UNAUTHORIZED_REDIRECT_COOLDOWN_MS = 2000L;
    private static long lastUnauthorizedRedirectAt = 0L;

    public static synchronized Retrofit getClient(final TokenManager tokenManager) {
        if (retrofit == null) {
            final Context appContext = tokenManager.getAppContext();

            // 1. Interceptor Token JWT + Global Handling HTTP 401
            Interceptor authInterceptor = new Interceptor() {
                @Override
                public Response intercept(Chain chain) throws IOException {
                    Request original = chain.request();
                    String sentToken = tokenManager.getToken();
                    boolean hasToken = sentToken != null && !sentToken.trim().isEmpty();

                    Request request = original;
                    if (hasToken) {
                        request = original.newBuilder()
                                .header("Authorization", "Bearer " + sentToken)
                                .header("Accept", "application/json")
                                .method(original.method(), original.body())
                                .build();
                    }

                    Response response = chain.proceed(request);

                    // Tangani HTTP 401 secara konsisten untuk semua endpoint non-publik (bukan login/register).
                    if (response.code() == 401 && !isPublicAuthEndpoint(original)) {
                        handleUnauthorized(appContext, tokenManager, hasToken ? sentToken : null);
                    }

                    return response;
                }
            };

            // 2. Logging: BODY hanya aktif pada build DEBUG dan header Authorization tetap disamarkan
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
            logging.redactHeader("Authorization");
            logging.setLevel(BuildConfig.DEBUG
                    ? HttpLoggingInterceptor.Level.BODY
                    : HttpLoggingInterceptor.Level.NONE);

            OkHttpClient client = new OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .addInterceptor(authInterceptor)
                    .addInterceptor(logging)
                    .build();

            // 3. GSON LENIENT
            Gson gson = new GsonBuilder()
                    .setLenient()
                    .create();

            // 4. Retrofit
            retrofit = new Retrofit.Builder()
                    .baseUrl(Constants.BASE_URL)
                    .client(client)
                    .addConverterFactory(GsonConverterFactory.create(gson))
                    .build();
        }
        return retrofit;
    }

    private static boolean isPublicAuthEndpoint(Request request) {
        String path = request.url().encodedPath();
        return path.endsWith("/api/login") || path.endsWith("/api/register");
    }

    private static void handleUnauthorized(Context appContext, TokenManager tokenManager, String sentToken) {
        boolean shouldRedirect = false;
        synchronized (UNAUTHORIZED_LOCK) {
            long now = SystemClock.elapsedRealtime();
            String currentToken = tokenManager.getToken();
            if (sentToken != null) {
                // Pastikan token yang ditolak masih token aktif (cegah redirect ganda saat request paralel 401)
                if (currentToken != null && currentToken.equals(sentToken)) {
                    tokenManager.clearToken();
                    lastUnauthorizedRedirectAt = now;
                    shouldRedirect = true;
                }
            } else if (currentToken == null && (now - lastUnauthorizedRedirectAt) > UNAUTHORIZED_REDIRECT_COOLDOWN_MS) {
                // Kasus endpoint terproteksi dipanggil saat token sudah kosong -> arahkan ulang sekali (debounced)
                lastUnauthorizedRedirectAt = now;
                shouldRedirect = true;
            }
        }

        if (shouldRedirect && appContext != null) {
            MAIN_HANDLER.post(() -> {
                Toast.makeText(appContext, "Sesi berakhir, silakan login ulang", Toast.LENGTH_LONG).show();
                Intent intent = new Intent(appContext, LoginActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                appContext.startActivity(intent);
            });
        }
    }
}