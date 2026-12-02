package com.daydrift.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.daydrift.app.R;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;

import java.util.Locale;

public class ColorPickerDialog {

    public interface OnColorSelectedListener {
        void onColorSelected(int color);
    }

    private static final int[] PALETTE_COLORS = {
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#E2E8F0"),
            Color.parseColor("#94A3B8"),
            Color.parseColor("#334155"),
            Color.parseColor("#0F172A"),
            Color.parseColor("#000000"),

            Color.parseColor("#22D3A6"),
            Color.parseColor("#10B981"),
            Color.parseColor("#06B6D4"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#3B82F6"),
            Color.parseColor("#6366F1"),

            Color.parseColor("#7C83FD"),
            Color.parseColor("#8B5CF6"),
            Color.parseColor("#A855F7"),
            Color.parseColor("#EC4899"),
            Color.parseColor("#F43F5E"),
            Color.parseColor("#EF4444"),

            Color.parseColor("#F97316"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#EAB308"),
            Color.parseColor("#84CC16"),
            Color.parseColor("#14B8A6"),
            Color.parseColor("#1E293B")
    };

    public static void show(Context context, String title, int initialColor, OnColorSelectedListener listener) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View root = LayoutInflater.from(context).inflate(R.layout.dialog_color_picker, null, false);
        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    (int) (context.getResources().getDisplayMetrics().widthPixels * 0.92f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        final int[] currentColor = { initialColor | 0xFF000000 };
        final boolean[] isUpdatingUi = { false };

        TextView tvTitle = root.findViewById(R.id.tvColorDialogTitle);
        View swatch = root.findViewById(R.id.viewColorPreviewSwatch);
        TextInputEditText inputHex = root.findViewById(R.id.inputHexColor);
        RecyclerView recycler = root.findViewById(R.id.recyclerColorSwatches);
        Slider sliderR = root.findViewById(R.id.sliderRed);
        Slider sliderG = root.findViewById(R.id.sliderGreen);
        Slider sliderB = root.findViewById(R.id.sliderBlue);
        TextView tvR = root.findViewById(R.id.tvRedVal);
        TextView tvG = root.findViewById(R.id.tvGreenVal);
        TextView tvB = root.findViewById(R.id.tvBlueVal);

        tvTitle.setText(title != null ? title : "Select Color");

        final Runnable refreshControls = () -> {
            isUpdatingUi[0] = true;
            try {
                int c = currentColor[0];
                int r = Color.red(c);
                int g = Color.green(c);
                int b = Color.blue(c);

                GradientDrawable d = new GradientDrawable();
                d.setShape(GradientDrawable.OVAL);
                d.setColor(c);
                d.setStroke((int) (2 * context.getResources().getDisplayMetrics().density), Color.parseColor("#334155"));
                swatch.setBackground(d);

                sliderR.setValue(r);
                sliderG.setValue(g);
                sliderB.setValue(b);
                tvR.setText(String.valueOf(r));
                tvG.setText(String.valueOf(g));
                tvB.setText(String.valueOf(b));

                String hex = String.format(Locale.US, "#%06X", (0xFFFFFF & c));
                if (inputHex.getText() == null || !hex.equalsIgnoreCase(inputHex.getText().toString())) {
                    inputHex.setText(hex);
                    if (inputHex.getText() != null) {
                        inputHex.setSelection(inputHex.getText().length());
                    }
                }
            } finally {
                isUpdatingUi[0] = false;
            }
        };

        Slider.OnChangeListener rgbChange = (slider, value, fromUser) -> {
            if (!fromUser || isUpdatingUi[0]) return;
            currentColor[0] = Color.rgb(
                    Math.round(sliderR.getValue()),
                    Math.round(sliderG.getValue()),
                    Math.round(sliderB.getValue()));
            refreshControls.run();
        };
        sliderR.addOnChangeListener(rgbChange);
        sliderG.addOnChangeListener(rgbChange);
        sliderB.addOnChangeListener(rgbChange);

        inputHex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (isUpdatingUi[0] || s == null) return;
                String raw = s.toString().trim();
                if (!raw.startsWith("#")) raw = "#" + raw;
                if (raw.length() == 7) {
                    try {
                        currentColor[0] = Color.parseColor(raw);
                        refreshControls.run();
                    } catch (IllegalArgumentException ignored) {}
                }
            }
        });

        recycler.setLayoutManager(new GridLayoutManager(context, 6));
        recycler.setAdapter(new SwatchAdapter(context, PALETTE_COLORS, color -> {
            currentColor[0] = color;
            refreshControls.run();
        }));

        refreshControls.run();

        root.findViewById(R.id.btnCancelColor).setOnClickListener(v -> dialog.dismiss());
        root.findViewById(R.id.btnApplyColor).setOnClickListener(v -> {
            if (listener != null) {
                listener.onColorSelected(currentColor[0]);
            }
            dialog.dismiss();
        });

        dialog.show();
    }

    private static class SwatchAdapter extends RecyclerView.Adapter<SwatchAdapter.ColorViewHolder> {
        private final Context context;
        private final int[] colors;
        private final OnColorSelectedListener clickListener;

        SwatchAdapter(Context context, int[] colors, OnColorSelectedListener clickListener) {
            this.context = context;
            this.colors = colors;
            this.clickListener = clickListener;
        }

        @NonNull
        @Override
        public ColorViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            float density = context.getResources().getDisplayMetrics().density;
            int size = (int) (36 * density);
            int margin = (int) (5 * density);
            FrameLayout container = new FrameLayout(context);
            ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, size + margin * 2);
            container.setLayoutParams(lp);

            View circle = new View(context);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(size, size, Gravity.CENTER);
            circle.setLayoutParams(clp);
            container.addView(circle);
            return new ColorViewHolder(container, circle);
        }

        @Override
        public void onBindViewHolder(@NonNull ColorViewHolder holder, int position) {
            int color = colors[position];
            float density = context.getResources().getDisplayMetrics().density;
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(color);
            bg.setStroke((int) (1.5f * density), Color.parseColor("#334155"));
            holder.circle.setBackground(bg);
            holder.itemView.setOnClickListener(v -> clickListener.onColorSelected(color));
        }

        @Override
        public int getItemCount() {
            return colors.length;
        }

        static class ColorViewHolder extends RecyclerView.ViewHolder {
            final View circle;
            ColorViewHolder(@NonNull View itemView, View circle) {
                super(itemView);
                this.circle = circle;
            }
        }
    }
}
