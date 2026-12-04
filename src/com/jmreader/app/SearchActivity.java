package com.jmreader.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 搜索页：输入关键词，按站点/作品/作者/标签切换。 */
public class SearchActivity extends Activity {

    private static final String[] TYPES = {"site", "work", "author", "tag", "character"};
    private static final String[] TYPE_LABELS = {"综合", "作品", "作者", "标签", "角色"};
    private static final String[] SORTS = {"", "tf", "mv", "mp", "old"};
    private static final String[] SORT_LABELS = {"最新", "最多爱心", "总排行", "图片最多", "最旧"};

    private EditText input;
    private ComicGrid grid;
    private final int[] page = {1};
    private boolean busy;
    private String curQ = "";
    private String curType = "";
    private String curO = "";
    private String curCat = "";
    private final java.util.Set<String> seen = new java.util.HashSet<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("搜索");
        Ui.applyWindow(this);

        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.bg(this));

        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.card(this));
        bar.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));

        input = new EditText(this);
        input.setHint("关键词，或输入 JM 号直达");
        input.setTextSize(14);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackground(Ui.round(Ui.inputBg(this), 16, this));
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6));
        bar.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView go = Ui.button(this, "搜索");
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        bar.addView(go, glp);

        // 搜索框右侧的 ＋：打开过滤条件（分类 + 自定义标签）
        TextView plus = Ui.text(this, "\uFF0B", 18, Ui.ACCENT);
        plus.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4));
        bar.addView(plus);
        root.addView(bar);

        LinearLayout typeRow = Ui.row(this);
        typeRow.setBackgroundColor(Ui.card(this));
        typeRow.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 8));
        for (int i = 0; i < TYPE_LABELS.length; i++) {
            final String t = TYPES[i];
            final String label = TYPE_LABELS[i];
            TextView chip = Ui.text(this, label, 12, Ui.fg(this));
            chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 5), Ui.dp(this, 12), Ui.dp(this, 5));
            chip.setBackground(Ui.roundStroke(0, 0xFFDDDDDD, 14, this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 6), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                curType = t;
                for (int k = 0; k < typeRow.getChildCount(); k++) {
                    TextView tv = (TextView) typeRow.getChildAt(k);
                    tv.setTextColor(Ui.fg(this));
                    tv.setBackground(Ui.roundStroke(0, 0xFFDDDDDD, 14, this));
                }
                chip.setTextColor(0xFFFFFFFF);
                chip.setBackground(Ui.round(Ui.ACCENT, 14, this));
                if (curQ.length() > 0) doSearch();
            });
            typeRow.addView(chip);
        }
        root.addView(typeRow);

        // 排序 chip（与分类页同一套 JM 原版排序项）
        LinearLayout sortRow = Ui.row(this);
        sortRow.setBackgroundColor(Ui.card(this));
        sortRow.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 8));
        for (int i = 0; i < SORT_LABELS.length; i++) {
            final String o = SORTS[i];
            TextView chip = Ui.text(this, SORT_LABELS[i], 12, Ui.fg(this));
            chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 5), Ui.dp(this, 12), Ui.dp(this, 5));
            boolean act = i == 0;
            chip.setTextColor(act ? 0xFFFFFFFF : Ui.fg(this));
            chip.setBackground(act ? Ui.round(Ui.ACCENT, 14, this)
                    : Ui.roundStroke(0, 0xFFDDDDDD, 14, this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 6), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                curO = o;
                for (int k = 0; k < sortRow.getChildCount(); k++) {
                    TextView tv = (TextView) sortRow.getChildAt(k);
                    tv.setTextColor(Ui.fg(this));
                    tv.setBackground(Ui.roundStroke(0, 0xFFDDDDDD, 14, this));
                }
                chip.setTextColor(0xFFFFFFFF);
                chip.setBackground(Ui.round(Ui.ACCENT, 14, this));
                if (curQ.length() > 0) doSearch();
            });
            sortRow.addView(chip);
        }
        root.addView(sortRow);

        grid = new ComicGrid(this);
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        grid.setListener(new ComicGrid.Listener() {
            @Override
            public void onOpen(JSONObject comic) {
                Intent it = new Intent(SearchActivity.this, ComicActivity.class);
                it.putExtra("aid", comic.optString("id", ""));
                it.putExtra("name", comic.optString("name", ""));
                startActivity(it);
            }

            @Override
            public void onLoadMore() {
                if (busy || grid.isEnd() || curQ.length() == 0) return;
                fetch(++page[0]);
            }
        });

        go.setOnClickListener(v -> doSearch());
        plus.setOnClickListener(v -> showFilter());
        input.setOnEditorActionListener((v, action, ev) -> {
            doSearch();
            return true;
        });

        curCat = ReaderPrefs.searchCat(this);
        String pre = getIntent().getStringExtra("q");
        if (pre != null && pre.length() > 0) {
            input.setText(pre);
            doSearch();
        }
        setContentView(root);
        if (getIntent().getBooleanExtra("openFilter", false)) {
            input.post(this::showFilter);
        }
    }

    /** 最终检索词 = 用户输入的词 + 过滤标签（标签用空格拼接，JM 的 site 搜索按 AND 收窄）。 */
    private String buildQuery() {
        String tags = ReaderPrefs.searchTags(this).trim();
        if (tags.length() == 0) return curQ;
        StringBuilder sb = new StringBuilder(curQ);
        for (String t : tags.split("[,，]")) {
            String v = t.trim();
            if (v.length() > 0) sb.append(' ').append(v);
        }
        return sb.toString();
    }

    /** 过滤条件弹窗：分类（JM 自带的几个）+ 自定义标签，确认后重新检索。 */
    private void showFilter() {
        final LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 4));

        final TextView catVal = Ui.text(this, "", 12, Ui.fg2(this));
        LinearLayout catRow = Ui.row(this);
        catRow.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        catRow.addView(Ui.text(this, "分类", 14, Ui.fg(this)),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        catRow.addView(catVal);
        catRow.setOnClickListener(v -> pickCategory(catVal));
        box.addView(catRow);

        TextView tagLabel = Ui.text(this, "过滤标签（多个用逗号分隔）", 14, Ui.fg(this));
        tagLabel.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        box.addView(tagLabel);

        final EditText tagInput = new EditText(this);
        tagInput.setText(ReaderPrefs.searchTags(this));
        tagInput.setHint("例如：巨乳,中文");
        tagInput.setTextSize(13);
        tagInput.setTextColor(Ui.fg(this));
        tagInput.setHintTextColor(Ui.fg2(this));
        tagInput.setBackground(Ui.round(Ui.inputBg(this), 10, this));
        tagInput.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        box.addView(tagInput);

        // 快捷标签：从热门标签里挑几个，点一下追加进输入框
        final LinearLayout quick = Ui.row(this);
        quick.setPadding(0, Ui.dp(this, 8), 0, 0);
        box.addView(quick);
        Api.get(this).hotTags((v, e) -> {
            if (!(v instanceof JSONArray)) return;
            JSONArray arr = (JSONArray) v;
            for (int i = 0; i < arr.length() && quick.getChildCount() < 12; i++) {
                String t = arr.optString(i, "");
                if (t.length() == 0) continue;
                TextView chip = Ui.text(this, t, 11, Ui.fg(this));
                chip.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
                chip.setBackground(Ui.roundStroke(0, Ui.divider(this), 12, this));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, Ui.dp(this, 6), Ui.dp(this, 6));
                chip.setLayoutParams(lp);
                chip.setOnClickListener(cv -> {
                    String cur = tagInput.getText().toString().trim();
                    if (cur.length() > 0 && (cur.endsWith(",") || cur.endsWith("，")))
                        tagInput.setText(cur + t);
                    else if (cur.length() > 0) tagInput.setText(cur + "," + t);
                    else tagInput.setText(t);
                    tagInput.setSelection(tagInput.getText().length());
                });
                quick.addView(chip);
            }
        });

        new android.app.AlertDialog.Builder(this)
                .setTitle("过滤搜索结果")
                .setView(box)
                .setPositiveButton("应用", (d, w) -> {
                    ReaderPrefs.setSearchTags(this, tagInput.getText().toString().trim());
                    ReaderPrefs.setSearchCat(this, curCat);
                    if (curQ.length() > 0) doSearch();
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("清空", (d, w) -> {
                    ReaderPrefs.setSearchTags(this, "");
                    ReaderPrefs.setSearchCat(this, "");
                    curCat = "";
                    if (curQ.length() > 0) doSearch();
                })
                .show();

        catVal.setText(catLabel(curCat));
    }

    private String catLabel(String slug) {
        if (slug == null || slug.length() == 0) return "不限";
        return slug;
    }

    /** 选分类：JM 自带的几个 slug（与分类页同一套）。 */
    private void pickCategory(final TextView label) {
        final String[][] cats = {
                {"", "不限"}, {"doujin", "同人"}, {"single", "單本"},
                {"short", "短篇"}, {"another", "其他類"}, {"hanman", "韓漫"},
                {"meiman", "English Manga"}
        };
        String[] names = new String[cats.length];
        int checked = 0;
        for (int i = 0; i < cats.length; i++) {
            names[i] = cats[i][1];
            if (cats[i][0].equals(curCat)) checked = i;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("选择分类")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    curCat = cats[which][0];
                    label.setText(catLabel(curCat));
                    d.dismiss();
                })
                .show();
    }

    private void doSearch() {
        String q = input.getText().toString().trim();
        if (q.length() == 0) {
            Ui.toast(this, "请输入关键词");
            return;
        }
        String jm = HomeView.parseJmId(q);
        if (jm != null) {
            Intent it = new Intent(this, ComicActivity.class);
            it.putExtra("aid", jm);
            startActivity(it);
            return;
        }
        curQ = q;
        page[0] = 1;
        seen.clear();
        grid.clear();
        grid.setLoading(true);
        fetch(1);
    }

    private void fetch(final int p) {
        if (busy) return;
        busy = true;
        grid.setLoading(true);
        Api.get(this).search(buildQuery(), p, curType, curO, curCat, (v, e) -> {
            busy = false;
            grid.setLoading(false);
            if (p == 1) grid.setEnd(false);
            JSONArray arr = null;
            if (v instanceof JSONObject) arr = ((JSONObject) v).optJSONArray("content");
            else if (v instanceof JSONArray) arr = (JSONArray) v;
            if (arr == null) {
                if (p > 1) page[0]--;
                if (e != null) Ui.toast(this, e);
                return;
            }
            List<JSONObject> raw = HomeView.toListStatic(arr);
            // 去重：分页或排序切换时接口会重复返回同一本，避免列表出现重影。
            List<JSONObject> list = new ArrayList<>();
            for (JSONObject o : raw) {
                String id = o.optString("id", "");
                if (id.length() == 0) id = o.optString("aid", "");
                if (id.length() > 0 && !seen.add(id)) continue;
                list.add(o);
            }
            if (list.isEmpty()) {
                grid.setEnd(true);
                if (p == 1) Ui.toast(this, "没有找到相关内容");
            } else {
                grid.addAll(list);
            }
        });
    }
}
