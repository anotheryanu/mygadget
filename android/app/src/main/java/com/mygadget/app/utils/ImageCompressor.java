package com.mygadget.app.utils;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.net.Uri;
import android.util.Log;

import androidx.exifinterface.media.ExifInterface;

import com.mygadget.app.BuildConfig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Kompresi gambar produk sebelum diunggah.
 *
 * Aturan:
 *  - sisi terpanjang maksimal 1200 px, rasio dipertahankan (tidak distorsi)
 *  - hasil selalu JPEG kualitas 85, diturunkan bertahap bila masih > 500 KB
 *  - bila tetap besar, dimensi diperkecil (maks. sampai 600 px)
 *  - batas keras 2 MB (sama dengan validasi backend)
 *  - PNG/WebP transparan di-flatten ke latar putih agar JPEG tidak menghitam
 *  - orientasi EXIF dihormati (foto kamera tidak tampil miring)
 *  - file asli di perangkat hanya DIBACA, tidak pernah ditulis/diubah
 */
public final class ImageCompressor {

    private static final String TAG = "IMAGE_COMPRESS";

    public static final int MAX_LONG_SIDE = 1200;
    public static final int JPEG_QUALITY = 85;
    public static final long TARGET_MAX_BYTES = 500L * 1024L;
    public static final long HARD_MAX_BYTES = 2L * 1024L * 1024L;

    private static final int MIN_QUALITY = 45;
    private static final int MIN_LONG_SIDE = 600;

    private ImageCompressor() {
    }

    public static final class Result {
        public final byte[] bytes;
        public final String mimeType;
        public final String extension;
        public final int width;
        public final int height;
        public final int quality;
        public final long originalBytes;

        Result(byte[] bytes, int width, int height, int quality, long originalBytes) {
            this.bytes = bytes;
            this.mimeType = "image/jpeg";
            this.extension = "jpg";
            this.width = width;
            this.height = height;
            this.quality = quality;
            this.originalBytes = originalBytes;
        }
    }

    public static Result compress(Context context, Uri uri) throws IOException {
        if (context == null || uri == null) {
            throw new IOException("Gambar tidak dapat dibaca");
        }

        long originalBytes = sizeOf(context, uri);

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = open(context, uri)) {
            if (in == null) throw new IOException("Gambar tidak dapat dibaca");
            BitmapFactory.decodeStream(in, null, bounds);
        } catch (SecurityException e) {
            throw new IOException("Tidak punya izin membaca gambar", e);
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Format gambar tidak dikenali");
        }

        int orientation = readOrientation(context, uri);

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_LONG_SIDE);

        Bitmap bitmap;
        try (InputStream in = open(context, uri)) {
            if (in == null) throw new IOException("Gambar tidak dapat dibaca");
            bitmap = BitmapFactory.decodeStream(in, null, opts);
        } catch (OutOfMemoryError e) {
            throw new IOException("Gambar terlalu besar untuk diproses", e);
        }

        if (bitmap == null) {
            throw new IOException("Gambar gagal didekode");
        }

        bitmap = applyOrientation(bitmap, orientation);
        bitmap = scaleToLongSide(bitmap, MAX_LONG_SIDE);
        bitmap = flattenOnWhite(bitmap);

        int quality = JPEG_QUALITY;
        int longSide = Math.max(bitmap.getWidth(), bitmap.getHeight());
        byte[] data = encodeJpeg(bitmap, quality);

        while (data.length > TARGET_MAX_BYTES) {
            if (quality > MIN_QUALITY) {
                quality -= 10;
            } else if (longSide > MIN_LONG_SIDE) {
                longSide = Math.max(MIN_LONG_SIDE, (int) (longSide * 0.8f));
                Bitmap smaller = scaleToLongSide(bitmap, longSide);
                if (smaller != bitmap) {
                    bitmap.recycle();
                    bitmap = smaller;
                }
            } else {
                break;
            }
            data = encodeJpeg(bitmap, quality);
        }

        if (data.length > HARD_MAX_BYTES) {
            bitmap.recycle();
            throw new IOException("Gambar terlalu besar setelah dikompres");
        }

        Result result = new Result(data, bitmap.getWidth(), bitmap.getHeight(), quality, originalBytes);
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "compress ok: " + originalBytes + " B -> " + data.length + " B, "
                    + result.width + "x" + result.height + ", quality=" + quality
                    + ", sumber=" + bounds.outWidth + "x" + bounds.outHeight);
        }

        bitmap.recycle();
        return result;
    }

    private static InputStream open(Context context, Uri uri) throws IOException {
        return context.getContentResolver().openInputStream(uri);
    }

    private static long sizeOf(Context context, Uri uri) {
        try (AssetFileDescriptor afd = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            return afd != null ? afd.getLength() : -1L;
        } catch (Exception e) {
            return -1L;
        }
    }

    private static int readOrientation(Context context, Uri uri) {
        try (InputStream in = open(context, uri)) {
            if (in == null) return ExifInterface.ORIENTATION_NORMAL;
            ExifInterface exif = new ExifInterface(in);
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            // PNG/WebP tanpa EXIF, atau stream tidak mendukung: anggap normal.
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    /** inSampleSize pangkat 2 agar hasil dekode tidak jauh lebih besar dari target. */
    private static int sampleSizeFor(int width, int height, int maxLongSide) {
        int longSide = Math.max(width, height);
        int sample = 1;
        while (longSide / (sample * 2) >= maxLongSide) {
            sample *= 2;
        }
        return sample;
    }

    private static Bitmap applyOrientation(Bitmap source, int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.postRotate(90);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.postRotate(180);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.postRotate(270);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.postScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.postRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.postRotate(270);
                matrix.postScale(-1, 1);
                break;
            default:
                return source;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
            if (rotated != source) source.recycle();
            return rotated;
        } catch (OutOfMemoryError e) {
            return source;
        }
    }

    /** Skala presisi (bukan crop) supaya rasio tetap sama dan gambar tidak distorsi. */
    private static Bitmap scaleToLongSide(Bitmap source, int maxLongSide) {
        int width = source.getWidth();
        int height = source.getHeight();
        int longSide = Math.max(width, height);
        if (longSide <= maxLongSide) return source;

        float scale = (float) maxLongSide / (float) longSide;
        int targetWidth = Math.max(1, Math.round(width * scale));
        int targetHeight = Math.max(1, Math.round(height * scale));

        try {
            Bitmap scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true);
            if (scaled != source) source.recycle();
            return scaled;
        } catch (OutOfMemoryError e) {
            return source;
        }
    }

    /** PNG/WebP dengan transparansi: tempel di latar putih agar JPEG tidak hitam. */
    private static Bitmap flattenOnWhite(Bitmap source) {
        if (!source.hasAlpha()) return source;
        try {
            Bitmap flattened = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(flattened);
            canvas.drawColor(Color.WHITE);
            canvas.drawBitmap(source, 0f, 0f, null);
            if (flattened != source) source.recycle();
            return flattened;
        } catch (OutOfMemoryError e) {
            return source;
        }
    }

    private static byte[] encodeJpeg(Bitmap bitmap, int quality) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
            throw new IOException("Gambar gagal dikompres");
        }
        return output.toByteArray();
    }
}
