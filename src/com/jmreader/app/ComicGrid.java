package com.jmreader.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 漫画九宫格列表：三列封面 + 标题，支持分页加载。 */
public class ComicGrid extends ListView {

    public interface Listener {
        void onOpen(JSONObject comic);

        void onLoadMore();
    }

    private final List<JSONObject> items = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private final FrameLayout footer;
    private final TextView footerText;
    private Listener listener;
    private boolean loading;
    private boolean end;
    private int cols = 3;
    private Runnable onRefresh;
    private FrameLayout refreshHeader;
    private float pullStartY = -1;
    private float pullDy = 0;
    private static final float REFRESH_TRIGGER = 220f; // px

    public ComicGrid(Context c) {
        super(c);
        setBackgroundColor(Ui.bg(c));
        setDivider(null);
        setDividerHeight(0);
        setVerticalScrollBarEnabled(false);
        setClipToPadding(false);
        setPadding(0, 0, 0, Ui.dp(c, 8));

        // 下拉刷新头：默认高度 0，下拉时逐步展开显示 spinner
        refreshHeader = new FrameLayout(c);
        refreshHeader.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));
        LinearLayout hb = Ui.row(c);
        hb.setGravity(Gravity.CENTER);
        Ui.Spinner hsp = new Ui.Spinner(c);
        hb.addView(hsp, new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)));
        TextView ht = Ui.text(c, "  松开刷新", 12, Ui.fg2(c));
        hb.addView(ht);
        refreshHeader.addView(hb);
        addHeaderView(refreshHeader, null, false);

        footer = new FrameLayout(c);
        footer.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 56)));
        LinearLayout box = Ui.row(c);
        box.setGravity(Gravity.CENTER);
        box.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Ui.Spinner sp = new Ui.Spinner(c);
        box.addView(sp, new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)));
        footerText = Ui.text(c, "  加载中…", 12, Ui.fg2(c));
        box.addView(footerText);
        footer.addView(box);
        footer.setVisibility(GONE);
        addFooterView(footer, null, false);

        cols = ReaderPrefs.gridColsResolved(c);

        setAdapter(adapter);
        setOnScrollListener(new OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView v, int s) {
            }

            @Override
            public void onScroll(AbsListView v, int first, int visible, int total) {
                if (listener == null || loading || end) return;
                if (total > 0 && first + visible >= total - 4) {
                    listener.onLoadMore();
                }
            }
        });
    }

    /** 注册下拉刷新回调。 */
    public void setOnRefresh(Runnable r) {
        onRefresh = r;
    }

    /** 由刷新完成方调用，收起下拉头。 */
    public void finishRefresh() {
        pullStartY = -1;
        pullDy = 0;
        refreshHeader.getLayoutParams().height = 0;
        refreshHeader.setVisibility(GONE);
        requestLayout();
    }

    private boolean atTop() {
        if (getChildCount() == 0) return true;
        View c0 = getChildAt(0);
        return getFirstVisiblePosition() == 0 && c0 != null && c0.getTop() >= 0;
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        switch (e.getAction()) {
            case android.view.MotionEvent.ACTION_DOWN:
                if (atTop()) pullStartY = e.getY();
                else pullStartY = -1;
                pullDy = 0;
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                if (pullStartY >= 0) {
                    pullDy = e.getY() - pullStartY;
                    if (pullDy > 0) {
                        int h = (int) Math.min(pullDy, REFRESH_TRIGGER + Ui.dp(getContext(), 40));
                        refreshHeader.getLayoutParams().height = h;
                        refreshHeader.setVisibility(VISIBLE);
                        requestLayout();
                        // 超过阈值不再把滚动事件交给 ListView，避免列表跟着动
                        if (pullDy > Ui.dp(getContext(), 10)) {
                            return true;
                        }
                    }
                }
                break;
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL:
                if (pullStartY >= 0 && pullDy >= REFRESH_TRIGGER && onRefresh != null) {
                    onRefresh.run();
                }
                pullStartY = -1;
                pullDy = 0;
                refreshHeader.getLayoutParams().height = 0;
                refreshHeader.setVisibility(GONE);
                requestLayout();
                break;
        }
        return super.onTouchEvent(e);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setCols(int n) {
        cols = Math.max(1, n);
        adapter.notifyDataSetChanged();
    }

    public void setLoading(boolean b) {
        loading = b;
        footer.setVisibility(b && items.size() > 0 ? VISIBLE : GONE);
        footerText.setText("  加载中…");
    }

    public void setEnd(boolean b) {
        end = b;
    }

    public boolean isEnd() {
        return end;
    }

    public void clear() {
        items.clear();
        end = false;
        loading = false;
        footer.setVisibility(GONE);
        setSelection(0);
        adapter.notifyDataSetChanged();
    }

    public void addAll(List<JSONObject> more) {
        if (more == null || more.isEmpty()) {
            end = true;
            footer.setVisibility(GONE);
            return;
        }
        items.addAll(more);
        adapter.notifyDataSetChanged();
    }

    public List<JSONObject> data() {
        return items;
    }

    public int itemCount() {
        return items.size();
    }

    private int rowHeight(Context c) {
        int w = c.getResources().getDisplayMetrics().widthPixels;
        int cell = w / cols;
        if (cols <= 3) {
            // 左图右文：封面高 = 封面宽(96dp)*1.38 + 上下 padding(6+6)
            return (int) (Ui.dp(c, 96) * 1.38f) + Ui.dp(c, 12);
        }
        return (int) (cell * 1.34f) + Ui.dp(c, 44);
    }

    private class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return (items.size() + cols - 1) / cols;
        }

        @Override
        public Object getItem(int i) {
            return null;
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            Context c = parent.getContext();
            LinearLayout row;
            if (cv instanceof LinearLayout) {
                row = (LinearLayout) cv;
            } else {
                row = Ui.row(c);
                row.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, rowHeight(c)));
                row.setPadding(Ui.dp(c, 3), Ui.dp(c, 6), Ui.dp(c, 3), 0);
            }
            if (row.getChildCount() != cols) {
                row.removeAllViews();
                for (int i = 0; i < cols; i++) {
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    // 封面之间留出少量水平空隙
                    clp.setMargins(Ui.dp(c, 1), 0, Ui.dp(c, 1), 0);
                    row.addView(makeCell(c), clp);
                }
            }
            for (int i = 0; i < cols; i++) {
                View cell = row.getChildAt(i);
                int idx = pos * cols + i;
                if (idx < items.size()) {
                    cell.setVisibility(VISIBLE);
                    bindCell(cell, items.get(idx));
                } else {
                    cell.setVisibility(INVISIBLE);
                }
            }
            return row;
        }
    }

    private View makeCell(Context c) {
        if (cols <= 3) return makeCellRow(c);

        LinearLayout cell = Ui.col(c);
        cell.setBackground(Ui.round(Ui.card(c), 6, c));
        cell.setPadding(Ui.dp(c, 0), Ui.dp(c, 0), Ui.dp(c, 0), Ui.dp(c, 6));

        RoundImageView cover = new RoundImageView(c);
        cover.setRadiusDp(10);
        cover.setBackgroundColor(Ui.placeholder(c));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        clp.setMargins(Ui.dp(c, 0), Ui.dp(c, 0), Ui.dp(c, 0), Ui.dp(c, 4));
        cell.addView(cover, clp);

        TextView name = Ui.text(c, "", 12, Ui.fg(c));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setLineSpacing(0, 1.1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(Ui.dp(c, 6), 0, Ui.dp(c, 6), 0);
        cell.addView(name, nlp);

        TextView sub = Ui.text(c, "", 10, Ui.fg2(c));
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(Ui.dp(c, 6), Ui.dp(c, 1), Ui.dp(c, 6), 0);
        cell.addView(sub, slp);

        cell.setTag(new Object[]{cover, name, sub});
        return cell;
    }

    /** ≤3 列的左图右文 cell：左封面 + 右标题/副标题/tag。 */
    private View makeCellRow(Context c) {
        LinearLayout cell = Ui.row(c);
        cell.setBackground(Ui.round(Ui.card(c), 6, c));
        cell.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));

        RoundImageView cover = new RoundImageView(c);
        cover.setRadiusDp(10);
        cover.setBackgroundColor(Ui.placeholder(c));
        int cw = Ui.dp(c, 96);
        cell.addView(cover, new LinearLayout.LayoutParams(cw, (int) (cw * 1.38f)));

        LinearLayout right = Ui.col(c);
        right.setPadding(Ui.dp(c, 10), 0, 0, 0);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        right.setLayoutParams(rlp);

        TextView name = Ui.text(c, "", 13, Ui.fg(c));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setLineSpacing(0, 1.1f);
        right.addView(name);

        TextView sub = Ui.text(c, "", 10, Ui.fg2(c));
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        right.addView(sub);

        TextView tag = Ui.text(c, "", 10, Ui.fg2(c));
        tag.setMaxLines(1);
        tag.setEllipsize(TextUtils.TruncateAt.END);
        right.addView(tag);

        cell.addView(right);
        cell.setTag(new Object[]{cover, name, sub, tag});
        return cell;
    }

    private void bindCell(View cell, JSONObject o) {
        Object[] t = (Object[]) cell.getTag();
        ImageView cover = (ImageView) t[0];
        TextView name = (TextView) t[1];
        TextView sub = (TextView) t[2];

        String id = o.optString("id", "");
        String addtime = o.optString("addtime", o.optString("update_at", ""));
        String nm = o.optString("name", "");
        String author = o.optString("author", "");
        String cat = o.optString("category_sub", o.optString("category", ""));

        name.setText(nm);
        String s = author.length() > 0 ? author : cat;
        sub.setText(s);
        if (t.length > 3) {
            TextView tag = (TextView) t[3];
            tag.setText(firstTag(o));
        }
        cell.setOnClickListener(v -> {
            if (listener != null) listener.onOpen(o);
        });

        String url = Api.get(cell.getContext()).coverUrl(id, addtime);
        cover.setTag(url);
        cover.setImageDrawable(new ColorDrawable(Ui.placeholder(cell.getContext())));
        int cellW = Math.max(Ui.dp(cell.getContext(), 96),
                cover.getWidth() > 0 ? cover.getWidth()
                        : (cell.getWidth() > 0 ? cell.getWidth() : Ui.dp(cell.getContext(), 110)));
        // 封面显示尺寸：≤3 列固定 96dp×1.38；>3 列按「cell 宽 × 1.34」近似（与 rowHeight 对应）。
        final int cw, ch;
        if (cols <= 3) {
            cw = Ui.dp(cell.getContext(), 96);
            ch = (int) (cw * 1.38f);
        } else {
            int sw = cell.getContext().getResources().getDisplayMetrics().widthPixels;
            int cellPx = sw / cols;
            cw = cellPx;
            ch = (int) (cellPx * 1.34f);
        }
        android.graphics.Bitmap hit = Img.get(cell.getContext()).peek(url + "#" + cellW + "#0");
        if (hit != null) {
            // 圆角与居中裁切交给 RoundImageView 在绘制阶段做，避免二次裁切削掉顶部圆角。
            cover.setImageBitmap(hit);
            return;
        }
        Img.get(cell.getContext()).load(url, cellW, 0, new Img.Cb() {
            @Override
            public void ok(android.graphics.Bitmap bm) {
                if (url.equals(cover.getTag())) cover.setImageBitmap(bm);
            }

            @Override
            public void fail(String e) {
            }
        });
    }

    private static String firstTag(JSONObject o) {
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
}
