package io.github.dafeiyu.noteask;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.button.MaterialButton;

final class Ui {
    static final int GREEN = Color.rgb(77,107,254), INK = Color.rgb(37,43,58), MUTED = Color.rgb(132,139,156);
    static int dp(Context c, float n) { return (int)(n * c.getResources().getDisplayMetrics().density + 0.5f); }
    static boolean compact(Context c) { return BuildConfig.PHONE_EDITION || c.getResources().getConfiguration().screenWidthDp < 600; }
    /** Own phone window padding here; leave insets available to the embedded chat. */
    static void phoneInsets(Activity activity, View root) {
        if (!BuildConfig.PHONE_EDITION) return;
        var window = activity.getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        var controller = WindowCompat.getInsetsController(window, root);
        controller.setAppearanceLightStatusBars(!FishTheme.dark(activity));
        controller.setAppearanceLightNavigationBars(!FishTheme.dark(activity));
        final int left = root.getPaddingLeft(), top = root.getPaddingTop(), right = root.getPaddingRight(), bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + Math.max(bars.bottom, keyboard));
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }
    static GradientDrawable bg(int color, float radius, Context c) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(c, radius)); return d; }
    static LinearLayout column(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    static LinearLayout row(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(android.view.Gravity.CENTER_VERTICAL); return l; }
    static TextView label(Context c, String s, int sp) { TextView t = new TextView(c); t.setText(s); t.setTextSize(sp); t.setTextColor(INK); t.setPadding(0, dp(c,4), 0, dp(c,4)); return t; }
    static MaterialButton button(Context c, String text, View.OnClickListener listener) {
        MaterialButton b = new MaterialButton(c); b.setText(text); b.setTextSize(13); b.setAllCaps(false); b.setCornerRadius(dp(c,12)); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(c,12), 0, dp(c,12), 0); b.setOnClickListener(listener); return b;
    }
    static EditText input(Context c, String hint, int lines) {
        EditText e = new EditText(c); e.setTextSize(15); e.setTextColor(INK); e.setHintTextColor(MUTED); e.setHint(hint);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setMinLines(lines); e.setMaxLines(lines + 1); e.setGravity(android.view.Gravity.TOP);
        e.setPadding(dp(c,12),dp(c,8),dp(c,12),dp(c,8)); e.setBackground(bg(Color.rgb(246,248,252),12,c));
        return e;
    }
    static void gap(LinearLayout l, int dp) { View v = new View(l.getContext()); l.addView(v,new LinearLayout.LayoutParams(1,dp(l.getContext(),dp))); }
}
