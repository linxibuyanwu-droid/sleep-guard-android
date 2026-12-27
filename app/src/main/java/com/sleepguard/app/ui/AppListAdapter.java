package com.sleepguard.app.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.sleepguard.app.R;
import com.sleepguard.app.data.InstalledAppHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AppListAdapter extends RecyclerView.Adapter<AppListAdapter.VH> {

    public interface Listener {
        void onToggleApp(InstalledAppHelper.AppEntry entry, boolean selected);

        void onLongPressApp(InstalledAppHelper.AppEntry entry);
    }

    private static final int[] MONOGRAM_COLORS = {
            0xFF4F46E5, // indigo
            0xFF7C3AED, // violet
            0xFF0284C7, // sky
            0xFF059669, // emerald
            0xFFD97706, // amber
            0xFFEA580C, // orange
            0xFFE11D48, // rose
            0xFF0D9488  // teal
    };

    private final Listener listener;
    private final List<InstalledAppHelper.AppEntry> items = new ArrayList<>();
    private final Set<String> selected = new HashSet<>();

    public AppListAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<InstalledAppHelper.AppEntry> list, Set<String> selectedPackages) {
        items.clear();
        items.addAll(list);
        selected.clear();
        selected.addAll(selectedPackages);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        InstalledAppHelper.AppEntry entry = items.get(position);
        h.tvName.setText(entry.label);
        h.tvPkg.setText(entry.packageName);
        String tag = entry.installed ? entry.category : (entry.category + " · 未安装");
        h.tvTag.setText(tag);
        if (entry.installed) {
            h.tvTag.setBackgroundResource(R.drawable.bg_pill_soft);
            h.tvTag.setTextColor(ContextCompat.getColor(h.itemView.getContext(), R.color.sg_primary));
        } else {
            h.tvTag.setBackgroundResource(R.drawable.bg_status_muted);
            h.tvTag.setTextColor(ContextCompat.getColor(h.itemView.getContext(), R.color.sg_text_muted));
        }

        h.ivIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (entry.icon != null) {
            h.ivIcon.setImageDrawable(entry.icon);
            h.ivIcon.setAlpha(1f);
        } else {
            h.ivIcon.setImageDrawable(new MonogramIconDrawable(entry.label, entry.packageName, entry.installed));
            h.ivIcon.setAlpha(1f);
        }
        h.itemView.setAlpha(entry.installed ? 1f : 0.84f);

        boolean isSelected = selected.contains(entry.packageName);
        h.cbSelected.setChecked(isSelected);

        h.itemView.setOnClickListener(v -> {
            boolean next = !selected.contains(entry.packageName);
            if (next) {
                selected.add(entry.packageName);
            } else {
                selected.remove(entry.packageName);
            }
            h.cbSelected.setChecked(next);
            if (listener != null) {
                listener.onToggleApp(entry, next);
            }
        });

        h.itemView.setOnLongClickListener(v -> {
            if (listener != null) {
                listener.onLongPressApp(entry);
            }
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvName;
        final TextView tvTag;
        final TextView tvPkg;
        final CheckBox cbSelected;

        VH(@NonNull View itemView) {
            super(itemView);
            ivIcon = itemView.findViewById(R.id.iv_app_icon);
            tvName = itemView.findViewById(R.id.tv_app_name);
            tvTag = itemView.findViewById(R.id.tv_app_tag);
            tvPkg = itemView.findViewById(R.id.tv_app_pkg);
            cbSelected = itemView.findViewById(R.id.cb_app_selected);
        }
    }

    /**
     * Generates a clean rounded-square monogram icon when an app has no launcher drawable
     * (e.g. uninstalled presets or custom packages).
     */
    static final class MonogramIconDrawable extends Drawable {
        private final String glyph;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF boundsF = new RectF();

        MonogramIconDrawable(String label, String packageName, boolean installed) {
            String source = (label != null && !label.trim().isEmpty()) ? label.trim() : (packageName == null ? "?" : packageName);
            int cp = source.codePointAt(0);
            this.glyph = new String(Character.toChars(cp)).toUpperCase();

            int hash = Math.abs((packageName == null ? source : packageName).hashCode());
            int baseColor = MONOGRAM_COLORS[hash % MONOGRAM_COLORS.length];
            bgPaint.setColor(installed ? baseColor : blendWithGray(baseColor, 0.35f));

            textPaint.setColor(Color.WHITE);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        }

        private static int blendWithGray(int color, float grayRatio) {
            int r = (int) (Color.red(color) * (1f - grayRatio) + 148 * grayRatio);
            int g = (int) (Color.green(color) * (1f - grayRatio) + 163 * grayRatio);
            int b = (int) (Color.blue(color) * (1f - grayRatio) + 184 * grayRatio);
            return Color.rgb(r, g, b);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) {
                return;
            }
            boundsF.set(b);
            float radius = Math.min(b.width(), b.height()) * 0.28f;
            canvas.drawRoundRect(boundsF, radius, radius, bgPaint);

            textPaint.setTextSize(Math.min(b.width(), b.height()) * 0.48f);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float cy = b.exactCenterY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(glyph, b.exactCenterX(), cy, textPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            bgPaint.setAlpha(alpha);
            textPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            bgPaint.setColorFilter(colorFilter);
            textPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
