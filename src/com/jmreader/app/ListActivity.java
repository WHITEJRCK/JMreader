package com.jmreader.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** 通用漫画列表页：收藏 / 追更 / 浏览记录 / 搜索结果 / 周排行。 */
public class ListActivity extends Activity {

    public static final int MODE_FAVORITE = 1;
    public static final int MODE_TRACKING = 2;
    public static final int MODE_HISTORY = 3;
    public static final int MODE_SEARCH = 4;
    public static final int MODE_WEEK = 5;

    private ComicGrid grid;
    private final int[] page = {1};
    private boolean busy;
    private int mode;
    private String q;
    private String weekId, weekType;
    private FrameLayout root;
    /** 已显示过的 id，防止服务端分页返回重复数据时列表里重复出现同一本。 */
    private final java.util.Set<String> seen = new java.util.HashSet<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle(getIntent().getStringExtra("title") == null ? "" : getIntent().getStringExtra("title"));
        Ui.applyWindow(this);
        mode = getIntent().getIntExtra("mode", MODE_FAVORITE);
        q = getIntent().getStringExtra("q");
        weekId = getIntent().getStringExtra("weekId");
        weekType = getIntent().getStringExtra("weekType");

        root = new FrameLayout(this);
        grid = new ComicGrid(this);
        root.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        grid.setListener(new ComicGrid.Listener() {
            @Override
            public void onOpen(JSONObject comic) {
                Intent it = new Intent(ListActivity.this, ComicActivity.class);
                it.putExtra("aid", comic.optString("id", ""));
                it.putExtra("name", comic.optString("name", ""));
                startActivity(it);
            }

            @Override
            public void onLoadMore() {
                if (busy || grid.isEnd()) return;
                load(++page[0]);
            }
        });
        // 到顶后下拉刷新：重置到第 1 页重拉
        grid.setOnRefresh(() -> load(1));
        load(1);
    }

    private void load(final int p) {
        if (busy) return;
        if (mode == MODE_WEEK && p > 1) {
            // 周排行一页给全，不翻页
            grid.setEnd(true);
            return;
        }
        busy = true;
        if (p == 1) {
            grid.clear();
            seen.clear();
            grid.setLoading(true);
        } else {
            grid.setLoading(true);
        }
        Api.Cb cb = (v, e) -> {
            busy = false;
            grid.setLoading(false);
            grid.finishRefresh();
            if (p == 1) grid.setEnd(false);
            JSONArray arr = pickArray(v, e);
            if (arr == null) {
                if (p == 1) {
                    showEmpty(e == null ? "暂无数据" : e);
                } else {
                    page[0]--;
                }
                return;
            }
            List<JSONObject> list = HomeView.toListStatic(arr);
            // 服务端分页可能返回重复条目，按 id（缺 id 用 aid）去重，避免「持续加载 + 重复显示」。
            if (!list.isEmpty()) {
                java.util.Iterator<JSONObject> it = list.iterator();
                while (it.hasNext()) {
                    JSONObject o = it.next();
                    String id = o.optString("id", "");
                    if (id.length() == 0) id = o.optString("aid", "");
                    if (id.length() > 0 && !seen.add(id)) it.remove();
                }
            }
            if (list.isEmpty()) {
                grid.setEnd(true);
                if (p == 1) showEmpty("暂无数据");
            } else {
                grid.addAll(list);
                // 追更接口一次返回全部、无分页，标记到底，避免滚动时反复再请求。
                if (mode == MODE_TRACKING) grid.setEnd(true);
            }
        };
        Api api = Api.get(this);
        switch (mode) {
            case MODE_TRACKING:
                api.trackingList(cb);
                break;
            case MODE_HISTORY:
                api.history(p, cb);
                break;
            case MODE_SEARCH:
                api.search(q == null ? "" : q, p, null, cb);
                break;
            case MODE_WEEK:
                api.weekFilter(weekId, weekType, p, cb);
                break;
            default:
                api.favoriteList(p, cb);
        }
    }

    private JSONArray pickArray(Object v, String e) {
        if (v instanceof JSONArray) return (JSONArray) v;
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            JSONArray a = o.optJSONArray("content");
            if (a == null) a = o.optJSONArray("list");
            if (a == null && o.has("id")) {
                // 追更有时以 map 形式返回
                a = new JSONArray();
                JSONArray names = o.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        Object it = o.opt(names.optString(i));
                        if (it instanceof JSONObject) a.put(it);
                    }
                }
            }
            return a;
        }
        return null;
    }

    private void showEmpty(String msg) {
        LinearLayout box = Ui.col(this);
        box.setGravity(Gravity.CENTER);
        TextView t = Ui.text(this, msg, 14, Ui.fg2(this));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        root.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }
}
