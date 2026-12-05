package com.buddyapps.adoff.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * Icon-based Material 3-inspired bottom navigation bar component.
 */
public class NavBarView extends LinearLayout {

    public interface OnTabSelectedListener {
        void onTabSelected(int index);
    }

    private final FrameLayout[] pillContainers;
    private final ImageView[] iconViews;
    private int selectedIndex = 0;
    private OnTabSelectedListener listener;

    public NavBarView(Context c, int[] iconResIds, String[] descriptions) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(UiTheme.SURFACE);
        setElevation(UiTheme.dp(c, 12));

        int count = iconResIds.length;
        pillContainers = new FrameLayout[count];
        iconViews = new ImageView[count];

        for (int i = 0; i < count; i++) {
            final int index = i;

            FrameLayout tabSlot = new FrameLayout(c);
            tabSlot.setContentDescription(descriptions[i]);
            tabSlot.setClickable(true);
            tabSlot.setFocusable(true);
            tabSlot.setBackground(UiKit.rippleSurface(
                    c, Color.TRANSPARENT, UiTheme.adjustAlpha(UiTheme.EMERALD_LIGHT, 0.14f), 0, 0f, 16));
            int slotPad = UiTheme.dp(c, 8);
            tabSlot.setPadding(slotPad, UiTheme.dp(c, 10), slotPad, UiTheme.dp(c, 10));

            FrameLayout pill = new FrameLayout(c);
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                    UiTheme.dp(c, 58), UiTheme.dp(c, 36), Gravity.CENTER);
            pill.setLayoutParams(plp);

            ImageView icon = new ImageView(c);
            icon.setImageResource(iconResIds[i]);
            int iconSize = UiTheme.dp(c, 22);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER);
            icon.setLayoutParams(ilp);

            pill.addView(icon);
            tabSlot.addView(pill);

            pillContainers[i] = pill;
            iconViews[i] = icon;

            tabSlot.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    setSelected(index, true);
                }
            });

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = UiTheme.dp(c, 4);
            tlp.rightMargin = UiTheme.dp(c, 4);
            addView(tabSlot, tlp);
        }

        applySelection();
    }

    public void setOnTabSelectedListener(OnTabSelectedListener listener) {
        this.listener = listener;
    }

    public void setSelected(int index, boolean notify) {
        if (index < 0 || index >= pillContainers.length) return;
        selectedIndex = index;
        applySelection();
        if (notify && listener != null) {
            listener.onTabSelected(index);
        }
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    private void applySelection() {
        Context c = getContext();
        for (int i = 0; i < pillContainers.length; i++) {
            boolean active = (i == selectedIndex);
            pillContainers[i].setSelected(active);
            if (active) {
                pillContainers[i].setBackground(UiKit.roundedRect(
                        c, UiTheme.EMERALD_DIM, UiTheme.BORDER_ACTIVE, 1f, 999));
                iconViews[i].setColorFilter(UiTheme.EMERALD_LIGHT);
            } else {
                pillContainers[i].setBackground(null);
                iconViews[i].setColorFilter(UiTheme.TEXT_MUTED);
            }
        }
    }
}
