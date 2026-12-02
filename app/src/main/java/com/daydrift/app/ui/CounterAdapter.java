package com.daydrift.app.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.daydrift.app.R;
import com.daydrift.app.model.CounterModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class CounterAdapter extends RecyclerView.Adapter<CounterAdapter.CounterViewHolder> {

    public interface OnCounterActionListener {
        void onEdit(CounterModel counter);

        void onDelete(CounterModel counter);

        void onToggleHomeWallpaper(CounterModel counter);
        void onToggleLockWallpaper(CounterModel counter);
        void onToggleEnabled(CounterModel counter, boolean enabled);
    }

    private final List<CounterModel> counters = new ArrayList<>();
    private final OnCounterActionListener listener;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault());

    public CounterAdapter(OnCounterActionListener listener) {
        this.listener = listener;
    }

    public void submitList(List<CounterModel> newList) {
        counters.clear();
        if (newList != null) {
            counters.addAll(newList);
        }
        notifyDataSetChanged();
    }

    /**
     * Smoothly updates all visible timer readouts without re-creating or re-binding
     * card controls,
     * avoiding button ripple flicker during 1Hz ticks.
     */
    public void updateLiveDisplays(RecyclerView recyclerView) {
        if (recyclerView == null)
            return;
        long now = System.currentTimeMillis();
        int childCount = recyclerView.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = recyclerView.getChildAt(i);
            RecyclerView.ViewHolder vh = recyclerView.getChildViewHolder(child);
            if (vh instanceof CounterViewHolder) {
                int pos = recyclerView.getChildAdapterPosition(child);
                if (pos >= 0 && pos < counters.size()) {
                    ((CounterViewHolder) vh).bindLiveClock(counters.get(pos), now);
                }
            }
        }
    }

    @NonNull
    @Override
    public CounterViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_counter, parent, false);
        return new CounterViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull CounterViewHolder holder, int position) {
        holder.bind(counters.get(position));
    }

    @Override
    public int getItemCount() {
        return counters.size();
    }

    class CounterViewHolder extends RecyclerView.ViewHolder {
        private final LinearLayout cardRoot;
        private final TextView itemEmoji;
        private final TextView itemTitle;
        private final TextView itemModeBadge;
        private final TextView itemTargetDate;
        private final TextView itemRemaining;
        private final TextView itemSubClock;
        private final MaterialButton btnHomeStatus;
        private final MaterialButton btnLockStatus;
        private final MaterialSwitch switchCounterEnabled;
        private final ImageButton btnEdit;
        private final ImageButton btnDelete;

        CounterViewHolder(@NonNull View itemView) {
            super(itemView);
            cardRoot = itemView.findViewById(R.id.cardCounterRoot);
            itemEmoji = itemView.findViewById(R.id.itemEmoji);
            itemTitle = itemView.findViewById(R.id.itemTitle);
            itemModeBadge = itemView.findViewById(R.id.itemModeBadge);
            itemTargetDate = itemView.findViewById(R.id.itemTargetDate);
            itemRemaining = itemView.findViewById(R.id.itemRemaining);
            itemSubClock = itemView.findViewById(R.id.itemSubClock);
            btnHomeStatus = itemView.findViewById(R.id.btnHomeStatus);
            btnLockStatus = itemView.findViewById(R.id.btnLockStatus);
            switchCounterEnabled = itemView.findViewById(R.id.switchCounterEnabled);
            btnEdit = itemView.findViewById(R.id.btnEdit);
            btnDelete = itemView.findViewById(R.id.btnDelete);
        }

        void bind(CounterModel model) {
            Context ctx = itemView.getContext();

            boolean isTargetedAnywhere = model.isEnabled && (model.isVisibleOnWallpaper || model.isVisibleOnLockWallpaper);
            cardRoot.setBackgroundResource(isTargetedAnywhere ? R.drawable.bg_card_selected : R.drawable.bg_card);
            float contentAlpha = model.isEnabled ? 1.0f : 0.48f;
            itemEmoji.setAlpha(contentAlpha);
            itemTitle.setAlpha(contentAlpha);
            itemTargetDate.setAlpha(contentAlpha);
            itemRemaining.setAlpha(contentAlpha);
            itemSubClock.setAlpha(contentAlpha);

            itemEmoji.setText((model.emoji != null && !model.emoji.trim().isEmpty()) ? model.emoji : "🎯");
            itemTitle.setText((model.title != null && !model.title.trim().isEmpty()) ? model.title : "Untitled Event");
            itemTargetDate.setText(dateFormat.format(new Date(model.targetTimestamp)));

            bindLiveClock(model, System.currentTimeMillis());

            styleScreenToggle(ctx, btnHomeStatus, "Home", model.isVisibleOnWallpaper);
            styleScreenToggle(ctx, btnLockStatus, "Lock", model.isVisibleOnLockWallpaper);
            btnHomeStatus.setAlpha(model.isEnabled ? 1.0f : 0.55f);
            btnLockStatus.setAlpha(model.isEnabled ? 1.0f : 0.55f);

            switchCounterEnabled.setOnCheckedChangeListener(null);
            switchCounterEnabled.setChecked(model.isEnabled);
            switchCounterEnabled.setOnCheckedChangeListener((btn, isChecked) -> {
                if (listener != null) listener.onToggleEnabled(model, isChecked);
            });

            itemView.setOnClickListener(v -> {
                if (listener != null)
                    listener.onEdit(model);
            });
            btnEdit.setOnClickListener(v -> {
                if (listener != null)
                    listener.onEdit(model);
            });
            btnDelete.setOnClickListener(v -> {
                if (listener != null)
                    listener.onDelete(model);
            });
            btnHomeStatus.setOnClickListener(v -> {
                if (listener != null) listener.onToggleHomeWallpaper(model);
            });
            btnLockStatus.setOnClickListener(v -> {
                if (listener != null) listener.onToggleLockWallpaper(model);
            });
        }

        private void styleScreenToggle(Context ctx, MaterialButton btn, String label, boolean active) {
            btn.setText(label);
            if (active) {
                btn.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.primary)));
                btn.setTextColor(ContextCompat.getColor(ctx, R.color.bg_dark));
                btn.setIcon(ContextCompat.getDrawable(ctx, R.drawable.ic_check));
                btn.setIconTint(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.bg_dark)));
                btn.setStrokeWidth(0);
            } else {
                btn.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.bg_surface_elevated)));
                btn.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
                btn.setIcon(null);
                btn.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.border_subtle)));
                btn.setStrokeWidth((int) (ctx.getResources().getDisplayMetrics().density));
            }
        }

        void bindLiveClock(CounterModel model, long now) {
            Context ctx = itemView.getContext();
            boolean effectiveCountUp = model.isCountUp || (now >= model.targetTimestamp);
            long diff = effectiveCountUp
                    ? Math.max(0L, now - model.targetTimestamp)
                    : Math.max(0L, model.targetTimestamp - now);

            long totalSeconds = diff / 1000L;
            long days = totalSeconds / 86400L;
            long hours = (totalSeconds % 86400L) / 3600L;
            long minutes = (totalSeconds % 3600L) / 60L;
            long seconds = totalSeconds % 60L;

            if (days > 0) {
                itemRemaining.setText(days + "d");
                itemSubClock.setText(String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds));
            } else if (hours > 0) {
                itemRemaining.setText(hours + "h");
                itemSubClock.setText(String.format(Locale.US, "%02d:%02d", minutes, seconds));
            } else {
                itemRemaining.setText(String.format(Locale.US, "%02d:%02d", minutes, seconds));
                itemSubClock.setText(effectiveCountUp ? "Elapsed" : "Remaining");
            }

            if (effectiveCountUp) {
                itemModeBadge.setText("Elapsed");
                itemModeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.secondary));
                itemRemaining.setTextColor(ContextCompat.getColor(ctx, R.color.secondary));
            } else {
                itemModeBadge.setText("Countdown");
                itemModeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
                itemRemaining.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
            }
        }
    }
}
