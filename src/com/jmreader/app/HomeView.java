package com.jmreader.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 主界面：底部 2 个 tab（首页 / 分类，排行已并入分类的排序项）。「我的」已移入左侧抽屉。 */
public class HomeView extends LinearLayout {

    private static final String[] TABS = {"首页", "分类"};

    private final Api api;
    private final FrameLayout content;
    private final LinearLayout nav;
    private final TextView topTitle;
    private int tab = 0;

    private View homeView, catView;
    private TextView loading;

    /** 抽屉宿主回调：由 MainActivity 实现（打开抽屉 / 刷新「我的」面板）。 */
    public interface DrawerHost {
        void openDrawer();
        void refreshMe();
    }

    private DrawerHost drawerHost;

    public void setDrawerHost(DrawerHost h) {
        drawerHost = h;
    }

    public HomeView(Context c) {
        super(c);
        api = Api.get(c);
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.bg(c));

        // 顶栏
        LinearLayout bar = Ui.row(c);
        bar.setBackgroundColor(Ui.ACCENT);
        bar.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 10), Ui.dp(c, 10));
        TextView menu = Ui.text(c, "\u2630", 22, Color.WHITE);
        menu.setPadding(0, 0, Ui.dp(c, 14), 0);
        menu.setOnClickListener(v -> {
            if (drawerHost != null) drawerHost.openDrawer();
        });
        bar.addView(menu);

        topTitle = Ui.text(c, "JMReader", 19, Color.WHITE);
        topTitle.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(topTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 刷新按钮（常驻搜索左侧）：点击即旋转并刷新当前 tab，按钮与转圈图标位置对齐
        final TextView refreshBtn = Ui.text(c, "\u21bb", 20, Color.WHITE);
        refreshBtn.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 4), 0);
        bar.addView(refreshBtn);

        final Ui.Spinner refreshSpin = new Ui.Spinner(c);
        refreshSpin.setColor(0xFFFFFFFF);
        LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22));
        rslp.setMargins(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0);
        refreshSpin.setLayoutParams(rslp);
        refreshSpin.setVisibility(INVISIBLE);
        bar.addView(refreshSpin);

        refreshBtn.setOnClickListener(v -> {
            refreshBtn.setVisibility(INVISIBLE);
            refreshSpin.setVisibility(VISIBLE);
            refreshCurrentTab();
            v.postDelayed(() -> {
                refreshSpin.setVisibility(INVISIBLE);
                refreshBtn.setVisibility(VISIBLE);
            }, 700);
        });

        // 搜索框（点一下进入搜索页）；右侧 + 打开过滤条件（分类 + 自定义标签）
        LinearLayout searchBox = Ui.row(c);
        searchBox.setBackground(Ui.round(0x33FFFFFF, 18, c));
        searchBox.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 4), 0);
        TextView hint = Ui.text(c, "搜索漫画 / 作者 / 标签", 13, 0xCCFFFFFF);
        hint.setPadding(0, Ui.dp(c, 7), 0, Ui.dp(c, 7));
        searchBox.addView(hint, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView plus = Ui.text(c, "\uFF0B", 16, Color.WHITE);
        plus.setPadding(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2));
        searchBox.addView(plus);
        searchBox.setOnClickListener(v -> c.startActivity(new Intent(c, SearchActivity.class)));
        plus.setOnClickListener(v -> {
            Intent it = new Intent(c, SearchActivity.class);
            it.putExtra("openFilter", true);
            c.startActivity(it);
        });
        // 长按搜索框：输入 JM 号直接跳转漫画详情
        searchBox.setOnLongClickListener(v -> {
            showJmJumpDialog(c);
            return true;
        });
        bar.addView(searchBox);
        addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 内容区
        content = new FrameLayout(c);
        addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 底栏
        nav = Ui.row(c);
        nav.setBackgroundColor(Ui.card(c));
        for (int i = 0; i < TABS.length; i++) {
            nav.addView(makeTab(c, i), new LinearLayout.LayoutParams(0,
                    Ui.dp(c, 54), 1f));
        }
        addView(nav, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 54)));

        loading = Ui.text(c, "连接中…", 13, Ui.fg2(c));
        loading.setGravity(Gravity.CENTER);
        content.addView(loading, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        select(0);
        boot();
    }

    private View makeTab(Context c, int i) {
        LinearLayout box = Ui.col(c);
        box.setGravity(Gravity.CENTER);
        TextView t = Ui.text(c, TABS[i], 13, Ui.fg2(c));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        box.setTag(t);
        box.setOnClickListener(v -> select(i));
        return box;
    }

    // ------------------------------------------------------------ 启动

    private void boot() {
        api.warmUp((v, e) -> {
            if (e != null) {
                loading.setText("连接失败：" + e + "\n下拉或重新打开应用重试");
                return;
            }
            content.removeView(loading);
            select(tab);
        });
    }

    private void select(int i) {
        tab = i;
        topTitle.setText(TABS[i].equals("首页") ? "JMReader" : TABS[i]);
        for (int k = 0; k < nav.getChildCount(); k++) {
            View box = nav.getChildAt(k);
            Object tag = box.getTag();
            if (tag instanceof TextView) {
                TextView t = (TextView) tag;
                t.setTextColor(k == i ? Ui.ACCENT : Ui.fg2(getContext()));
                t.setTypeface(k == i ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
        if (content.getChildCount() == 1 && content.getChildAt(0) == loading) return;

        View v = null;
        switch (i) {
            case 0:
                if (homeView == null) homeView = buildHome();
                v = homeView;
                break;
            case 1:
                if (catView == null) catView = buildFilter("分类", true);
                v = catView;
                break;
            default:
                break;
        }
        if (v == null) return;
        content.removeAllViews();
        content.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public boolean handleBack() {
        if (tab != 0) {
            select(0);
            return true;
        }
        return false;
    }

    /** 横竖屏切换后按新屏宽重建当前 tab 的网格（列数自动变化）。 */
    public void reloadGrids() {
        homeView = null;
        catView = null;
        // 重建后仍停在当前 tab
        select(tab);
    }

    /** 刷新当前 tab（重建并重新拉数据）。 */
    private void refreshCurrentTab() {
        switch (tab) {
            case 0: homeView = null; break;
            case 1: catView = null; break;
            default: break;
        }
        select(tab);
    }

    // ------------------------------------------------------------ 首页

    private View buildHome() {
        Context c = getContext();
        ScrollView sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout root = Ui.col(c);
        root.setPadding(0, 0, 0, Ui.dp(c, 10));
        sv.addView(root);

        final LinearLayout sections = Ui.col(c);
        root.addView(sections);

        LinearLayout laterBox = Ui.col(c);
        LinearLayout laterTitle = sectionTitle(c, "最新上架");
        laterBox.addView(laterTitle);
        final LinearLayout laterGrid = Ui.col(c);
        laterBox.addView(laterGrid);
        root.addView(laterBox);

        final int[] page = {1};
        final boolean[] busy = {false};
        final boolean[] end = {false};

        // 加载更多：滚到底附近时触发
        sv.setOnScrollChangeListener((View.OnScrollChangeListener) (v, x, y, ox, oy) -> {
            if (busy[0] || end[0]) return;
            View child = sv.getChildAt(0);
            if (child == null) return;
            int rest = child.getHeight() - (y + sv.getHeight());
            if (rest < Ui.dp(c, 600)) loadLatest(laterGrid, ++page[0], busy, end);
        });

        LinearLayout spin = centerSpinner(c);
        sections.addView(spin);

        api.promote(1, (v, e) -> {
            sections.removeView(spin);
            JSONArray list = null;
            if (v instanceof JSONArray) {
                list = (JSONArray) v;
            } else if (v instanceof JSONObject) {
                list = ((JSONObject) v).optJSONArray("list");
            }
            if (list == null) {
                if (e != null) sections.addView(errorBox(c, e));
                return;
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject sec = list.optJSONObject(i);
                if (sec == null) continue;
                if ("novels".equals(sec.optString("type", ""))) continue;
                JSONArray items = sec.optJSONArray("content");
                if (items == null || items.length() == 0) continue;
                String title = sec.optString("title", "");
                if (title.length() > 0) sections.addView(sectionTitle(c, title));
                sections.addView(horizontalStrip(c, items));
            }
        });

        loadLatest(laterGrid, 1, busy, end);
        return sv;
    }

    private void loadLatest(final LinearLayout grid, final int page,
                            final boolean[] busy, final boolean[] end) {
        if (busy[0] || end[0]) return;
        busy[0] = true;
        Context c = getContext();
        api.latest(page, (v, e) -> {
            busy[0] = false;
            JSONArray arr = null;
            if (v instanceof JSONArray) {
                arr = (JSONArray) v;
            } else if (v instanceof JSONObject) {
                arr = ((JSONObject) v).optJSONArray("content");
            }
            if (arr == null && e != null) {
                end[0] = true;
                if (grid.getChildCount() == 0) grid.addView(errorBox(c, e));
                return;
            }
            List<JSONObject> list = toList(arr);
            if (list.isEmpty()) {
                end[0] = true;
                if (grid.getChildCount() == 0) {
                    TextView t = Ui.text(c, "暂无内容", 13, Ui.fg2(c));
                    t.setGravity(Gravity.CENTER);
                    t.setPadding(0, Ui.dp(c, 20), 0, Ui.dp(c, 20));
                    grid.addView(t);
                }
                return;
            }
            int cols = colsFor(c);
            for (int i = 0; i < list.size(); i += cols) {
                grid.addView(gridRow(c, list, i, cols));
            }
        });
    }

    static List<JSONObject> toListStatic(JSONArray arr) {
        return toList(arr);
    }

    private static List<JSONObject> toList(JSONArray arr) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) out.add(o);
        }
        return out;
    }

    // ------------------------------------------------------------ 通用零件

    private LinearLayout sectionTitle(Context c, String s) {
        LinearLayout box = Ui.row(c);
        box.setPadding(Ui.dp(c, 12), Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 6));
        TextView t = Ui.title(c, s);
        t.setTextSize(15);
        box.addView(t);
        return box;
    }

    private LinearLayout centerSpinner(Context c) {
        LinearLayout box = Ui.row(c);
        box.setGravity(Gravity.CENTER);
        box.setPadding(0, Ui.dp(c, 40), 0, Ui.dp(c, 40));
        Ui.Spinner sp = new Ui.Spinner(c);
        box.addView(sp, new LinearLayout.LayoutParams(Ui.dp(c, 26), Ui.dp(c, 26)));
        return box;
    }

    private LinearLayout errorBox(Context c, String msg) {
        LinearLayout box = Ui.col(c);
        box.setGravity(Gravity.CENTER);
        box.setPadding(Ui.dp(c, 20), Ui.dp(c, 30), Ui.dp(c, 20), Ui.dp(c, 30));
        TextView t = Ui.text(c, "加载失败：" + msg, 13, Ui.fg2(c));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        return box;
    }

    /** 横向滚动的一排封面。 */
    private View horizontalStrip(Context c, JSONArray items) {
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = Ui.row(c);
        row.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
        hs.addView(row);
        int w = Ui.dp(c, 104);
        int n = Math.min(items.length(), 24);
        for (int i = 0; i < n; i++) {
            final JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            LinearLayout cell = Ui.col(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0);
            cell.setLayoutParams(lp);
            cell.addView(coverView(c, o, w));
            TextView t = Ui.text(c, o.optString("name", ""), 11, Ui.fg(c));
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(0, Ui.dp(c, 4), 0, 0);
            cell.addView(t);
            cell.setOnClickListener(v -> openComic(o));
            row.addView(cell);
        }
        LinearLayout outer = Ui.col(c);
        outer.addView(hs);
        outer.setPadding(0, 0, 0, Ui.dp(c, 6));
        return outer;
    }

    private View coverView(Context c, JSONObject o, int w) {
        RoundImageView iv = new RoundImageView(c);
        iv.setRadiusDp(10);
        iv.setBackground(Ui.round(Ui.placeholder(c), 6, c));
        int h = (int) (w * 1.38f);
        iv.setLayoutParams(new LinearLayout.LayoutParams(w, h));
        return bindCover(c, iv, o, w);
    }

    /** 宽度交给父容器（weight），高度按 3:4 比例写死。 */
    private View flexCover(Context c, JSONObject o, int w) {
        RoundImageView iv = new RoundImageView(c);
        iv.setRadiusDp(10);
        iv.setBackground(Ui.round(Ui.placeholder(c), 6, c));
        iv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (w * 1.38f)));
        return bindCover(c, iv, o, w);
    }

    private View bindCover(Context c, ImageView iv, JSONObject o, int w) {
        String url = api.coverUrl(o.optString("id", ""), o.optString("addtime", ""));
        iv.setTag(url);
        // 圆角与居中裁切都交给 RoundImageView 在绘制阶段处理，
        // 这里直接给原图，避免「先裁一次、再被 CENTER_CROP 裁一次」把顶部圆角削掉。
        Img.get(c).load(url, w, 0, new Img.Cb() {
            @Override
            public void ok(android.graphics.Bitmap bm) {
                if (url.equals(iv.getTag())) iv.setImageBitmap(bm);
            }

            @Override
            public void fail(String e) {
            }
        });
        return iv;
    }

    /** 按屏幕宽度（或用户设置）决定一行几本。 */
    static int colsFor(Context c) {
        return ReaderPrefs.gridColsResolved(c);
    }

    /** 一行 cols 本。cols<=3 时用「左图右文（标题下带 tag）」，否则竖排卡片。 */
    private LinearLayout gridRow(Context c, List<JSONObject> list, int from, int cols) {
        LinearLayout row = Ui.row(c);
        row.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), 0);
        int w = c.getResources().getDisplayMetrics().widthPixels;
        int cellW = w / cols - Ui.dp(c, 12);
        for (int i = 0; i < cols; i++) {
            int idx = from + i;
            if (idx >= list.size()) {
                // 占位，保持对齐
                LinearLayout gap = Ui.col(c);
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                glp.setMargins(Ui.dp(c, 4), 0, Ui.dp(c, 4), Ui.dp(c, 8));
                gap.setLayoutParams(glp);
                row.addView(gap);
                continue;
            }
            JSONObject o = list.get(idx);
            LinearLayout cell = Ui.col(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(c, 4), 0, Ui.dp(c, 4), Ui.dp(c, 8));
            cell.setLayoutParams(lp);
            if (cols <= 3) {
                cell.addView(coverRightRow(c, o, cellW));
            } else {
                cell.addView(flexCover(c, o, cellW));
                TextView t = Ui.text(c, o.optString("name", ""), 12, Ui.fg(c));
                t.setMaxLines(2);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.setPadding(0, Ui.dp(c, 4), 0, 0);
                cell.addView(t);
                TextView sub = Ui.text(c, o.optString("author", ""), 10, Ui.fg2(c));
                sub.setMaxLines(1);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                cell.addView(sub);
            }
            cell.setOnClickListener(v -> openComic(o));
            row.addView(cell);
        }
        return row;
    }

    /** 左图右文：左侧封面固定高，右侧竖排标题 + tag 行。 */
    private View coverRightRow(Context c, JSONObject o, int cellW) {
        LinearLayout box = Ui.row(c);
        int coverW = Ui.dp(c, 96);
        RoundImageView iv = new RoundImageView(c);
        iv.setRadiusDp(10);
        iv.setBackground(Ui.round(Ui.placeholder(c), 6, c));
        iv.setLayoutParams(new LinearLayout.LayoutParams(coverW, (int) (coverW * 1.38f)));
        String url = api.coverUrl(o.optString("id", ""), o.optString("addtime", ""));
        iv.setTag(url);
        Img.get(c).load(url, coverW, 0, new Img.Cb() {
            @Override
            public void ok(android.graphics.Bitmap bm) {
                if (url.equals(iv.getTag())) iv.setImageBitmap(bm);
            }

            @Override
            public void fail(String e) {
            }
        });
        box.addView(iv);

        LinearLayout right = Ui.col(c);
        right.setPadding(Ui.dp(c, 10), 0, 0, 0);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        right.setLayoutParams(rlp);

        TextView t = Ui.text(c, o.optString("name", ""), 13, Ui.fg(c));
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        right.addView(t);

        TextView sub = Ui.text(c, o.optString("author", ""), 10, Ui.fg2(c));
        sub.setMaxLines(1);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        right.addView(sub);

        String tag = firstTag(o);
        if (tag.length() > 0) {
            TextView tg = Ui.text(c, tag, 10, Ui.fg2(c));
            tg.setMaxLines(1);
            tg.setEllipsize(android.text.TextUtils.TruncateAt.END);
            right.addView(tg);
        }
        box.addView(right);
        return box;
    }

    /** 取 o 里 tags 数组的前若干项，用「 · 」连接成一行（标签显示更完整）。 */
    static String firstTag(JSONObject o) {
        JSONArray ts = o.optJSONArray("tags");
        if (ts != null && ts.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < ts.length() && i < 4; i++) {
                String v = ts.optString(i, "");
                if (v.length() == 0) continue;
                if (sb.length() > 0) sb.append(" · ");
                sb.append(v);
            }
            if (sb.length() > 0) return sb.toString();
        }
        return o.optString("tag", "");
    }

    void openComic(JSONObject o) {
        Context c = getContext();
        Intent it = new Intent(c, ComicActivity.class);
        it.putExtra("aid", o.optString("id", ""));
        it.putExtra("name", o.optString("name", ""));
        c.startActivity(it);
    }

    // ------------------------------------------------------------ 分类 / 排行

    private View buildFilter(String which, boolean byCategory) {
        Context c = getContext();
        LinearLayout root = Ui.col(c);

        // 分类 chip 行（仅「分类」tab 显示）
        final LinearLayout catChips;
        final LinearLayout subChips;
        if (byCategory) {
            HorizontalScrollView chs = new HorizontalScrollView(c);
            chs.setHorizontalScrollBarEnabled(false);
            chs.setBackgroundColor(Ui.card(c));
            catChips = Ui.row(c);
            catChips.setPadding(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8));
            chs.addView(catChips);
            root.addView(chs, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // 子分类 chip 行（选中某个带子分类的分类后显示）
            HorizontalScrollView subHs = new HorizontalScrollView(c);
            subHs.setHorizontalScrollBarEnabled(false);
            subHs.setBackgroundColor(Ui.card(c));
            subChips = Ui.row(c);
            subChips.setPadding(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8));
            subHs.addView(subChips);
            root.addView(subHs, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            catChips = null;
            subChips = null;
        }

        // 排序 chip 行（分类与排行 tab 都显示，与 JM 原版一致）
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setBackgroundColor(Ui.card(c));
        LinearLayout chips = Ui.row(c);
        chips.setPadding(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8));
        hs.addView(chips);
        root.addView(hs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final ComicGrid grid = new ComicGrid(c);
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final String[] curO = {""};
        final String[] curCid = {""};
        final int[] page = {1};
        final boolean[] busy = {false};

        Runnable reload = () -> {
            page[0] = 1;
            grid.clear();
            busy[0] = true;
            grid.setLoading(true);
            api.filter(1, curO[0], curCid[0], null, (v, e) -> {
                busy[0] = false;
                grid.setLoading(false);
                grid.setEnd(false);
                grid.finishRefresh();
                if (!(v instanceof JSONObject)) {
                    if (e != null) Ui.toast(getContext(), e);
                    return;
                }
                List<JSONObject> list = toList(((JSONObject) v).optJSONArray("content"));
                grid.addAll(list);
                grid.setEnd(list.isEmpty());
            });
        };
        grid.setOnRefresh(reload);

        grid.setListener(new ComicGrid.Listener() {
            @Override
            public void onOpen(JSONObject comic) {
                openComic(comic);
            }

            @Override
            public void onLoadMore() {
                if (busy[0] || grid.isEnd()) return;
                busy[0] = true;
                grid.setLoading(true);
                int p = ++page[0];
                api.filter(p, curO[0], curCid[0], null, (v, e) -> {
                    busy[0] = false;
                    grid.setLoading(false);
                    if (!(v instanceof JSONObject)) {
                        page[0]--;
                        return;
                    }
                    List<JSONObject> list = toList(((JSONObject) v).optJSONArray("content"));
                    if (list.isEmpty()) grid.setEnd(true);
                    else grid.addAll(list);
                });
            }
        });

        // 排序 chip：与 JM 原版 categories/filter 的排序项一致（o 参数）。
        // 用户要求去掉「周排行」（mp_w）。
        String[][] sorts = {
                {"", "最新"}, {"tf", "最多爱心"}, {"mv", "总排行"},
                {"mv_m", "月排行"}, {"mp", "图片最多"}, {"old", "最旧"}
        };
        for (int i = 0; i < sorts.length; i++) {
            final String o = sorts[i][0];
            addChip(c, chips, sorts[i][1], i == 0, () -> {
                curO[0] = o;
                reload.run();
            });
        }

        if (byCategory) {
            addChip(c, catChips, "全部", true, () -> {
                curCid[0] = "";
                subChips.removeAllViews();
                reload.run();
            });
            api.categories((v, e) -> {
                if (!(v instanceof JSONObject)) return;
                JSONArray arr = ((JSONObject) v).optJSONArray("categories");
                if (arr == null) return;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    final String id = o.optString("id", "");
                    final String slug = o.optString("slug", "");
                    final String name = o.optString("name", "");
                    final String type = o.optString("type", "slug");
                    final JSONArray subs = o.optJSONArray("sub_categories");
                    if (name.length() == 0) continue;
                    addChip(c, catChips, name, false, () -> {
                        // JM 分类有 type=search 的项（Cosplay/3D/禁漫漢化組），
                        // 它们不是 categories/filter 的分类，而是跳到搜索。
                        if ("search".equals(type)) {
                            Intent it = new Intent(c, SearchActivity.class);
                            it.putExtra("q", name);
                            c.startActivity(it);
                            return;
                        }
                        // 分类筛选用 slug（如 doujin/single/hanman），不是 id。
                        curCid[0] = slug.length() > 0 ? slug : id;
                        // 重画子分类 chip（若有）
                        subChips.removeAllViews();
                        if (subs != null && subs.length() > 0) {
                            addChip(c, subChips, "全部" + name, true, () -> {
                                curCid[0] = slug.length() > 0 ? slug : id;
                                reload.run();
                            });
                            for (int j = 0; j < subs.length(); j++) {
                                JSONObject so = subs.optJSONObject(j);
                                if (so == null) continue;
                                final String sslug = so.optString("slug", "");
                                final String sname = so.optString("name", "");
                                if (sname.length() == 0) continue;
                                addChip(c, subChips, sname, false, () -> {
                                    curCid[0] = (slug.length() > 0 ? slug + "_" : "") + sslug;
                                    reload.run();
                                });
                            }
                        }
                        reload.run();
                    });
                }
            });
        } else {
            addChip(c, chips, "每周精选", false, () -> openWeekPicker());
        }

        reload.run();
        return root;
    }

    private void addChip(Context c, LinearLayout parent, String label, boolean active, Runnable onClick) {
        TextView t = Ui.text(c, label, 13, active ? Color.WHITE : Ui.fg(c));
        t.setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 14), Ui.dp(c, 6));
        t.setBackground(active ? Ui.round(Ui.ACCENT, 16, c)
                : Ui.roundStroke(0x00000000, 0xFFDDDDDD, 16, c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, Ui.dp(c, 8), 0);
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View ch = parent.getChildAt(i);
                if (!(ch instanceof TextView)) continue;
                TextView tv = (TextView) ch;
                tv.setTextColor(Ui.fg(c));
                tv.setBackground(Ui.roundStroke(0x00000000, 0xFFDDDDDD, 16, c));
            }
            t.setTextColor(Color.WHITE);
            t.setBackground(Ui.round(Ui.ACCENT, 16, c));
            onClick.run();
        });
        parent.addView(t);
    }

    static String strip(String html) {
        if (html == null) return "";
        String s = html.replaceAll("<br\\s*/?>", "\n")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
        return s.trim();
    }

    // ------------------------------------------------------------ 我的

    /** 供 MainActivity 抽屉取用：「我的」面板（每次返回全新 View）。 */
    public View mePanel() {
        return buildMe();
    }

    private View buildMe() {
        final Context c = getContext();
        ScrollView sv = new ScrollView(c);
        LinearLayout root = Ui.col(c);
        root.setBackgroundColor(Ui.bg(c));
        sv.addView(root);

        LinearLayout head = Ui.row(c);
        head.setPadding(Ui.dp(c, 16), Ui.dp(c, 20), Ui.dp(c, 16), Ui.dp(c, 20));
        head.setBackgroundColor(Ui.ACCENT);
        LinearLayout hcol = Ui.col(c);
        TextView nm = Ui.text(c, api.isLoggedIn() ? "已登录" : "未登录", 17, Color.WHITE);
        nm.setTypeface(Typeface.DEFAULT_BOLD);
        hcol.addView(nm);
        TextView hint = Ui.text(c, api.isLoggedIn() ? "点击可退出登录" : "登录后可收藏、追更、看评论", 12, 0xCCFFFFFF);
        hint.setPadding(0, Ui.dp(c, 3), 0, 0);
        hcol.addView(hint);
        head.addView(hcol, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.setOnClickListener(v -> {
            if (api.isLoggedIn()) {
                new AlertDialog.Builder(c)
                        .setMessage("退出登录？")
                        .setPositiveButton("退出", (d, w) -> {
                            api.logout();
                            if (drawerHost != null) drawerHost.refreshMe();
                        })
                        .setNegativeButton("取消", null)
                        .show();
            } else {
                c.startActivity(new Intent(c, LoginActivity.class));
            }
        });
        root.addView(head);

        root.addView(menuItem(c, "☆", "我的收藏", () -> openList("收藏", ListActivity.MODE_FAVORITE)));
        root.addView(menuItem(c, "▶", "我的追更", () -> openList("追更", ListActivity.MODE_TRACKING)));
        root.addView(menuItem(c, "◷", "浏览记录", () -> openList("浏览记录", ListActivity.MODE_HISTORY)));
        root.addView(menuItem(c, "↓", "离线下载", () -> c.startActivity(new Intent(c, DownloadActivity.class))));
        root.addView(menuItem(c, "#", "JM 号直达", () -> showJmJumpDialog(c)));
        root.addView(menuItem(c, "文", "翻译设置", () -> c.startActivity(new Intent(c, TransActivity.class))));
        root.addView(menuItem(c, "⚙", "设置", () -> c.startActivity(new Intent(c, SettingsActivity.class))));
        root.addView(menuItem(c, "↻", "刷新线路", () -> {
            api.resetHost();
            Ui.toast(c, "线路已重置，重新连接…");
            boot();
        }));
        root.addView(menuItem(c, "ℹ", "关于", () -> new AlertDialog.Builder(c)
                .setTitle("JMReader 1.0.34")
                .setMessage("一个干净的漫画阅读客户端。\n\n无广告、无视频、无小说、无游戏、无签到。\n数据来自你原本使用的漫画站点。")
                .setPositiveButton("好", null)
                .show()));
        return sv;
    }

    /** 每周精选：选一期后进入列表页。 */
    private void openWeekPicker() {
        final Context c = getContext();
        api.week((v, e) -> {
            if (!(v instanceof JSONObject)) {
                Ui.toast(c, e == null ? "加载失败" : e);
                return;
            }
            JSONArray arr = ((JSONObject) v).optJSONArray("categories");
            if (arr == null || arr.length() == 0) {
                Ui.toast(c, "暂无周刊");
                return;
            }
            int n = Math.min(arr.length(), 24);
            final String[] ids = new String[n];
            final String[] labels = new String[n];
            for (int i = 0; i < n; i++) {
                JSONObject o = arr.optJSONObject(i);
                ids[i] = o == null ? "" : o.optString("id", "");
                String tm = o == null ? "" : o.optString("time", "");
                labels[i] = tm.length() > 0 ? tm : ("第 " + ids[i] + " 期");
            }
            new AlertDialog.Builder(c)
                    .setTitle("每周精选")
                    .setItems(labels, (d, which) -> {
                        Intent it = new Intent(c, ListActivity.class);
                        it.putExtra("mode", ListActivity.MODE_WEEK);
                        it.putExtra("title", "每周精选");
                        it.putExtra("weekId", ids[which]);
                        it.putExtra("weekType", "all");
                        c.startActivity(it);
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
    }

    private void openList(String title, int mode) {
        if (!api.isLoggedIn() && mode != ListActivity.MODE_HISTORY) {
            Ui.toast(getContext(), "请先登录");
            getContext().startActivity(new Intent(getContext(), LoginActivity.class));
            return;
        }
        Context c = getContext();
        Intent it = new Intent(c, ListActivity.class);
        it.putExtra("mode", mode);
        it.putExtra("title", title);
        c.startActivity(it);
    }

    /** 从用户输入中解析 JM 号：支持 422389、JM422389、jm422389、/album/422389/。 */
    static String parseJmId(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.length() == 0) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)(?:/album/|[?&](?:id|aid)=|^jm\\s*)(\\d+)")
                .matcher(s);
        if (m.find()) return m.group(1);
        if (s.matches("\\d{4,}")) return s;
        return null;
    }

    /** 输入 JM 号直达漫画详情（与原客户端「JM号搜索」一致）。 */
    private void showJmJumpDialog(final Context c) {
        final android.widget.EditText ed = new android.widget.EditText(c);
        ed.setHint("输入 JM 号，例如 422389");
        ed.setTextSize(15);
        ed.setSingleLine(true);
        ed.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        ed.setTextColor(Ui.fg(c));
        ed.setHintTextColor(Ui.fg2(c));
        ed.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10));
        ed.setBackground(Ui.round(Ui.inputBg(c), 10, c));

        LinearLayout box = Ui.col(c);
        box.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), 0);
        box.addView(ed);
        TextView tip = Ui.text(c, "JM 号就是详情页地址末尾那串数字（aid）。", 11, Ui.fg2(c));
        tip.setPadding(0, Ui.dp(c, 8), 0, 0);
        box.addView(tip);

        new AlertDialog.Builder(c)
                .setTitle("JM 号直达")
                .setView(box)
                .setPositiveButton("打开", (d, w) -> {
                    String id = parseJmId(ed.getText().toString());
                    if (id == null) {
                        Ui.toast(c, "请输入正确的 JM 号");
                        return;
                    }
                    Intent it = new Intent(c, ComicActivity.class);
                    it.putExtra("aid", id);
                    c.startActivity(it);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private View menuItem(Context c, String icon, String label, Runnable onClick) {
        LinearLayout row = Ui.row(c);
        row.setPadding(Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16));
        TextView ic = Ui.text(c, icon, 18, Ui.ACCENT);
        ic.setGravity(Gravity.CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(c, 30),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = Ui.text(c, label, 15, Ui.fg(c));
        row.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = Ui.text(c, "›", 18, 0xFFBDBDBD);
        row.addView(arrow);
        View line = new View(c);
        line.setBackgroundColor(Ui.divider(c));
        LinearLayout wrap = Ui.col(c);
        wrap.addView(row);
        wrap.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        row.setOnClickListener(v -> onClick.run());
        return wrap;
    }
}
