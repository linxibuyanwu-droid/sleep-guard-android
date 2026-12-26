package com.sleepguard.app.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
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
        if (entry.icon != null) {
            h.ivIcon.setImageDrawable(entry.icon);
        } else {
            h.ivIcon.setImageResource(R.drawable.ic_app_placeholder);
        }
        h.itemView.setAlpha(entry.installed ? 1f : 0.72f);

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
}
