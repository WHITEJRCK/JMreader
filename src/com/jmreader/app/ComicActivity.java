package com.jmreader.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 漫画详情：封面、标题、作者、标签、章节列表、简介。 */
public class ComicActivity extends Activity {

    private String aid;
    private String comicName = "";
    private int bookTotal;   // album 的 total_photos：整本真实页数（含所有分卷）
    private String addtime = "";
    private String author = "";
    private JSONArray tags;
    private LinearLayout chapterList;
    private LinearLayout commentList;
    private FrameLayout root;

    // 分卷列表的两种排布：竖列（默认）与几乘几的方形网格，可随时切换
    private JSONArray volSeries;
    private LinearLayout volBox;
    private TextView volToggle;
    private Runnable volRender;
    private int volExpanded = 0;   // 0=折叠 1=展开
    private static final int VOL_COLLAPSED = 3;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        aid = getIntent().getStringExtra("aid");
        comicName = getIntent().getStringExtra("name");
        if (comicName == null) comicName = "";
        setTitle(comicName.length() > 0 ? comicName : "详情");
        if (aid == null || aid.length() == 0) {
            finish();
            return;
        }
        Ui.applyWindow(this);

        root = new FrameLayout(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.bg(this));
        LinearLayout body = Ui.col(this);
        sv.addView(body);
        root.addView(sv);
        setContentView(root);

