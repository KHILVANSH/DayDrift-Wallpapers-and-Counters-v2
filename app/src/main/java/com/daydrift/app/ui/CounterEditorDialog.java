package com.daydrift.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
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
import android.widget.AutoCompleteTextView;
import android.widget.BaseAdapter;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.daydrift.app.R;
import com.daydrift.app.data.FontManager;
import com.daydrift.app.data.WallpaperRepository;
import com.daydrift.app.model.CounterModel;
import com.daydrift.app.model.GradientConfig;
import com.daydrift.app.model.WallpaperConfig;
import com.daydrift.app.render.GLMotionTextureView;
import com.daydrift.app.view.LiveWallpaperPreviewView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class CounterEditorDialog {

    public interface OnSaveListener {
        void onSave(CounterModel savedCounter);
    }

    private static final String[] LAYOUT_KEYS = {
            CounterModel.STYLE_CLASSIC, CounterModel.STYLE_MINIMAL, CounterModel.STYLE_RING,
            CounterModel.STYLE_CARD, CounterModel.STYLE_PILL, CounterModel.STYLE_BLOCK,
            CounterModel.STYLE_NEON, CounterModel.STYLE_FLIP, CounterModel.STYLE_EDITORIAL,
            CounterModel.STYLE_BENTO, CounterModel.STYLE_CYBER_HUD, CounterModel.STYLE_FLOAT_TAG,
            CounterModel.STYLE_ONEPLUS, CounterModel.STYLE_HEX_BADGE, CounterModel.STYLE_ARC_DIAL,
            CounterModel.STYLE_NEO_PILL, CounterModel.STYLE_CAPSULE_HUD, CounterModel.STYLE_RETRO_FLAP,
            CounterModel.STYLE_SPEEDO_GAUGE
    };

    private static final String[] LAYOUT_LABELS = {
            "Classic Stacked", "Minimal Split", "Orbital Ring",
            "Frosted Card", "Compact Pill", "Split Blocks",
            "Neon Glow", "Mechanical Flip", "Editorial Serif",
            "Bento Grid", "Cyber HUD", "Floating Tag",
            "Red Accent Clock", "Hex Badge", "Arc Dial",
            "Neo Pill", "Capsule HUD", "Retro Flap",
            "Speedometer Gauge"
    };

    private static final String[] LAYOUT_SUBS = {
            "Clean 04:18:29:53 layout with unit labels", "Bold day readout with minimal subtitle",
            "Radial arc progress around counter",
            "Translucent dark container around clock", "Compact horizontal pill overlay",
            "Four distinct rounded time cards",
            "Luminous outline and soft glow", "Split mechanical flap tiles", "Editorial hairline typography",
            "2x2 symmetric bento tile grid", "Tactical corner bracket telemetry", "Floating glassy capsules",
            "Inspired crimson accent numeral lockscreen", "Angular faceted plaque border",
            "240-degree orbital gauge with dot",
            "Asymmetric dual-tone counter pill", "Compact top capsule with live dot",
            "Airport split-flap departure cards",
            "Dual tachometer needle dials"
    };

    private static final int[] LAYOUT_ICONS = {
            R.drawable.ic_layout_classic, R.drawable.ic_layout_minimal, R.drawable.ic_layout_ring,
            R.drawable.ic_layout_card, R.drawable.ic_layout_pill, R.drawable.ic_layout_block,
            R.drawable.ic_layout_neon, R.drawable.ic_layout_flip, R.drawable.ic_layout_editorial,
            R.drawable.ic_layout_bento, R.drawable.ic_layout_cyber, R.drawable.ic_layout_float,
            R.drawable.ic_layout_oneplus, R.drawable.ic_layout_hex, R.drawable.ic_layout_arc,
            R.drawable.ic_layout_neo_pill, R.drawable.ic_layout_capsule, R.drawable.ic_layout_retro_flap,
            R.drawable.ic_layout_speedo
    };

    private static final String[] ANIM_KEYS = {
            CounterModel.ANIM_ROLL, CounterModel.ANIM_FLIP, CounterModel.ANIM_FADE_SCALE,
            CounterModel.ANIM_SLIDE_HORIZ, CounterModel.ANIM_NONE
    };

    private static final String[] ANIM_LABELS = {
            "Roller Slot", "Flip Fold", "Fade Scale",
            "Slide Horizontal", "Instant (None)"
    };

    private static final String[] ANIM_SUBS = {
            "Vertical odometer digit roll", "3D flip hinge every second", "Subtle opacity and scale ease",
            "Horizontal slide transition", "Static immediate digit snap"
    };

    private static final int[] ANIM_ICONS = {
            R.drawable.ic_anim_roll, R.drawable.ic_anim_flip, R.drawable.ic_anim_pop,
            R.drawable.ic_anim_slide, R.drawable.ic_anim_snap
    };

    private static final String[] POS_LABELS = {
            "Top Upper", "Center Display", "Bottom Lower"
    };
    private static final String[] POS_SUBS = {
            "Near lockscreen clock zone (25%)", "Balanced center focal point (45%)", "Clean lower third placement (72%)"
    };
    private static final float[] POS_Y_VALUES = { 0.25f, 0.45f, 0.72f };

    private static final String[] COLOR_FORMAT_LABELS = { "Solid Color", "Gradient Fill" };
    private static final String[] COLOR_FORMAT_SUBS = {
            "Single crisp solid tone across digits", "Smooth directional two-color gradient"
    };

    public static void show(AppCompatActivity activity, CounterModel existingCounter, OnSaveListener listener) {
        show(activity, existingCounter, WallpaperRepository.getInstance(activity).getConfigSnapshot(), listener);
    }

    public static void show(AppCompatActivity activity, CounterModel existingCounter, WallpaperConfig wallpaperConfig,
            OnSaveListener listener) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_counter_editor, null, false);
        dialog.setContentView(view);

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.94f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        final WallpaperConfig bgConfig = wallpaperConfig != null
                ? wallpaperConfig.copy()
                : WallpaperRepository.getInstance(activity).getConfigSnapshot();
        bgConfig.showCountersOnWallpaper = true;

        final CounterModel workingModel = existingCounter != null
                ? CounterModel.fromJsonObject(existingCounter.toJsonObject())
                : new CounterModel("Milestone", System.currentTimeMillis() + (7L * 24 * 3600 * 1000), "🎯");
        workingModel.isVisibleOnWallpaper = true;

        if (workingModel.countGradient == null) {
            workingModel.countGradient = new GradientConfig(
                    false, GradientConfig.TYPE_LINEAR, 135, workingModel.countColor, Color.parseColor("#38BDF8"));
        }

        TextView dialogTitle = view.findViewById(R.id.dialogTitle);
        dialogTitle.setText(existingCounter == null ? "Create Counter" : "Edit Counter");

        FrameLayout previewCard = view.findViewById(R.id.editorPreviewCard);
        previewCard.setClipToOutline(true);

        GLMotionTextureView motionPreview = view.findViewById(R.id.editorMotionView);
        LiveWallpaperPreviewView previewView = view.findViewById(R.id.editorPreviewView);
        previewView.setPreviewMode(LiveWallpaperPreviewView.MODE_CARD);
        previewView.setInteractive(false);
        previewView.setConfig(bgConfig, workingModel);

        if (WallpaperConfig.TYPE_MOTION.equals(bgConfig.backgroundType)) {
            motionPreview.setVisibility(View.VISIBLE);
            motionPreview.setConfig(bgConfig);
            motionPreview.setRunning(true);
        } else {
            motionPreview.setVisibility(View.GONE);
        }

        dialog.setOnDismissListener(d -> motionPreview.setRunning(false));

        view.findViewById(R.id.btnTestAnimation).setOnClickListener(v -> previewView.forceTestAnimation());

        MaterialButton btnModeCountdown = view.findViewById(R.id.btnModeCountdown);
        MaterialButton btnModeCountUp = view.findViewById(R.id.btnModeCountUp);
        TextView tvDateLabel = view.findViewById(R.id.tvDateLabel);

        Runnable syncDirectionButtons = () -> {
            applyModeToggleStyle(activity, btnModeCountdown, !workingModel.isCountUp);
            applyModeToggleStyle(activity, btnModeCountUp, workingModel.isCountUp);
            tvDateLabel.setText(workingModel.isCountUp ? "START DATE & TIME" : "TARGET DATE & TIME");
        };

        btnModeCountdown.setOnClickListener(v -> {
            workingModel.isCountUp = false;
            syncDirectionButtons.run();
            previewView.setConfig(bgConfig, workingModel);
        });
        btnModeCountUp.setOnClickListener(v -> {
            workingModel.isCountUp = true;
            syncDirectionButtons.run();
            previewView.setConfig(bgConfig, workingModel);
        });
        syncDirectionButtons.run();

        // Title & Visibility & Title Color
        TextInputEditText inputTitle = view.findViewById(R.id.inputTitle);
        inputTitle.setText(workingModel.title);
        inputTitle.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                workingModel.title = s != null ? s.toString() : "";
                previewView.setConfig(bgConfig, workingModel);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        MaterialSwitch switchShowTitle = view.findViewById(R.id.switchShowTitle);
        switchShowTitle.setChecked(workingModel.showTitle);
        switchShowTitle.setOnCheckedChangeListener((b, checked) -> {
            workingModel.showTitle = checked;
            previewView.setConfig(bgConfig, workingModel);
        });

        MaterialButton btnTitleColor = view.findViewById(R.id.btnTitleColor);
        applySwatchButton(activity, btnTitleColor, workingModel.titleColor, null);
        btnTitleColor.setOnClickListener(
                v -> ColorPickerDialog.show(activity, "Title Text Color", workingModel.titleColor, color -> {
                    workingModel.titleColor = color;
                    applySwatchButton(activity, btnTitleColor, color, null);
                    previewView.setConfig(bgConfig, workingModel);
                }));

        MaterialSwitch switchShowTimeTags = view.findViewById(R.id.switchShowTimeTags);
        switchShowTimeTags.setChecked(workingModel.showTimeTags);
        switchShowTimeTags.setOnCheckedChangeListener((b, checked) -> {
            workingModel.showTimeTags = checked;
            previewView.setConfig(bgConfig, workingModel);
        });

        // Emoji Badge
        MaterialButton btnEmojiPicker = view.findViewById(R.id.btnEmojiPicker);
        MaterialButton btnRemoveEmoji = view.findViewById(R.id.btnRemoveEmoji);
        Runnable syncEmojiUi = () -> {
            boolean hasEmoji = workingModel.showEmoji && workingModel.emoji != null
                    && !workingModel.emoji.trim().isEmpty();
            btnEmojiPicker.setText(hasEmoji ? workingModel.emoji : "Pick");
            btnRemoveEmoji.setVisibility(hasEmoji ? View.VISIBLE : View.GONE);
        };
        syncEmojiUi.run();

        btnEmojiPicker.setOnClickListener(v -> {
            EmojiPickerBottomSheet sheet = new EmojiPickerBottomSheet();
            sheet.setListener(emoji -> {
                workingModel.emoji = emoji;
                workingModel.showEmoji = true;
                syncEmojiUi.run();
                previewView.setConfig(bgConfig, workingModel);
            });
            sheet.show(activity.getSupportFragmentManager(), "emoji_picker");
        });

        btnRemoveEmoji.setOnClickListener(v -> {
            workingModel.emoji = "";
            workingModel.showEmoji = false;
            syncEmojiUi.run();
            previewView.setConfig(bgConfig, workingModel);
        });

        // Material 3 Date & Time Pickers (UTC <-> Local safe)
        MaterialButton btnDatePicker = view.findViewById(R.id.btnDatePicker);
        MaterialButton btnTimePicker = view.findViewById(R.id.btnTimePicker);
        SimpleDateFormat dateFmt = new SimpleDateFormat("MMM dd, yyyy", Locale.getDefault());
        SimpleDateFormat timeFmt = new SimpleDateFormat("h:mm a", Locale.getDefault());

        Runnable syncDateTimeLabels = () -> {
            Date d = new Date(workingModel.targetTimestamp);
            btnDatePicker.setText(dateFmt.format(d));
            btnTimePicker.setText(timeFmt.format(d));
        };
        syncDateTimeLabels.run();

        btnDatePicker.setOnClickListener(v -> {
            Calendar localCal = Calendar.getInstance();
            localCal.setTimeInMillis(workingModel.targetTimestamp);
            Calendar utcInit = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            utcInit.clear();
            utcInit.set(localCal.get(Calendar.YEAR), localCal.get(Calendar.MONTH), localCal.get(Calendar.DAY_OF_MONTH));

            MaterialDatePicker<Long> datePicker = MaterialDatePicker.Builder.datePicker()
                    .setTitleText("Select Target Date")
                    .setSelection(utcInit.getTimeInMillis())
                    .build();
            datePicker.addOnPositiveButtonClickListener(selection -> {
                if (selection == null)
                    return;
                Calendar pickedUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                pickedUtc.setTimeInMillis(selection);

                Calendar updated = Calendar.getInstance();
                updated.setTimeInMillis(workingModel.targetTimestamp);
                updated.set(Calendar.YEAR, pickedUtc.get(Calendar.YEAR));
                updated.set(Calendar.MONTH, pickedUtc.get(Calendar.MONTH));
                updated.set(Calendar.DAY_OF_MONTH, pickedUtc.get(Calendar.DAY_OF_MONTH));
                workingModel.targetTimestamp = updated.getTimeInMillis();
                syncDateTimeLabels.run();
                previewView.setConfig(bgConfig, workingModel);
            });
            datePicker.show(activity.getSupportFragmentManager(), "material_date_picker");
        });

        btnTimePicker.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(workingModel.targetTimestamp);
            MaterialTimePicker timePicker = new MaterialTimePicker.Builder()
                    .setTimeFormat(TimeFormat.CLOCK_12H)
                    .setHour(cal.get(Calendar.HOUR_OF_DAY))
                    .setMinute(cal.get(Calendar.MINUTE))
                    .setTitleText("Select Time")
                    .build();
            timePicker.addOnPositiveButtonClickListener(btn -> {
                Calendar updated = Calendar.getInstance();
                updated.setTimeInMillis(workingModel.targetTimestamp);
                updated.set(Calendar.HOUR_OF_DAY, timePicker.getHour());
                updated.set(Calendar.MINUTE, timePicker.getMinute());
                updated.set(Calendar.SECOND, 0);
                workingModel.targetTimestamp = updated.getTimeInMillis();
                syncDateTimeLabels.run();
                previewView.setConfig(bgConfig, workingModel);
            });
            timePicker.show(activity.getSupportFragmentManager(), "material_time_picker");
        });

        // Layout dropdown (rich custom BaseAdapter binding item_dropdown_preview.xml)
        AutoCompleteTextView menuLayout = view.findViewById(R.id.menuLayoutStyle);
        menuLayout.setAdapter(new DropdownOptionAdapter(
                activity, LAYOUT_LABELS, LAYOUT_SUBS, LAYOUT_ICONS, null, null));
        menuLayout.setText(labelForKey(workingModel.layoutStyle, LAYOUT_KEYS, LAYOUT_LABELS), false);
        menuLayout.setOnItemClickListener((parent, v1, pos, id) -> {
            workingModel.layoutStyle = LAYOUT_KEYS[pos];
            previewView.setConfig(bgConfig, workingModel);
        });

        view.findViewById(R.id.btnBrowseLayouts).setOnClickListener(v -> {
            LayoutPickerBottomSheet sheet = new LayoutPickerBottomSheet();
            sheet.setSelectedKey(workingModel.layoutStyle);
            sheet.setBaseModel(workingModel);
            sheet.setListener((layoutKey, layoutName) -> {
                workingModel.layoutStyle = layoutKey;
                menuLayout.setText(labelForKey(layoutKey, LAYOUT_KEYS, LAYOUT_LABELS), false);
                previewView.setConfig(bgConfig, workingModel);
            });
            sheet.show(activity.getSupportFragmentManager(), "layout_picker");
        });

        // Transition animation dropdown
        AutoCompleteTextView menuAnim = view.findViewById(R.id.menuAnimationStyle);
        menuAnim.setAdapter(new DropdownOptionAdapter(
                activity, ANIM_LABELS, ANIM_SUBS, ANIM_ICONS, null, null));
        menuAnim.setText(labelForKey(workingModel.animationStyle, ANIM_KEYS, ANIM_LABELS), false);
        menuAnim.setOnItemClickListener((parent, v1, pos, id) -> {
            workingModel.animationStyle = ANIM_KEYS[pos];
            previewView.forceTestAnimation();
        });

        // Placement presets dropdown
        AutoCompleteTextView menuPos = view.findViewById(R.id.menuPositionPreset);
        menuPos.setAdapter(new DropdownOptionAdapter(
                activity, POS_LABELS, POS_SUBS, null, POS_Y_VALUES, null));
        int closestPos = 1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < POS_Y_VALUES.length; i++) {
            float d = Math.abs(workingModel.yOffset - POS_Y_VALUES[i]);
            if (d < bestDist) {
                bestDist = d;
                closestPos = i;
            }
        }
        menuPos.setText(POS_LABELS[closestPos], false);
        menuPos.setOnItemClickListener((parent, v1, pos, id) -> {
            workingModel.xOffset = 0.5f;
            workingModel.yOffset = POS_Y_VALUES[pos];
        });

        // Font selector
        MaterialButton btnFont = view.findViewById(R.id.btnSelectFont);
        FontManager.FontItem initialFont = FontManager.getInstance().getFontItem(workingModel.fontFamily);
        btnFont.setText("Typography: " + (initialFont != null ? initialFont.name : workingModel.fontFamily));
        btnFont.setOnClickListener(v -> {
            FontPickerBottomSheet sheet = new FontPickerBottomSheet();
            sheet.setSelectedFont(workingModel.fontFamily);
            sheet.setCurrentTitle(workingModel.title);
            sheet.setListener((fontKey, fontDisplayName) -> {
                workingModel.fontFamily = fontKey;
                btnFont.setText("Typography: " + fontDisplayName);
                previewView.setConfig(bgConfig, workingModel);
            });
            sheet.show(activity.getSupportFragmentManager(), "font_picker");
        });

        // Digit Color Format (Solid vs Gradient)
        AutoCompleteTextView menuColorFormat = view.findViewById(R.id.menuColorFormat);
        MaterialButton btnSolidColor = view.findViewById(R.id.btnSolidCountColor);
        LinearLayout layoutGradOptions = view.findViewById(R.id.layoutCountGradientOptions);
        TextView tvGradAngle = view.findViewById(R.id.tvCountGradAngle);
        Slider sliderGradAngle = view.findViewById(R.id.sliderCountGradAngle);
        MaterialButton btnStartColor = view.findViewById(R.id.btnCountStartColor);
        MaterialButton btnEndColor = view.findViewById(R.id.btnCountEndColor);

        int[] fillSwatchTypes = { 0, 1 };
        menuColorFormat.setAdapter(new DropdownOptionAdapter(
                activity, COLOR_FORMAT_LABELS, COLOR_FORMAT_SUBS, null, null, fillSwatchTypes));

        Runnable syncDigitColorUi = () -> {
            boolean useGrad = workingModel.countGradient != null && workingModel.countGradient.enabled;
            menuColorFormat.setText(COLOR_FORMAT_LABELS[useGrad ? 1 : 0], false);
            btnSolidColor.setVisibility(useGrad ? View.GONE : View.VISIBLE);
            layoutGradOptions.setVisibility(useGrad ? View.VISIBLE : View.GONE);

            applySwatchButton(activity, btnSolidColor, workingModel.countColor, "Digit Color");
            if (workingModel.countGradient != null) {
                int snapped = Math.max(0, Math.min(360, Math.round(workingModel.countGradient.angle / 15f) * 15));
                workingModel.countGradient.angle = snapped;
                sliderGradAngle.setValue(snapped);
                tvGradAngle.setText("Gradient Angle: " + snapped + "°");
                applySwatchButton(activity, btnStartColor, workingModel.countGradient.startColor, "Start");
                applySwatchButton(activity, btnEndColor, workingModel.countGradient.endColor, "End");
            }
        };
        syncDigitColorUi.run();

        menuColorFormat.setOnItemClickListener((parent, v1, pos, id) -> {
            if (workingModel.countGradient == null) {
                workingModel.countGradient = new GradientConfig(
                        false, GradientConfig.TYPE_LINEAR, 135, workingModel.countColor, Color.parseColor("#38BDF8"));
            }
            workingModel.countGradient.enabled = (pos == 1);
            syncDigitColorUi.run();
            previewView.setConfig(bgConfig, workingModel);
        });

        btnSolidColor.setOnClickListener(
                v -> ColorPickerDialog.show(activity, "Solid Digit Color", workingModel.countColor, color -> {
                    workingModel.countColor = color;
                    syncDigitColorUi.run();
                    previewView.setConfig(bgConfig, workingModel);
                }));

        sliderGradAngle.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser || workingModel.countGradient == null)
                return;
            workingModel.countGradient.angle = Math.round(value);
            tvGradAngle.setText("Gradient Angle: " + workingModel.countGradient.angle + "°");
            previewView.setConfig(bgConfig, workingModel);
        });

        btnStartColor.setOnClickListener(v -> ColorPickerDialog.show(activity, "Gradient Start Color",
                workingModel.countGradient.startColor, color -> {
                    workingModel.countGradient.startColor = color;
                    syncDigitColorUi.run();
                    previewView.setConfig(bgConfig, workingModel);
                }));

        btnEndColor.setOnClickListener(v -> ColorPickerDialog.show(activity, "Gradient End Color",
                workingModel.countGradient.endColor, color -> {
                    workingModel.countGradient.endColor = color;
                    syncDigitColorUi.run();
                    previewView.setConfig(bgConfig, workingModel);
                }));

        MaterialSwitch switchEnabled = view.findViewById(R.id.switchEditorCounterEnabled);
        MaterialCheckBox cbHome = view.findViewById(R.id.cbShowOnHome);
        MaterialCheckBox cbLock = view.findViewById(R.id.cbShowOnLock);
        switchEnabled.setChecked(existingCounter == null || existingCounter.isEnabled);
        cbHome.setChecked(existingCounter == null || existingCounter.isVisibleOnWallpaper);
        cbLock.setChecked(existingCounter == null || existingCounter.isVisibleOnLockWallpaper);

        view.findViewById(R.id.btnCloseDialog).setOnClickListener(v -> dialog.dismiss());
        view.findViewById(R.id.btnCancel).setOnClickListener(v -> dialog.dismiss());
        view.findViewById(R.id.btnSave).setOnClickListener(v -> {
            String titleStr = inputTitle.getText() != null ? inputTitle.getText().toString().trim() : "";
            if (titleStr.isEmpty()) {
                titleStr = "Untitled Event";
            }
            workingModel.title = titleStr;
            workingModel.isEnabled = switchEnabled.isChecked();
            workingModel.isVisibleOnWallpaper = cbHome.isChecked();
            workingModel.isVisibleOnLockWallpaper = cbLock.isChecked();
            if (listener != null) {
                listener.onSave(workingModel);
            }
            Toast.makeText(activity, "Counter saved", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });

        dialog.show();
    }

    private static String labelForKey(String key, String[] keys, String[] labels) {
        if (key != null) {
            for (int i = 0; i < keys.length; i++) {
                if (keys[i].equals(key))
                    return labels[i];
            }
        }
        return labels[0];
    }

    private static void applyModeToggleStyle(AppCompatActivity activity, MaterialButton btn, boolean active) {
        if (active) {
            btn.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.primary)));
            btn.setTextColor(ContextCompat.getColor(activity, R.color.bg_dark));
            btn.setStrokeWidth(0);
        } else {
            btn.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.bg_surface_elevated)));
            btn.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary));
            btn.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.border_card)));
            btn.setStrokeWidth(Math.max(1, (int) activity.getResources().getDisplayMetrics().density));
        }
    }

    /**
     * Renders color selector buttons cleanly on dark surface with an embedded
     * circular swatch
     * so light colors (like #FFFFFF) remain readable without glaring white button
     * fills.
     */
    private static void applySwatchButton(AppCompatActivity activity, MaterialButton btn, int color, String prefix) {
        float d = activity.getResources().getDisplayMetrics().density;
        btn.setBackgroundTintList(
                ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.bg_surface_elevated)));
        btn.setTextColor(ContextCompat.getColor(activity, R.color.text_primary));
        btn.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.border_card)));
        btn.setStrokeWidth(Math.max(1, (int) d));

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        dot.setStroke(Math.max(1, (int) d), Color.parseColor("#475569"));
        int sz = (int) (16 * d);
        dot.setBounds(0, 0, sz, sz);
        btn.setIconTint(null);
        btn.setIcon(dot);
        btn.setIconSize(sz);
        btn.setIconPadding((int) (8 * d));

        String hex = String.format(Locale.US, "#%06X", (0xFFFFFF & color));
        btn.setText(prefix != null ? (prefix + "  " + hex) : hex);
    }

    private static class DropdownOptionAdapter extends BaseAdapter implements Filterable {
        private final Context context;
        private final String[] titles;
        private final String[] subtitles;
        private final int[] icons;
        private final float[] posY;
        private final int[] swatchTypes;

        DropdownOptionAdapter(Context context, String[] titles, String[] subtitles,
                int[] icons, float[] posY, int[] swatchTypes) {
            this.context = context;
            this.titles = titles;
            this.subtitles = subtitles;
            this.icons = icons;
            this.posY = posY;
            this.swatchTypes = swatchTypes;
        }

        @Override
        public int getCount() {
            return titles.length;
        }

        @Override
        public String getItem(int position) {
            return titles[position];
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView != null
                    ? convertView
                    : LayoutInflater.from(context).inflate(R.layout.item_dropdown_preview, parent, false);

            ImageView ivIcon = v.findViewById(R.id.ivPreviewIcon);
            View vSwatch = v.findViewById(R.id.vPreviewSwatch);
            FrameLayout vMiniPhone = v.findViewById(R.id.vMiniPhoneFrame);
            View vDot = v.findViewById(R.id.vPositionDot);
            TextView tvTitle = v.findViewById(R.id.tvDropdownTitle);
            TextView tvSub = v.findViewById(R.id.tvDropdownSubtitle);
            TextView tvBadge = v.findViewById(R.id.tvDropdownBadge);

            tvTitle.setText(titles[position]);
            if (subtitles != null && position < subtitles.length) {
                tvSub.setText(subtitles[position]);
                tvSub.setVisibility(View.VISIBLE);
            } else {
                tvSub.setVisibility(View.GONE);
            }
            tvBadge.setVisibility(View.GONE);

            ivIcon.setVisibility(View.GONE);
            vSwatch.setVisibility(View.GONE);
            vMiniPhone.setVisibility(View.GONE);

            if (icons != null && position < icons.length && icons[position] != 0) {
                ivIcon.setVisibility(View.VISIBLE);
                ivIcon.setImageResource(icons[position]);
                ivIcon.clearColorFilter();
            } else if (posY != null && position < posY.length) {
                vMiniPhone.setVisibility(View.VISIBLE);
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) vDot.getLayoutParams();
                float y = posY[position];
                lp.gravity = Gravity.CENTER_HORIZONTAL
                        | (y < 0.35f ? Gravity.TOP : (y > 0.6f ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL));
                int margin = (int) (4 * context.getResources().getDisplayMetrics().density);
                lp.topMargin = margin;
                lp.bottomMargin = margin;
                vDot.setLayoutParams(lp);
            } else if (swatchTypes != null && position < swatchTypes.length) {
                vSwatch.setVisibility(View.VISIBLE);
                float r = 10 * context.getResources().getDisplayMetrics().density;
                GradientDrawable gd;
                if (swatchTypes[position] == 1) {
                    gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                            new int[] { ContextCompat.getColor(context, R.color.primary),
                                    Color.parseColor("#38BDF8") });
                } else {
                    gd = new GradientDrawable();
                    gd.setColor(ContextCompat.getColor(context, R.color.primary));
                }
                gd.setCornerRadius(r);
                vSwatch.setBackground(gd);
            }

            return v;
        }

        @Override
        public Filter getFilter() {
            return new Filter() {
                @Override
                protected FilterResults performFiltering(CharSequence constraint) {
                    FilterResults results = new FilterResults();
                    results.values = titles;
                    results.count = titles.length;
                    return results;
                }

                @Override
                protected void publishResults(CharSequence constraint, FilterResults results) {
                    notifyDataSetChanged();
                }
            };
        }
    }
}
