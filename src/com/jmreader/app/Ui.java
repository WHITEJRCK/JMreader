package com.jmreader.app;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 视图小工具：dp、圆角背景、常用控件的快捷构造。 */
public final class Ui {

    public static final int ACCENT = 0xFF1E88E5;
    public static final int TEXT = 0xFF212121;
    public static final int TEXT2 = 0xFF757575;
    public static final int BG = 0xFFF7F7F7;

    private Ui() {
    }

    /** 是否处于暗色主题（亮 / 暗 / 跟随系统 三档）。 */
    public static boolean isDark(Context c) {
        int t = ReaderPrefs.theme(c);
        if (t == ReaderPrefs.THEME_DARK) return true;
        if (t == ReaderPrefs.THEME_SYSTEM) {
            int night = c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            return night == Configuration.UI_MODE_NIGHT_YES;
        }
        return false;
    }

    // ---------------------------------------------------------- 主题取色
    // 所有页面统一从这里取背景/文字色，保证切换主题后每个界面都跟着变。

    /** 页面底色（暗色用深灰，亮色用浅灰 BG）。 */
    public static int bg(Context c) {
        return isDark(c) ? 0xFF121212 : BG;
    }

    /** 卡片/区块底色。 */
    public static int card(Context c) {
        return isDark(c) ? 0xFF1E1E1E : 0xFFFFFFFF;
    }

    /** 主文字色。 */
    public static int fg(Context c) {
        return isDark(c) ? 0xFFE0E0E0 : TEXT;
    }

    /** 次要文字色。 */
    public static int fg2(Context c) {
        return isDark(c) ? 0xFF9E9E9E : TEXT2;
    }

    /** 分隔线色。 */
    public static int divider(Context c) {
        return isDark(c) ? 0xFF2A2A2A : 0xFFEEEEEE;
    }

    /** 图片占位色（未加载时的封面底）。 */
    public static int placeholder(Context c) {
        return isDark(c) ? 0xFF2A2A2A : 0xFFE8E8E8;
    }

    /** 输入框/浅色块底色。 */
    public static int inputBg(Context c) {
        return isDark(c) ? 0xFF2A2A2A : 0xFFF2F2F2;
    }

    /** 强调色浅底（分卷格子等），暗色用深蓝灰。 */
    public static int tint(Context c) {
        return isDark(c) ? 0xFF1A2A3A : 0xFFF4F7FB;
    }

    /** 按主题设置窗口背景、状态栏/导航栏颜色。 */
    public static void applyWindow(Activity a) {
        boolean dark = isDark(a);
        int sb = dark ? 0xFF121212 : ACCENT;
        if (Build.VERSION.SDK_INT >= 21) {
            a.getWindow().setStatusBarColor(sb);
            a.getWindow().setNavigationBarColor(dark ? 0xFF121212 : 0xFF000000);
        }
        a.getWindow().getDecorView().setBackgroundColor(dark ? 0xFF121212 : BG);
    }