        chapterList = Ui.col(this);
        load(aid, body);
    }

    private void load(final String id, final LinearLayout body) {
        Api api = Api.get(this);
        api.album(id, (v, e) -> {
            if (!(v instanceof JSONObject)) {
                Ui.toast(this, e == null ? "加载失败" : e);
                finish();
                return;
            }
            final JSONObject o = (JSONObject) v;
            render(o, body);

            api.chapter(id, (cv, ce) -> {
                if (cv instanceof JSONObject) {
                    renderChapters((JSONObject) cv, body);
                }
            });
        });
    }

    private void render(final JSONObject o, LinearLayout body) {
        // 头图区
        LinearLayout head = Ui.row(this);
        head.setBackgroundColor(Ui.card(this));
        head.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));

        final int cw = Ui.dp(this, 108);
        RoundImageView cover = new RoundImageView(this);
        cover.setRadiusDp(10);
        cover.setBackground(Ui.round(Ui.placeholder(this), 6, this));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cw, (int) (cw * 1.38f));
        clp.setMargins(0, 0, Ui.dp(this, 14), 0);
        head.addView(cover, clp);

        String addtime = o.optString("addtime", "");
        this.addtime = addtime;
        String url = Api.get(this).coverUrl(aid, addtime);
        Img.get(this).load(url, cw, 0, new Img.Cb() {
            @Override
            public void ok(android.graphics.Bitmap bm) {
                cover.setImageBitmap(bm);
            }

            @Override
            public void fail(String err) {
            }
        });

        LinearLayout info = Ui.col(this);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(info, ilp);

        TextView name = Ui.text(this, o.optString("name", ""), 17, Ui.fg(this));
        name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
        name.setMaxLines(3);
        info.addView(name);

        String author = o.optString("author", "");
        this.author = author;
        if (author.length() > 0) {
            TextView a = Ui.text(this, author, 12, Ui.fg2(this));
            a.setPadding(0, Ui.dp(this, 5), 0, 0);
            info.addView(a);
        }
        int pages = o.optInt("total_photos", 0);
        bookTotal = pages;
        int views = o.optInt("total_views", 0);
        int likes = o.optInt("likes", 0);
        String stat = (pages > 0 ? pages + " 张图" : "")
                + (views > 0 ? "  ·  " + views + " 次浏览" : "")
                + (likes > 0 ? "  ·  " + likes + " 喜欢" : "");
        if (stat.length() > 0) {
            TextView s = Ui.text(this, stat, 11, Ui.fg2(this));
            s.setPadding(0, Ui.dp(this, 4), 0, 0);
            info.addView(s);
        }
        body.addView(head);

        // 操作条
        LinearLayout actions = Ui.row(this);
        actions.setBackgroundColor(Ui.card(this));
        actions.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 14));

        final TextView favBtn = Ui.ghostButton(this, o.optBoolean("is_favorite", false) ? "已收藏" : "收藏");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(0, 0, Ui.dp(this, 10), 0);
        actions.addView(favBtn, blp);
        favBtn.setOnClickListener(v -> {
            if (!Api.get(this).isLoggedIn()) {
                Ui.toast(this, "收藏需要登录");
                startActivity(new Intent(this, LoginActivity.class));
                return;
            }
            Api.get(this).addFavorite(aid, (rv, re) -> {
                if (re == null) {
                    boolean nowFav = !"已收藏".equals(favBtn.getText().toString());
                    favBtn.setText(nowFav ? "已收藏" : "收藏");
                    Ui.toast(this, nowFav ? "已加入收藏" : "已取消收藏");
                } else {
                    Ui.toast(this, re);
                }
            });
        });

        final TextView trackBtn = Ui.ghostButton(this, o.optBoolean("is_tracking", false) ? "已追更" : "追更");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(0, 0, Ui.dp(this, 10), 0);
        actions.addView(trackBtn, tlp);
        trackBtn.setOnClickListener(v -> {
            if (!Api.get(this).isLoggedIn()) {
                Ui.toast(this, "追更需要登录");
                startActivity(new Intent(this, LoginActivity.class));
                return;
            }
            Api.get(this).track(aid, (rv, re) -> {
                if (re == null) {
                    boolean on = !"已追更".equals(trackBtn.getText().toString());
                    trackBtn.setText(on ? "已追更" : "追更");
                    Ui.toast(this, on ? "已追更，有新章节会出现在追更列表" : "已取消追更");
                } else {
                    Ui.toast(this, re);
                }
            });
        });

        final int resumePage = ReaderPrefs.progressPage(this, aid);
        TextView read = Ui.button(this, resumePage >= 0 ? "继续阅读" : "开始阅读");
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp2.setMargins(0, 0, Ui.dp(this, 10), 0);
        actions.addView(read, rlp2);
        read.setOnClickListener(v -> {
            int pg = ReaderPrefs.progressPage(this, aid);
            openReader(pg >= 0 ? pg : 0);
        });

        final TextView dl = Ui.ghostButton(this, "下载整本");
        actions.addView(dl, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dl.setOnClickListener(v -> startDownload(dl));
        body.addView(actions);

        // 标签
        JSONArray tags = o.optJSONArray("tags");
        this.tags = tags;
        if (tags != null && tags.length() > 0) {
            LinearLayout tagBox = Ui.col(this);
            tagBox.setBackgroundColor(Ui.card(this));
            tagBox.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 12));
            LinearLayout line = Ui.row(this);
            for (int i = 0; i < tags.length() && i < 12; i++) {
                String tg = tags.optString(i, "");
                if (tg.length() == 0) continue;
                TextView t = Ui.text(this, tg, 11, Ui.ACCENT);
                t.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
                t.setBackground(Ui.round(0x141E88E5, 12, this));
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tl.setMargins(0, Ui.dp(this, 6), Ui.dp(this, 6), 0);
                t.setLayoutParams(tl);
                t.setOnClickListener(v -> {
                    Intent it = new Intent(this, SearchActivity.class);
                    it.putExtra("q", tg);
                    startActivity(it);
                });
                line.addView(t);
            }
            tagBox.addView(line);
            body.addView(tagBox);
        }

        // 简介
        String desc = o.optString("description", "");
        if (desc.length() > 0) {
            LinearLayout db = Ui.col(this);
            db.setBackgroundColor(Ui.card(this));
            db.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 14));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Ui.dp(this, 8);
            db.setLayoutParams(dlp);
            TextView t = Ui.text(this, HomeView.strip(desc), 13, Ui.fg(this));
            t.setLineSpacing(0, 1.25f);
            t.setMaxLines(5);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            db.addView(t);
            body.addView(db);
        }

        // 预览（简介下方、相关作品上方）：先铺前 20 张压缩缩略图，点任意一张跳到对应页
        final LinearLayout pvBox = Ui.col(this);
        pvBox.setBackgroundColor(Ui.card(this));
        LinearLayout.LayoutParams pvlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pvlp.topMargin = Ui.dp(this, 8);
        pvBox.setLayoutParams(pvlp);
        pvBox.setVisibility(View.GONE);
        TextView pvTitle = Ui.title(this, "预览");
        pvTitle.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), 0, Ui.dp(this, 6));
        pvBox.addView(pvTitle);
        LinearLayout pvGrid = Ui.col(this);
        pvBox.addView(pvGrid);
        body.addView(pvBox);
        loadPreview(pvBox, pvGrid);

        // 相关推荐
        JSONArray rel = o.optJSONArray("related_list");
        if (rel != null && rel.length() > 0) {
            LinearLayout rb = Ui.col(this);
            rb.setBackgroundColor(Ui.card(this));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(this, 8);
            rb.setLayoutParams(rlp);
            TextView title = Ui.title(this, "相关作品");
            title.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), 0, Ui.dp(this, 6));
            rb.addView(title);
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = Ui.row(this);
            row.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 12));
            hs.addView(row);
            for (int i = 0; i < rel.length() && i < 20; i++) {
                final JSONObject r = rel.optJSONObject(i);
                if (r == null) continue;
                int w = Ui.dp(this, 96);
                LinearLayout cell = Ui.col(this);
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(w,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                cl.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
                cell.setLayoutParams(cl);
                RoundImageView iv = new RoundImageView(this);
                iv.setRadiusDp(10);
                iv.setBackground(Ui.round(Ui.placeholder(this), 6, this));
                iv.setLayoutParams(new LinearLayout.LayoutParams(w, (int) (w * 1.38f)));
                String ru = Api.get(this).coverUrl(r.optString("id", ""), r.optString("addtime", ""));
                Img.get(this).load(ru, w, 0, new Img.Cb() {
                    @Override
                    public void ok(android.graphics.Bitmap bm) {
                        iv.setImageBitmap(bm);
                    }

                    @Override
                    public void fail(String e2) {
                    }
                });
                cell.addView(iv);
                TextView t2 = Ui.text(this, r.optString("name", ""), 11, Ui.fg(this));
                t2.setMaxLines(2);
                t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t2.setPadding(0, Ui.dp(this, 4), 0, 0);
                cell.addView(t2);
                cell.setOnClickListener(v -> {
                    Intent it = new Intent(this, ComicActivity.class);
                    it.putExtra("aid", r.optString("id", ""));
                    startActivity(it);
                });
                row.addView(cell);
            }
            rb.addView(hs);
            body.addView(rb);
        }

        // 章节区标题
        LinearLayout chTitle = Ui.row(this);
        chTitle.setBackgroundColor(Ui.card(this));
        chTitle.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 8));
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctlp.topMargin = Ui.dp(this, 8);
        chTitle.setLayoutParams(ctlp);
        TextView ct = Ui.title(this, "章节");
        chTitle.addView(ct);

        View grow = new View(this);
        chTitle.addView(grow, new LinearLayout.LayoutParams(0, 1, 1f));

        // 右上角的排布切换按钮：竖列 ⇄ 方形网格（像文件管理器的视图切换）
        volToggle = Ui.text(this, "", 13, Ui.ACCENT);
        volToggle.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4));
        volToggle.setOnClickListener(v -> {
            ReaderPrefs.setChapterGrid(this, !ReaderPrefs.chapterGrid(this));
            if (volRender != null) volRender.run();
        });
        chTitle.addView(volToggle);
        body.addView(chTitle);

        chapterList.setBackgroundColor(Ui.card(this));
        chapterList.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 16));
        body.addView(chapterList);

        // 评论区
        LinearLayout cmBox = Ui.col(this);
        cmBox.setBackgroundColor(Ui.card(this));
        LinearLayout.LayoutParams cmlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cmlp.topMargin = Ui.dp(this, 8);
        cmBox.setLayoutParams(cmlp);
        TextView cmTitle = Ui.title(this, "评论");
        cmTitle.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), 0, Ui.dp(this, 6));
        cmBox.addView(cmTitle);

        // 评论输入
        LinearLayout composer = Ui.row(this);
        composer.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 10));
        final EditText input = new EditText(this);
        input.setHint("写点什么…");
        input.setTextSize(13);
        input.setTextColor(Ui.fg(this));
        input.setHintTextColor(Ui.fg2(this));
        input.setBackground(Ui.round(Ui.inputBg(this), 16, this));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        input.setSingleLine(true);
        composer.addView(input, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView send = Ui.button(this, "发送");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(this, 8);
        composer.addView(send, slp);
        send.setOnClickListener(v -> {
            final String txt = input.getText().toString().trim();
            if (txt.length() == 0) {
                Ui.toast(this, "说点什么再发送");
                return;
            }
            if (!Api.get(this).isLoggedIn()) {
                Ui.toast(this, "评论需要登录");
                startActivity(new Intent(this, LoginActivity.class));
                return;
            }
            send.setEnabled(false);
            send.setText("发送中");
            Api.get(this).sendComment(aid, txt, (rv, re) -> {
                send.setEnabled(true);
                send.setText("发送");
                if (re != null) {
                    Ui.toast(this, re);
                    return;
                }
                input.setText("");
                input.clearFocus();
                Ui.toast(this, "评论已发送");
                loadComments();
            });
        });
        cmBox.addView(composer);

        commentList = Ui.col(this);
        commentList.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 16));
        cmBox.addView(commentList);
        body.addView(cmBox);
        loadComments();
    }

    private void loadComments() {
        commentList.removeAllViews();
        TextView hint = Ui.text(this, "加载评论…", 12, Ui.fg2(this));
        commentList.addView(hint);
        Api.get(this).comments(aid, 1, (v, e) -> {
            commentList.removeAllViews();
            if (e != null) {
                boolean needLogin = e.contains("登入") || e.contains("401")
                        || e.toLowerCase().contains("auth");
                if (needLogin) {
                    LinearLayout box = Ui.row(this);
                    box.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    TextView t = Ui.text(this, "登录后可查看评论", 12, Ui.fg2(this));
                    box.addView(t);
                    TextView go = Ui.ghostButton(this, "登录");
                    LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    glp.leftMargin = Ui.dp(this, 10);
                    box.addView(go, glp);
                    go.setOnClickListener(x -> startActivity(
                            new Intent(this, LoginActivity.class)));
                    commentList.addView(box);
                } else {
                    commentList.addView(Ui.text(this, e, 12, Ui.fg2(this)));
                }
                return;
            }
            JSONArray arr = null;
            int total = 0;
            if (v instanceof JSONObject) {
                JSONObject o = (JSONObject) v;
                arr = o.optJSONArray("list");
                if (arr == null) arr = o.optJSONArray("content");
                total = o.optInt("total", 0);
            } else if (v instanceof JSONArray) {
                arr = (JSONArray) v;
            }
            if (total > 0) {
                TextView cnt = Ui.text(this, "共 " + total + " 条评论", 11, Ui.fg2(this));
                cnt.setPadding(0, 0, 0, Ui.dp(this, 4));
                commentList.addView(cnt);
            }
            if (arr == null || arr.length() == 0) {
                commentList.addView(Ui.text(this, "还没有评论", 12, Ui.fg2(this)));
                return;
            }
            for (int i = 0; i < arr.length() && i < 20; i++) {
                JSONObject cm = arr.optJSONObject(i);
                if (cm == null) continue;
                LinearLayout item = Ui.col(this);
                item.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
                String user = cm.optString("nickname", cm.optString("username", ""));
                TextView u = Ui.text(this, user, 12, Ui.ACCENT);
                item.addView(u);
                String txt = HomeView.strip(cm.optString("content", ""));
                TextView b = Ui.text(this, txt, 13, Ui.fg(this));
                b.setLineSpacing(0, 1.2f);
                b.setPadding(0, Ui.dp(this, 3), 0, 0);
                item.addView(b);
                String time = cm.optString("addtime", "");
                if (time.length() > 0) {
                    item.addView(Ui.text(this, time, 10, Ui.fg2(this)));
                }
                item.addView(Ui.hline(this));
                commentList.addView(item);
            }
        });
    }

    private void renderChapters(JSONObject ch, LinearLayout body) {
        JSONArray images = ch.optJSONArray("images");
        int own = images == null ? 0 : images.length();
        JSONArray series = ch.optJSONArray("series");

        if (own == 0 && (series == null || series.length() == 0)) {
            TextView t = Ui.text(this, "暂无章节", 13, Ui.fg2(this));
            chapterList.addView(t);
            return;
        }

        // 服务端把长本切成多个分卷（series），comic_read 一次只给当前这一卷。
        int volumes = series == null ? 0 : series.length();
        int realTotal = bookTotal;   // album 的 total_photos，整本真实页数
        String head = realTotal > 0 ? "共 " + realTotal + " 张图" : "共 " + own + " 张图";
        if (volumes > 1) head += "  ·  " + volumes + " 卷";
        TextView t = Ui.text(this, head, 13, Ui.fg(this));
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        chapterList.addView(t);

        LinearLayout row = Ui.row(this);
        TextView go = Ui.button(this, "整本连读");
        go.setOnClickListener(v -> openReader(0));
        row.addView(go);

        TextView first = Ui.ghostButton(this, "读第 1 卷");
        first.setOnClickListener(v -> openReader(0));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.leftMargin = Ui.dp(this, 8);
        row.addView(first, flp);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 8);
        chapterList.addView(row, rlp);

        if (volumes <= 1) {
            // 单卷时章节区只有「整本连读 / 读第 1 卷」，切换按钮没有意义
            if (volToggle != null) volToggle.setVisibility(View.GONE);
            return;
        }

        volSeries = series;
        TextView vh = Ui.text(this, "分卷", 13, Ui.fg(this));
        vh.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
        chapterList.addView(vh);

        // 卷数多时默认只露前 3 卷，其余折叠，免得评论区被顶到很远的地方。
        volBox = Ui.col(this);
        chapterList.addView(volBox);

        TextView toggle = Ui.text(this, "", 13, Ui.ACCENT);
        toggle.setPadding(Ui.dp(this, 2), Ui.dp(this, 10), 0, Ui.dp(this, 10));
        toggle.setOnClickListener(v -> {
            volExpanded = volExpanded == 1 ? 0 : 1;
            if (volRender != null) volRender.run();
        });

        volRender = this::renderVolumes;
        renderVolumes();
    }

    /** 按当前的排布方式（竖列/网格）与展开状态重画分卷区。 */
    private void renderVolumes() {
        if (volBox == null || volSeries == null) return;
        boolean grid = ReaderPrefs.chapterGrid(this);
        // 按钮写「点一下会切换成什么」，而不是当前状态，免得看不出该不该点
        if (volToggle != null) volToggle.setText(grid ? "☰ 列表" : "▦ 网格");

        volBox.removeAllViews();
        boolean many = volSeries.length() > VOL_COLLAPSED;
        int n = (many && volExpanded == 0) ? Math.min(VOL_COLLAPSED, volSeries.length())
                : volSeries.length();

        if (grid) {
            int cols = 3;
            if (getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density >= 700) cols = 4;
            LinearLayout row = null;
            for (int i = 0; i < n; i++) {
                if (i % cols == 0) {
                    row = Ui.row(this);
                    row.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
                    volBox.addView(row);
                }
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.setMargins(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
                row.addView(volCell(i), clp);
            }
            for (int i = n % cols; i > 0 && i < cols; i++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }
        } else {
            for (int i = 0; i < n; i++) {
                JSONObject s = volSeries.optJSONObject(i);
                if (s == null) continue;
                final String sid = s.optString("id", "");
                if (sid.length() == 0) continue;
                final String label = volLabel(i, s);
                TextView item = Ui.text(this, label, 14, Ui.ACCENT);
                item.setPadding(Ui.dp(this, 2), Ui.dp(this, 11), 0, Ui.dp(this, 11));
                item.setOnClickListener(v -> openChunk(sid, label));
                volBox.addView(item);
                volBox.addView(Ui.hline(this));
            }
        }

        boolean showToggle = many;
        if (!showToggle && volToggleView != null && volToggleView.getParent() == volBox) {
            volBox.removeView(volToggleView);
        }
        if (showToggle) {
            TextView t = findOrCreateVolToggle();
            t.setText(volExpanded == 1 ? "收起分卷"
                    : "展开全部分卷（" + volSeries.length() + "）");
            volBox.addView(t);
        }
    }

    private TextView volToggleView;

    private TextView findOrCreateVolToggle() {
        if (volToggleView == null) {
            volToggleView = Ui.text(this, "", 13, Ui.ACCENT);
            volToggleView.setPadding(Ui.dp(this, 2), Ui.dp(this, 10), 0, Ui.dp(this, 10));
            volToggleView.setOnClickListener(v -> {
                volExpanded = volExpanded == 1 ? 0 : 1;
                if (volRender != null) volRender.run();
            });
        }
        return volToggleView;
    }

    /** 分卷标题，如「第 3 卷 · 閒話」。 */
    private String volLabel(int i, JSONObject s) {
        String nm = s.optString("name", "");
        return nm.length() > 0 ? "第 " + (i + 1) + " 卷 · " + nm : "第 " + (i + 1) + " 卷";
    }

    /** 网格模式下的一个方格：卷序号 + 卷名，像文件管理器的缩略图格子。 */
    private View volCell(int i) {
        JSONObject s = volSeries.optJSONObject(i);
        final String sid = s == null ? "" : s.optString("id", "");
        final String label = s == null ? ("第 " + (i + 1) + " 卷") : volLabel(i, s);

        LinearLayout cell = Ui.col(this);
        cell.setGravity(Gravity.CENTER);
        cell.setBackground(Ui.round(Ui.tint(this), 8, this));
        cell.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));

        TextView num = Ui.text(this, String.valueOf(i + 1), 17, Ui.ACCENT);
        num.setGravity(Gravity.CENTER);
        num.setTypeface(num.getTypeface(), android.graphics.Typeface.BOLD);
        cell.addView(num);

        String nm = s == null ? "" : s.optString("name", "");
        TextView sub = Ui.text(this, nm.length() > 0 ? nm : "卷", 10, Ui.fg2(this));
        sub.setGravity(Gravity.CENTER);
        sub.setMaxLines(1);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cell.addView(sub);

        if (sid.length() > 0) cell.setOnClickListener(v -> openChunk(sid, label));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
        cell.setLayoutParams(lp);
        return cell;
    }

    /** 点「下载整本」：后台抓全部图片存本地。 */
    private void startDownload(final TextView btn) {
        File dir = Downloader.bookDir(aid);
        JSONObject info = Downloader.readInfo(dir);
        // 用磁盘上真实的图片张数，而不是 info 里记的 done：
        // 旧版本把 total（总页数）当成已下载数写进记录，导致「标了完成但只有几张图」，
        // 用户点进离线阅读就是一片空。
        int have = Downloader.pageCount(dir);
        // 只认「已完成且页数覆盖当前整本」的旧记录：分卷合并前的旧下载只有第一卷，
        // 不能再当成已完成，否则永远补不齐后面的卷。
        if (info != null && info.optBoolean("finished", false)
                && have > 0 && (bookTotal <= 0 || have >= bookTotal)) {
            Ui.toast(this, "这本已经下载好了");
            return;
        }
        btn.setEnabled(false);
        btn.setText("准备中…");
        Downloader.start(this, aid, comicName, addtime, author, tags,
                new Downloader.Progress() {
            @Override
            public void onProgress(Downloader.Job job) {
                btn.setText(job.done + " / " + job.total);
            }

            @Override
            public void onFinish(Downloader.Job job) {
                btn.setEnabled(true);
                if (job.error != null) {
                    btn.setText("下载整本");
                    String why = job.failReasons.isEmpty() ? ""
                            : "\n" + job.failReasons.get(0);
                    new AlertDialog.Builder(ComicActivity.this)
                            .setTitle("下载没有全部完成")
                            .setMessage("已存 " + Downloader.pageCount(Downloader.bookDir(aid))
                                    + " 张，缺 " + job.failed + " 张。" + why
                                    + "\n\n再点一次「下载整本」会接着补（已下好的不会重下）。")
                            .setPositiveButton("知道了", null)
                            .show();
                } else {
                    int n = Downloader.pageCount(Downloader.bookDir(aid));
                    btn.setText("已下载 " + n + " 张");
                    Ui.toast(ComicActivity.this, "下载完成，共 " + n + " 张");
                }
            }
        });
    }

    /** 预览缩略图：拉一次 comic_read，先铺前 20 张，「查看更多预览」继续追加后面的图。 */
    private void loadPreview(final LinearLayout box, final LinearLayout grid) {
        new Thread(() -> {
            final java.util.List<String[]> urls = new java.util.ArrayList<>();
            final int[] scrambleRef = {0};
            try {
                Object v = Api.get(this).comicReadSync(aid);
                if (!(v instanceof JSONObject)) return;
                JSONObject j = (JSONObject) v;
                scrambleRef[0] = j.optInt("scramble_id", 0);
                JSONArray imgs = j.optJSONArray("images");
                if (imgs == null) return;
                for (int i = 0; i < imgs.length(); i++) {
                    Object it = imgs.opt(i);
                    String u = it instanceof JSONObject
                            ? ((JSONObject) it).optString("image", "") : String.valueOf(it);
                    if (u == null || u.length() == 0) continue;
                    String pid = Api.photoId(u);
                    urls.add(new String[]{u, pid.length() > 0 ? pid : aid});
                }
            } catch (Throwable ignored) {
                return;
            }
            if (urls.isEmpty()) return;
            runOnUiThread(() -> {
                final int[] shown = {0};
                final TextView more = Ui.ghostButton(this, "查看更多预览");
                final LinearLayout moreRow = Ui.row(this);
                moreRow.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), 0, Ui.dp(this, 12));
                moreRow.addView(more);
                grid.addView(moreRow);
                // 追加上一批缩略图（每批 20 张），点缩略图跳到对应页。
                Runnable append = new Runnable() {
                    @Override
                    public void run() {
                        int end = Math.min(urls.size(), shown[0] + 20);
                        appendPreviewRows(grid, moreRow, urls, scrambleRef[0], shown[0], end);
                        shown[0] = end;
                        if (shown[0] >= urls.size()) {
                            moreRow.setVisibility(View.GONE);
                        } else {
                            more.setText("查看更多预览（还有 " + (urls.size() - shown[0]) + " 张）");
                        }
                    }
                };
                more.setOnClickListener(v2 -> append.run());
                append.run();
                box.setVisibility(View.VISIBLE);
            });
        }).start();
    }

    /** 把 [from,to) 区间的缩略图按 5 列铺进 grid，始终插在「查看更多」按钮上方。 */
    private void appendPreviewRows(LinearLayout grid, LinearLayout moreRow,
                                   java.util.List<String[]> urls, int scrambleId,
                                   int from, int to) {
        final int cols = 5;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int cellW = sw / cols - Ui.dp(this, 8);
        LinearLayout row = null;
        for (int i = from; i < to; i++) {
            if ((i - from) % cols == 0) {
                row = Ui.row(this);
                row.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
                // 插到「查看更多」按钮前面，保证按钮永远在最底下。
                int idx = grid.indexOfChild(moreRow);
                grid.addView(row, idx < 0 ? grid.getChildCount() : idx);
            }
            final int pageIdx = i;
            final RoundImageView iv = new RoundImageView(this);
            iv.setRadiusDp(8);
            iv.setBackground(Ui.round(Ui.placeholder(this), 4, this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    (int) (cellW * 1.38f), 1f);
            lp.setMargins(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), 0);
            iv.setLayoutParams(lp);
            String u = urls.get(i)[0];
            String pid = urls.get(i)[1];
            int n = Api.scrambleStrips(pid, ReaderView.fileNameOf(u));
            int strips = Api.needsUnscramble(pid, scrambleId) && n > 1 ? n : 0;
            final int target = cellW;
            Img.get(this).load(u, target, strips, new Img.Cb() {
                @Override
                public void ok(android.graphics.Bitmap bm) {
                    iv.setImageBitmap(bm);
                }

                @Override
                public void fail(String e) {
                }
            });
            iv.setOnClickListener(vv -> openReader(pageIdx));
            row.addView(iv);
        }
    }

    private void openReader(int page) {
        Intent it = new Intent(this, ReaderActivity.class);
        it.putExtra("aid", aid);
        it.putExtra("page", page);
        it.putExtra("name", comicName);
        startActivity(it);
    }

    /** 按卷阅读：只拉这一卷（series id 可能是 album id 之外的分卷 id）。 */
    private void openChunk(String sid, String label) {
        Intent it = new Intent(this, ReaderActivity.class);
        it.putExtra("aid", sid);
        it.putExtra("page", 0);
        it.putExtra("name", comicName + "  ·  " + label);
        it.putExtra("chunk", true);
        startActivity(it);
    }
}
