package com.dualmesh.hub;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** Native presentation components. Callers supply state and dispatch actions. */
final class HubPresentation {
    private final HubUi ui;

    HubPresentation(HubUi ui) {
        this.ui = ui;
    }

    LinearLayout toolbar(String title) {
        LinearLayout bar = ui.row();
        bar.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        TextView heading = ui.strong(title, 18);
        ui.single(heading);
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        bar.setMinimumHeight(ui.dp(52));
        return bar;
    }

    LinearLayout segments(String[] choices, String selected, Consumer<String> onSelect) {
        LinearLayout group = ui.row();
        group.setBackground(ui.shape(ui.raised, 22, Color.TRANSPARENT));
        group.setPadding(ui.dp(3), ui.dp(2), ui.dp(3), ui.dp(2));
        for (String choice : choices) {
            boolean active = choice.equals(selected);
            TextView option = ui.label(choice, 12, active ? ui.accent : ui.muted);
            option.setGravity(Gravity.CENTER);
            option.setSelected(active);
            ui.action(option, active ? ui.tint : Color.TRANSPARENT, 20, Color.TRANSPARENT,
                    () -> onSelect.accept(choice));
            group.addView(option, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        }
        return group;
    }

    LinearLayout listEntry(String icon, String title, String subtitle, String timestamp,
                           String network, int unread, Runnable onOpen) {
        LinearLayout entry = ui.row();
        entry.setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6));
        entry.setMinimumHeight(ui.dp(57));
        View avatar = ui.icon(icon, ui.accent, 18);
        avatar.setBackground(ui.shape(ui.tint, 40, Color.TRANSPARENT));
        entry.addView(avatar, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));

        LinearLayout labels = ui.column();
        labels.setPadding(ui.dp(10), 0, ui.dp(6), 0);
        TextView titleView = ui.strong(title, 14);
        ui.single(titleView);
        labels.addView(titleView);
        TextView preview = ui.label(subtitle, 13, ui.muted);
        ui.single(preview);
        preview.setPadding(0, ui.dp(3), 0, 0);
        labels.addView(preview);
        entry.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout right = ui.column();
        right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        if (!timestamp.isEmpty()) right.addView(ui.label(timestamp, 11, ui.muted));
        if (!network.isEmpty()) right.addView(ui.label(network, 10, ui.accent));
        if (unread > 0) {
            TextView badge = ui.label(Integer.toString(unread), 10, ui.onAccent);
            badge.setGravity(Gravity.CENTER);
            badge.setMinWidth(ui.dp(18));
            badge.setMinHeight(ui.dp(18));
            badge.setPadding(ui.dp(3), 0, ui.dp(3), 0);
            badge.setBackground(ui.shape(ui.accent, 12, Color.TRANSPARENT));
            badge.setContentDescription(unread + " unread");
            right.addView(badge);
        }
        entry.addView(right);
        ui.action(entry, Color.TRANSPARENT, 10, Color.TRANSPARENT, onOpen);
        entry.setContentDescription(title + ", " + subtitle);
        return entry;
    }
}
