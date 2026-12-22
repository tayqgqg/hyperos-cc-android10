package id.hyperoscc.probe;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;

/** v0.39.79: large connectivity panel (long press on airplane / WiFi / data / Bluetooth / hotspot). Drives the real SystemUI tiles. */
final class ExpandedConnect extends FrameLayout implements View.OnClickListener, View.OnLongClickListener, Runnable {
    interface Listener { void openSettings(String spec); void closed(); }

    private static final class Item {
        String spec; Object tile; View root; TextView title, sub; ImageView icon; GradientDrawable circle;
    }

    private final Context sysui;
    private final Contract.Sink out;
    private final Listener listener;
    private final float d;
    private final ArrayList<Item> items = new ArrayList<Item>();
    private final LinearLayout column;

    private static final String[] CHOICES = { "airplane", "wifi", "cell", "bt", "hotspot", "cast", "gps", "nfc", "vpn" };
    private boolean choosing;

    ExpandedConnect(Context sysui, Contract.Sink out, Listener listener, boolean choosing) {
        super(sysui);
        this.sysui = sysui; this.out = out; this.listener = listener; this.choosing = choosing;
        d = sysui.getResources().getDisplayMetrics().density;
        setBackgroundColor(0xEE101012); // opaque enough that the grid does not show through
        setOnClickListener(this); // tap outside closes
        column = new LinearLayout(sysui);
        column.setOrientation(LinearLayout.VERTICAL);
        LayoutParams lp = new LayoutParams(Math.round(sysui.getResources().getDisplayMetrics().widthPixels * 0.82f), -2, Gravity.CENTER);
        addView(column, lp);
        ArrayList<String> chosen = GroupCard.load(sysui);
        if (!choosing) {
            for (int n = 0; n < chosen.size(); n++) {
                if (n >= 4) wide(chosen.get(n));
                else if (n % 2 == 0) row(chosen.get(n), n + 1 < chosen.size() ? chosen.get(n + 1) : null);
            }
        } else {
            ArrayList<String> all = new ArrayList<String>(chosen);
            for (String spec : CHOICES) if (!all.contains(spec)) all.add(spec);
            String share = shareSpec();
            if (share != null && !all.contains(share)) all.add(share);
            for (String spec : all) wide(spec);
        }
        setAlpha(0f); column.setScaleX(0.85f); column.setScaleY(0.85f);
        animate().alpha(1f).setDuration(200).start();
        column.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
    }

    boolean empty() { return items.isEmpty(); }

    private String shareSpec() {
        try {
            for (Object key : Tiles.map(Tiles.realHost(sysui)).keySet()) if (String.valueOf(key).toLowerCase().contains("mishare")) return String.valueOf(key);
        } catch (Throwable t) { out.line("CONNECT share lookup FAILED: " + Stage4.chain(t)); }
        return null;
    }

    private Item item(String spec) {
        try {
            Map<?, ?> map = Tiles.map(Tiles.realHost(sysui));
            Object tile = map.get(spec);
            if (tile == null) tile = Cards.REAL.get(spec);
            if (tile == null) { out.line("CONNECT tile not found: " + spec); return null; }
            Item i = new Item();
            i.spec = spec; i.tile = tile;
            try { Tiles.method(tile.getClass(), "setListening", Object.class, boolean.class).invoke(tile, this, true); } catch (Throwable ignored) { }
            try { Tiles.method(tile.getClass(), "refreshState").invoke(tile); } catch (Throwable ignored) { }
            return i;
        } catch (Throwable t) { out.line("CONNECT " + spec + " FAILED: " + Stage4.chain(t)); return null; }
    }

    /** Builds the icon circle and the two text lines into the card. */
    private void fill(Item i, LinearLayout card, boolean tall) {
        i.circle = new GradientDrawable();
        i.circle.setShape(GradientDrawable.OVAL);
        i.icon = new ImageView(sysui);
        i.icon.setBackground(i.circle);
        int pad = Math.round(9 * d);
        i.icon.setPadding(pad, pad, pad, pad);
        card.addView(i.icon, new LinearLayout.LayoutParams(Math.round(40 * d), Math.round(40 * d)));
        LinearLayout text = new LinearLayout(sysui);
        text.setOrientation(LinearLayout.VERTICAL);
        i.title = new TextView(sysui); i.title.setTextColor(0xFFFFFFFF); i.title.setTextSize(14); i.title.setSingleLine(true);
        i.sub = new TextView(sysui); i.sub.setTextColor(0xAAFFFFFF); i.sub.setTextSize(12); i.sub.setSingleLine(true);
        text.addView(i.title); text.addView(i.sub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        if (tall) lp.topMargin = Math.round(22 * d); else lp.leftMargin = Math.round(12 * d);
        card.addView(text, lp);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x33FFFFFF); bg.setCornerRadius(28 * d);
        card.setBackground(bg);
        int p = Math.round((choosing ? 6 : 14) * d);
        card.setPadding(p, p, p, p);
        card.setOnClickListener(this);
        card.setOnLongClickListener(this);
        i.root = card;
        items.add(i);
        update(i);
    }

