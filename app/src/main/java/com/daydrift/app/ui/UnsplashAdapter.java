package com.daydrift.app.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.daydrift.app.R;
import com.daydrift.app.data.UnsplashService;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class UnsplashAdapter extends RecyclerView.Adapter<UnsplashAdapter.ViewHolder> {

    public interface OnPhotoClickListener {
        void onPhotoClick(UnsplashService.PhotoItem item);
    }

    private static final OkHttpClient sharedImageClient = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build();

    private static final LruCache<String, Bitmap> thumbCache;
    static {
        final int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        final int cacheKb = Math.max(4096, Math.min(24576, maxKb / 8));
        thumbCache = new LruCache<String, Bitmap>(cacheKb) {
            @Override
            protected int sizeOf(String key, Bitmap bitmap) {
                return bitmap.getByteCount() / 1024;
            }
        };
    }

    private final List<UnsplashService.PhotoItem> items = new ArrayList<>();
    private final OnPhotoClickListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final java.util.concurrent.ExecutorService decodeExecutor = java.util.concurrent.Executors
            .newFixedThreadPool(3);

    public UnsplashAdapter(OnPhotoClickListener listener) {
        this.listener = listener;
    }

    public void setItems(List<UnsplashService.PhotoItem> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_unsplash_photo, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        UnsplashService.PhotoItem item = items.get(position);
        holder.tvAuthor.setText(item.photographer != null ? item.photographer : "Unsplash");
        holder.imgPhoto.setTag(item.thumbUrl);

        Bitmap cached = item.thumbUrl != null ? thumbCache.get(item.thumbUrl) : null;
        if (cached != null && !cached.isRecycled()) {
            holder.imgPhoto.setImageBitmap(cached);
        } else {
            holder.imgPhoto.setImageDrawable(null);
            if (item.thumbUrl != null) {
                final String targetUrl = item.thumbUrl;
                decodeExecutor.execute(() -> {
                    Bitmap bmp = fetchThumbnail(targetUrl);
                    if (bmp != null) {
                        thumbCache.put(targetUrl, bmp);
                        mainHandler.post(() -> {
                            Object activeTag = holder.imgPhoto.getTag();
                            if (targetUrl.equals(activeTag)) {
                                holder.imgPhoto.setImageBitmap(bmp);
                            }
                        });
                    }
                });
            }
        }

        holder.itemView.setOnClickListener(v -> {
            if (listener != null)
                listener.onPhotoClick(item);
        });
    }

    private Bitmap fetchThumbnail(String url) {
        Request req = new Request.Builder().url(url).build();
        try (Response resp = sharedImageClient.newCall(req).execute()) {
            if (!resp.isSuccessful())
                return null;
            ResponseBody body = resp.body();
            if (body == null)
                return null;
            byte[] bytes = body.bytes();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int sample = 1;
            while ((bounds.outWidth / sample) > 420 || (bounds.outHeight / sample) > 640) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = Math.max(1, sample);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (Exception ignored) {
            return null;
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgPhoto;
        final TextView tvAuthor;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            imgPhoto = itemView.findViewById(R.id.imgPhoto);
            tvAuthor = itemView.findViewById(R.id.tvAuthor);
        }
    }
}
