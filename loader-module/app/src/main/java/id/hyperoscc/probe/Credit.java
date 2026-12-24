package id.hyperoscc.probe;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.TextView;

/** "Modified by @aarsyah" under the Edit button, rebuilt from the v8 module. */
final class Credit implements Runnable, View.OnClickListener, ViewTreeObserver.OnGlobalLayoutListener {
    private static Credit me;
    private static Object live;
    private static View root;

    static void install(Object owner, View view) {
        if (view == null) return;
        if (me == null) me = new Credit();
        live = owner;
        root = view;
        view.postDelayed(me, 400);
        view.postDelayed(me, 1500);
    }

    @Override public void run() {
        root.getViewTreeObserver().removeOnGlobalLayoutListener(this);
        root.getViewTreeObserver().addOnGlobalLayoutListener(this);
        scan(root);
    }

    @Override public void onGlobalLayout() { scan(root); }

    private void scan(View v) {
        if (v instanceof LinearLayout && (v.getId() >>> 24) == 0x7f
                && "qs_customize_button".equals(v.getResources().getResourceEntryName(v.getId()))) {
            add((LinearLayout) v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i));
        }
    }

    private void add(LinearLayout button) {
        if (button.findViewWithTag("hcc_credit") != null) return;
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER_HORIZONTAL);
        View first = button.getChildAt(0);
        if (first != null) {
            ViewGroup.LayoutParams lp = first.getLayoutParams();
            lp.height = -2;
            first.setLayoutParams(lp);
        }
        TextView t = new TextView(button.getContext());
        SpannableString s = new SpannableString("Modified by @aarsyah");
        s.setSpan(new ForegroundColorSpan(0xFFFF4C4C), 12, 20, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(s);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(14f);
        t.setTypeface(Fonts.or(Typeface.DEFAULT_BOLD));
        t.setGravity(Gravity.CENTER);
        t.setPadding(40, 40, 40, 40);
        t.setTag("hcc_credit");
        t.setOnClickListener(this);
        button.addView(t, new LinearLayout.LayoutParams(-2, -2));
    }

    @Override public void onClick(View v) {
        try {
            Intent i = new Intent("android.intent.action.VIEW", Uri.parse("https://t.me/aarsyah?profile"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            v.getContext().startActivity(i);
            java.lang.reflect.Method hide = live.getClass().getDeclaredMethod("hide", String.class);
            hide.setAccessible(true);
            hide.invoke(live, "credit link");
        } catch (Throwable t) { Log.e("HyperCC", "credit click failed", t); }
    }
}