    private void row(String left, String right) {
        LinearLayout row = new LinearLayout(sysui);
        for (String spec : new String[] { left, right }) {
            if (spec == null) continue;
            Item i = item(spec);
            if (i == null) continue;
            LinearLayout card = new LinearLayout(sysui);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.round(128 * d), 1f);
            lp.setMargins(Math.round(5 * d), Math.round(5 * d), Math.round(5 * d), Math.round(5 * d));
            row.addView(card, lp);
            fill(i, card, true);
        }
        column.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void wide(String spec) {
        Item i = item(spec);
        if (i == null) return;
        LinearLayout card = new LinearLayout(sysui);
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.round((choosing ? 52 : 68) * d));
        lp.setMargins(Math.round(5 * d), Math.round(5 * d), Math.round(5 * d), Math.round(5 * d));
        column.addView(card, lp);
        fill(i, card, false);
    }

    private void update(Item i) {
        try {
            Object state = Tiles.method(i.tile.getClass(), "getState").invoke(i.tile);
            boolean on = Integer.valueOf(2).equals(value(state, "state"));
            Object label = value(state, "label"), second = value(state, "secondaryLabel");
            i.title.setText(label == null ? i.spec : String.valueOf(label));
            i.sub.setText(second != null && String.valueOf(second).length() > 0 ? String.valueOf(second) : on ? "Aktif" : "Nonaktif");
            if (choosing) i.sub.setText(GroupCard.load(sysui).contains(i.spec) ? "\u2713 Di kartu" : "Ketuk untuk menambah");
            i.circle.setColor(!on ? 0x44FFFFFF : "cell".equals(i.spec) ? 0xFF34C759 : 0xFF2B7BFF);
            Object icon = value(state, "icon");
            Object supplier = value(state, "iconSupplier");
            if (supplier instanceof java.util.function.Supplier) icon = ((java.util.function.Supplier<?>) supplier).get();
            if (icon != null) {
                Drawable drawable = (Drawable) Tiles.method(icon.getClass(), "getDrawable", Context.class).invoke(icon, sysui);
                if (drawable != null) {
                    if (drawable.getConstantState() != null) drawable = drawable.getConstantState().newDrawable().mutate();
                    drawable.setTint(0xFFFFFFFF);
                    i.icon.setImageDrawable(drawable);
                }
            }
        } catch (Throwable t) { i.title.setText(i.spec); }
    }

    private static Object value(Object o, String name) throws IllegalAccessException {
        try { Field f = o.getClass().getField(name); return f.get(o); }
        catch (NoSuchFieldException e) { return null; }
    }

    @Override public void run() {
        for (Item i : items) update(i);
        postDelayed(this, 300);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(this); }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(this);
        for (Item i : items) {
            try { Tiles.method(i.tile.getClass(), "setListening", Object.class, boolean.class).invoke(i.tile, this, false); } catch (Throwable ignored) { }
        }
        super.onDetachedFromWindow();
    }

    @Override public void onClick(View v) {
        if (v == this) { listener.closed(); return; }
        for (Item i : items) {
            if (i.root != v) continue;
            if (choosing) { toggle(i.spec); update(i); continue; }
            try { Tiles.method(i.tile.getClass(), "click").invoke(i.tile); out.line("CONNECT click " + i.spec); }
            catch (Throwable t) { out.line("CONNECT click " + i.spec + " FAILED: " + Stage4.chain(t)); }
        }
    }

    /** The first four chosen tiles are on the card, in the order they were added. */
    private void toggle(String spec) {
        try {
            ArrayList<String> list = GroupCard.load(sysui);
            if (!list.remove(spec)) list.add(spec);
            GroupCard.save(sysui, list);
        } catch (java.io.IOException e) { out.line("GROUP save FAILED: " + e); }
    }

    @Override public boolean onLongClick(View v) {
        if (!choosing) for (Item i : items) if (i.root == v) { listener.openSettings(i.spec); return true; }
        return false;
    }
}
