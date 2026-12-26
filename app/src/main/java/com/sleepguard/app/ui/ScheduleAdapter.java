package com.sleepguard.app.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.sleepguard.app.R;
import com.sleepguard.app.core.ScheduleCalculator;
import com.sleepguard.app.core.ScheduleRule;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ScheduleAdapter extends RecyclerView.Adapter<ScheduleAdapter.VH> {

    public interface Listener {
        void onToggle(ScheduleRule rule, boolean enabled);

        void onEdit(ScheduleRule rule);

        void onDelete(ScheduleRule rule);
    }

    private final Listener listener;
    private final List<ScheduleRule> items = new ArrayList<>();
    private final SimpleDateFormat nextFmt = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);

    public ScheduleAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<ScheduleRule> rules) {
        items.clear();
        items.addAll(rules);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_schedule, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        ScheduleRule rule = items.get(position);
        h.tvTime.setText(ScheduleCalculator.formatTime(rule.hour, rule.minute));
        h.tvName.setText(rule.name);

        String appScope = rule.useGlobalApps
                ? "全局目标应用"
                : ("自定义 " + rule.customPackages.size() + " 个应用");
        String warnText = rule.preWarnSeconds > 0
                ? ("锁前 " + rule.preWarnSeconds + " 秒弹窗")
                : "无最终倒计时弹窗";
        h.tvMeta.setText(ScheduleCalculator.formatDaysSummary(rule.daysMask) + " · " + appScope + " · " + warnText);

        h.swEnabled.setOnCheckedChangeListener(null);
        h.swEnabled.setChecked(rule.enabled);
        h.swEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (listener != null) {
                listener.onToggle(rule, isChecked);
            }
        });

        if (rule.enabled) {
            long now = System.currentTimeMillis();
            long next = ScheduleCalculator.nextTriggerMillis(rule, now);
            h.tvNext.setText("下次：" + nextFmt.format(new Date(next)) + "（" + ScheduleCalculator.formatRelativeEta(next, now) + "）");
        } else {
            h.tvNext.setText("已停用");
        }

        h.btnEdit.setOnClickListener(v -> {
            if (listener != null) {
                listener.onEdit(rule);
            }
        });
        h.btnDelete.setOnClickListener(v -> {
            if (listener != null) {
                listener.onDelete(rule);
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvTime;
        final TextView tvName;
        final TextView tvMeta;
        final TextView tvNext;
        final MaterialSwitch swEnabled;
        final ImageButton btnEdit;
        final ImageButton btnDelete;

        VH(@NonNull View itemView) {
            super(itemView);
            tvTime = itemView.findViewById(R.id.tv_sched_time);
            tvName = itemView.findViewById(R.id.tv_sched_name);
            tvMeta = itemView.findViewById(R.id.tv_sched_meta);
            tvNext = itemView.findViewById(R.id.tv_sched_next);
            swEnabled = itemView.findViewById(R.id.sw_sched_enabled);
            btnEdit = itemView.findViewById(R.id.btn_sched_edit);
            btnDelete = itemView.findViewById(R.id.btn_sched_delete);
        }
    }
}
