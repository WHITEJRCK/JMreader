package com.jmreader.app;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity implements HomeView.DrawerHost {

    private HomeView home;

    // 上次构建界面时用的主题；从设置页切主题回来发现变了就整页重建。
    private int themeAtBuild = -1;

    // 上次构建界面时用的「每行显示个数」；从设置页改完回来发现变了就重建网格。
    private int gridColsAtBuild = -1;

    // 抽屉
    private DrawerRoot root;
    private View drawerPanel;
    private View scrim;
    private int drawerWidth = 0;
    private boolean drawerOpen = false;
    private boolean animating = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.applyWindow(this);
        root = new DrawerRoot(this);
        try {
            home = new HomeView(this);
            themeAtBuild = ReaderPrefs.theme(this);
            gridColsAtBuild = ReaderPrefs.gridCols(this);
            home.setDrawerHost(this);
            root.addView(home, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            setContentView(root);
        } catch (Throwable t) {
            setContentView(dumpText("启动失败", android.util.Log.getStackTraceString(t), false));
            return;
        }

        // 半透明遮罩
        buildScrimAndDrawer();

        String prev = App.readCrashLog();
        if (prev != null && prev.length() > 0) {
            root.addView(dumpText("上次崩溃日志（点此处关闭）", prev, true),
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private void buildScrimAndDrawer() {
        scrim = new View(this);
        scrim.setBackgroundColor(0x88000000);
        scrim.setAlpha(0f);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeDrawer());
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 抽屉面板（左缘滑入）
        buildDrawerPanel();
    }

    private void buildDrawerPanel() {
        // 用固定物理宽度（dp），不随屏宽按比例伸缩：横屏（宽）时抽屉仍只占左侧
        // 一小条，竖屏时也不会铺满整屏。EhViewer 的抽屉就是固定 dp 宽。
        int orientation = getResources().getConfiguration().orientation;
        int widthDp = orientation == Configuration.ORIENTATION_LANDSCAPE ? 360 : 300;
        drawerWidth = Ui.dp(this, widthDp);

        View content = home.mePanel();
        FrameLayout panel = new FrameLayout(this);
        panel.setBackgroundColor(Ui.card(this));
        panel.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                drawerWidth, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.gravity = Gravity.START | Gravity.TOP;
        panel.setLayoutParams(lp);
        panel.setTranslationX(-drawerWidth);
        panel.setVisibility(View.GONE);
        root.addView(panel);
        drawerPanel = panel;
    }

    /**
     * 自定义根容器：在事件派发给孩子之前先判断「这次向右滑是不是要拉出抽屉」。
     * <p>
     * 抽屉要能从主页任意位置向右滑打开，但又不能和主页里那一排排可以左右滚动的
     * 推荐栏目（HorizontalScrollView）打架。所以这里在 ACTION_DOWN 时先命中测试：
     * 落点如果压在某个横向滚动条上，就完全不拦截、交给它自己横向滚；否则才拦截
     * 一段「向右的横向拖拽」来跟手拉出抽屉。
     */
    private class DrawerRoot extends FrameLayout {
        private float ix, iy;
        private boolean tracking;
        private boolean overH;
        private final int slop;

        DrawerRoot(android.content.Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    ix = e.getX();
                    iy = e.getY();
                    tracking = false;
                    overH = pointOnHorizontalScroll(e);
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (tracking) return true;
                    if (drawerOpen || overH) return false;
                    float dx = e.getX() - ix;
                    float dy = e.getY() - iy;
                    // 只有明显「向右、且横向分量大于纵向」才拦截，避免和上下滚动冲突
                    if (dx > slop && dx > Math.abs(dy)) {
                        tracking = true;
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    if (tracking) {
                        float dx = e.getX() - ix;
                        if (dx < 0) dx = 0;
                        drawerPanel.setVisibility(View.VISIBLE);
                        drawerPanel.setTranslationX(Math.min(0, -drawerWidth + dx));
                        scrim.setVisibility(View.VISIBLE);
                        scrim.setAlpha(Math.min(1f, 0.6f * dx / Math.max(1, drawerWidth)));
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (tracking) {
                        tracking = false;
                        float dx = e.getX() - ix;
                        if (dx > drawerWidth * 0.3f) {
                            openDrawer();
                        } else {
                            closeDrawer();
                        }
                        return true;
                    }
                    break;
            }
            return super.onTouchEvent(e);
        }

        /** 落点是否压在某个可横向滚动的条上（是的话让条自己滚，不抢抽屉手势）。 */
        private boolean pointOnHorizontalScroll(MotionEvent e) {
            int[] loc = new int[2];
            getLocationOnScreen(loc);
            int sx = loc[0] + (int) e.getX();
            int sy = loc[1] + (int) e.getY();
            return overHorizontalScroll(home, sx, sy);
        }

        private boolean overHorizontalScroll(View v, int sx, int sy) {
            if (v instanceof HorizontalScrollView) {
                Rect r = new Rect();
                if (v.getGlobalVisibleRect(r) && r.contains(sx, sy)) return true;
                // 没落在这个条上就继续找它的兄弟/父级里其它条，不要提前返回 false。
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    if (overHorizontalScroll(g.getChildAt(i), sx, sy)) return true;
                }
            }
            return false;
        }
    }

    @Override
    public void openDrawer() {
        if (animating) return;
        animating = true;
        drawerOpen = true;
        drawerPanel.setVisibility(View.VISIBLE);
        scrim.setVisibility(View.VISIBLE);
        drawerPanel.animate().translationX(0).setDuration(200).withEndAction(() -> animating = false).start();
        scrim.animate().alpha(1f).setDuration(200).start();
    }

    private void closeDrawer() {
        if (animating) return;
        animating = true;
        drawerOpen = false;
        drawerPanel.animate().translationX(-drawerWidth).setDuration(200)
                .withEndAction(() -> {
                    animating = false;
                    drawerPanel.setVisibility(View.GONE);
                }).start();
        scrim.animate().alpha(0f).setDuration(200).withEndAction(() -> scrim.setVisibility(View.GONE)).start();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (drawerPanel == null || root == null) return;
        int widthDp = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE ? 360 : 300;
        drawerWidth = Ui.dp(this, widthDp);
        drawerPanel.setLayoutParams(new FrameLayout.LayoutParams(
                drawerWidth, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START | Gravity.TOP));
        drawerPanel.setTranslationX(drawerOpen ? 0 : -drawerWidth);
        drawerPanel.requestLayout();
        // 横竖屏切换：屏宽变了，网格列数按「自动」重新计算，重建当前 tab 的网格。
        if (home != null) home.reloadGrids();
    }

    @Override
    public void refreshMe() {
        // 重建抽屉内容（登录态变化后头部文案、退出登录等需要刷新）
        if (drawerPanel instanceof FrameLayout) {
            FrameLayout panel = (FrameLayout) drawerPanel;
            panel.removeAllViews();
            panel.addView(home.mePanel(), new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从设置页改主题/列数回来后：先刷窗口色，再判断要不要整页重建/重建网格。
        Ui.applyWindow(this);
        int theme = ReaderPrefs.theme(this);
        int cols = ReaderPrefs.gridCols(this);
        boolean themeChanged = home != null && root != null && themeAtBuild != -1 && theme != themeAtBuild;
        boolean colsChanged = home != null && root != null && gridColsAtBuild != -1 && cols != gridColsAtBuild;
        if (themeChanged) {
            themeAtBuild = theme;
            gridColsAtBuild = cols;
            // 旧 HomeView 里还有分页加载的异步任务，直接丢弃并重建整个首页，
            // 让它按新主题重新取色，否则只点「分类」再切回来才生效。
            root.removeAllViews();
            try {
                home = new HomeView(this);
                home.setDrawerHost(this);
                root.addView(home, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                // 重建抽屉面板内容（抽屉 panel 在 root 里，已被 removeAllViews 移除）
                scrim = null;
                buildScrimAndDrawer();
            } catch (Throwable t) {
                setContentView(dumpText("启动失败", android.util.Log.getStackTraceString(t), false));
            }
        } else if (colsChanged) {
            gridColsAtBuild = cols;
            // 只改了每行显示个数：保留当前 tab，重建网格即可，无需整页重建。
            if (home != null) home.reloadGrids();
        }
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        if (home != null && home.handleBack()) return;
        super.onBackPressed();
    }

    private ScrollView dumpText(String head, String body, boolean dismissible) {
        LinearLayout col = Ui.col(this);
        col.setBackgroundColor(Ui.bg(this));

        TextView h = Ui.text(this, head, 14, Color.parseColor("#DD0000"));
        h.setPadding(24, 24, 24, 8);
        col.addView(h);

        TextView tv = new TextView(this);
        tv.setText(body);
        tv.setTextSize(11);
        tv.setTextColor(Ui.fg(this));
        tv.setPadding(24, 0, 24, 24);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        col.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (dismissible) {
            TextView close = Ui.button(this, "关闭");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(24, 8, 24, 24);
            col.addView(close, lp);
            close.setOnClickListener(v -> {
                ViewGroup parent = (ViewGroup) col.getParent();
                if (parent != null) parent.removeView(col);
            });
        }

        ScrollView outer = new ScrollView(this);
        outer.addView(col);
        return outer;
    }
}