    public static int dp(Context c, float v) {
        return (int) (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()) + 0.5f);
    }

    public static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable roundStroke(int fill, int stroke, float radiusDp, Context c) {
        GradientDrawable g = round(fill, radiusDp, c);
        g.setStroke(dp(c, 1), stroke);
        return g;
    }

    /** 给 view 加四个角的圆角裁剪（用于封面图，统一封面顶对齐 + 圆角）。 */
    public static void clipCorners(final View v, final float radiusDp) {
        if (Build.VERSION.SDK_INT < 21) return;
        final float r = dp(v.getContext(), radiusDp);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * 用圆形 Path 把位图画成四角圆角（返回新 Bitmap）。
     * 部分机型 ViewOutlineProvider 对 ImageView 的裁剪会因控件测量延迟/复用失效，
     * 这里直接把封面像素画成圆角，保证首页/分类/收藏等所有封面四角都真正圆角。
     */
    public static Bitmap roundBitmap(Bitmap src, float radiusDp, Context c) {
        if (src == null || src.getWidth() <= 0 || src.getHeight() <= 0) return src;
        int w = src.getWidth(), h = src.getHeight();
        float r = Math.min(dp(c, radiusDp), Math.min(w, h) / 2f);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Path p = new Path();
        RectF rect = new RectF(0, 0, w, h);
        p.addRoundRect(rect, r, r, Path.Direction.CW);
        cv.clipPath(p);
        cv.drawBitmap(src, 0, 0, null);
        return out;
    }

    /**
     * 把封面按目标宽高「居中裁切 + 缩放 + 四角圆角」一次做完，返回恰好 outW×outH 的位图。
     * roundBitmap 的问题：它在原始位图上画圆角，但 ImageView 是 CENTER_CROP，之后还会再裁切
     * 一次，把刚画好的顶部（或左右）圆角裁掉，于是出现「顶部没有 r 角、只有底部有」。
     * 这里先按视图宽高比居中裁切、再缩放到精确尺寸，最后画圆角，圆角一定落在视图边界上。
     */
    public static Bitmap roundCover(Bitmap src, float radiusDp, Context c, int outW, int outH) {
        if (src == null || outW <= 0 || outH <= 0) return src;
        if (src.getWidth() <= 0 || src.getHeight() <= 0) return src;
        float viewRatio = (float) outW / outH;
        float srcRatio = (float) src.getWidth() / src.getHeight();
        int sw, sh, sx, sy;
        if (srcRatio > viewRatio) {
            // 源更宽：裁左右
            sh = src.getHeight();
            sw = Math.max(1, (int) (sh * viewRatio));
            sx = (src.getWidth() - sw) / 2;
            sy = 0;
        } else {
            // 源更高：裁上下
            sw = src.getWidth();
            sh = Math.max(1, (int) (sw / viewRatio));
            sx = 0;
            sy = (src.getHeight() - sh) / 2;
        }
        float r = Math.min(dp(c, radiusDp), Math.min(outW, outH) / 2f);
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Path p = new Path();
        RectF rect = new RectF(0, 0, outW, outH);
        p.addRoundRect(rect, r, r, Path.Direction.CW);
        cv.clipPath(p);
        Rect srcRect = new Rect(sx, sy, sx + sw, sy + sh);
        RectF dstRect = new RectF(0, 0, outW, outH);
        cv.drawBitmap(src, srcRect, dstRect, null);
        return out;
    }

    public static void toast(Context c, String msg) {
        if (c == null || msg == null) return;
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }

    public static TextView text(Context c, String s, float sizeSp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        return t;
    }

    public static TextView title(Context c, String s) {
        TextView t = text(c, s, 16, fg(c));
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    public static TextView button(Context c, String s) {
        TextView t = text(c, s, 14, Color.WHITE);
        int ph = dp(c, 16), pv = dp(c, 8);
        t.setPadding(ph, pv, ph, pv);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(ACCENT, 18, c));
        return t;
    }

    public static TextView ghostButton(Context c, String s) {
        TextView t = text(c, s, 14, ACCENT);
        int ph = dp(c, 16), pv = dp(c, 8);
        t.setPadding(ph, pv, ph, pv);
        t.setGravity(Gravity.CENTER);
        t.setBackground(roundStroke(0x00000000, ACCENT, 18, c));
        return t;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static View space(Context c, int h) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, h)));
        return v;
    }

    public static View hline(Context c) {
        View v = new View(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.topMargin = dp(c, 8);
        lp.bottomMargin = dp(c, 8);
        v.setLayoutParams(lp);
        v.setBackgroundColor(divider(c));
        return v;
    }

    /** 圆形进度圈，用于占位。 */
    public static class Spinner extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float angle;

        public Spinner(Context c) {
            super(c);
            p.setColor(ACCENT);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dp(c, 2.5f));
        }

        public void setColor(int color) {
            p.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            float r = Math.min(w, h) / 2f - p.getStrokeWidth();
            angle = (angle + 6) % 360;
            cv.drawArc(w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r, angle, 280, false, p);
            postInvalidateDelayed(16);
        }
    }
}
