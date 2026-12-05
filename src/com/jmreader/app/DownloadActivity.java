package com.jmreader.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 离线下载：把整本图存到应用外部目录，可离线查看。 */
public class DownloadActivity extends Activity {

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);

    private LinearLayout root;
    private List<File[]> books;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("离线下载");
        Ui.applyWindow(this);
        root = Ui.col(this);
        root.setBackgroundColor(Ui.bg(this));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从详情页下完再回来时刷新列表/页数，否则看到的是进来那一刻的快照。
        if (root != null) render();
    }

    private File dir() {
        return Downloader.rootDir();
    }

    private void render() {
        root.removeAllViews();

        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 8));
        TextView hint = Ui.text(this, "已下载的漫画保存在：\n" + dir().getAbsolutePath(), 12, Ui.fg2(this));
        hint.setLineSpacing(0, 1.3f);
        bar.addView(hint, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

        File[] all = dir().listFiles();
        List<File> dirs = new ArrayList<>();
        if (all != null) {
            for (File f : all) if (f.isDirectory()) dirs.add(f);
        }
        if (dirs.isEmpty()) {
            LinearLayout empty = Ui.col(this);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.dp(this, 60), 0, 0);
            empty.addView(Ui.text(this, "还没有下载任何漫画", 14, Ui.fg2(this)));
            TextView tip = Ui.text(this, "在漫画详情页点「下载整本」", 12, Ui.fg2(this));
            tip.setPadding(0, Ui.dp(this, 6), 0, 0);
            empty.addView(tip);
            root.addView(empty);
            return;
        }

        for (final File d : dirs) {
            int n = Downloader.pageCount(d);
            JSONObject info = Downloader.readInfo(d);
            String name = info == null ? null : info.optString("name", "");
            if (name == null || name.length() == 0) name = d.getName();
            String addtime = info == null ? "" : info.optString("addtime", "");
            String author = info == null ? "" : info.optString("author", "");
            JSONArray tags = info == null ? null : info.optJSONArray("tags");

            LinearLayout row = Ui.row(this);
            row.setBackgroundColor(Ui.card(this));
            row.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));

            // 左：封面缩略图（复用在线封面，无 addtime 时仍能命中 host）
            // 点封面 = 从上次中断处开始离线阅读；点标题 = 跳转原画廊。
            RoundImageView cover = new RoundImageView(this);
            cover.setRadiusDp(10);
            cover.setBackground(Ui.round(Ui.placeholder(this), 6, this));
            int cw = Ui.dp(this, 64);
            cover.setLayoutParams(new LinearLayout.LayoutParams(cw, (int) (cw * 1.38f)));
            Img.get(this).load(Api.get(this).coverUrl(d.getName(), addtime), cw, 0, new Img.Cb() {
                @Override public void ok(android.graphics.Bitmap bm) { cover.setImageBitmap(bm); }
                @Override public void fail(String e2) {}
            });
            cover.setOnClickListener(v -> openLocal(d));
            row.addView(cover);

            LinearLayout col = Ui.col(this);
            col.setPadding(Ui.dp(this, 12), 0, 0, 0);
            TextView nm = Ui.text(this, name, 15, Ui.fg(this));
            nm.setMaxLines(2);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nm.setOnClickListener(v -> openGallery(d));
            col.addView(nm);

            // 标签行：tag 竖排占一行（最多一行，超出省略）
            if (tags != null && tags.length() > 0) {
                LinearLayout tagLine = Ui.row(this);
                tagLine.setPadding(0, Ui.dp(this, 5), 0, 0);
                for (int i = 0; i < tags.length() && i < 4; i++) {
                    String tg = tags.optString(i, "");
                    if (tg.length() == 0) continue;
                    TextView t = Ui.text(this, tg, 10, Ui.fg2(this));
                    t.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
                    t.setBackground(Ui.round(0x14000000, 10, this));
                    LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tl.setMargins(0, 0, Ui.dp(this, 5), 0);
                    t.setLayoutParams(tl);
                    tagLine.addView(t);
                }
                col.addView(tagLine);
            }

            String sub = n + " 张图";
            if (author != null && author.length() > 0) sub = author + " · " + sub;
            int failed = info == null ? 0 : info.optInt("failed", 0);
            if (info != null && info.optBoolean("finished", false) && failed == 0 && n > 0) {
                sub += " · 已完成";
            } else if (failed > 0) {
                sub += " · 缺 " + failed + " 张，点标题回去补齐";
            } else if (n == 0) {
                sub += " · 一张都没有，点标题重新下载";
            } else {
                sub += " · 未完成，可继续";
            }
            TextView subTv = Ui.text(this, sub, 11, Ui.fg2(this));
            subTv.setPadding(0, Ui.dp(this, 5), 0, 0);
            col.addView(subTv);

            row.addView(col, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView del = Ui.text(this, "删除", 12, 0xFFD32F2F);
            del.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
            del.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setMessage("删除《" + d.getName() + "》的离线文件？")
                    .setPositiveButton("删除", (dd, w) -> {
                        deleteTree(d);
                        render();
                    })
                    .setNegativeButton("取消", null)
                    .show());
            row.addView(del);
            root.addView(row);
            root.addView(Ui.hline(this));
        }
    }

    private void openLocal(File d) {
        File[] imgs = d.listFiles();
        if (imgs == null || imgs.length == 0) {
            Ui.toast(this, "这个目录是空的，没有图片文件：" + d.getName());
            return;
        }
        int n = Downloader.pageCount(d);
        if (n == 0) {
            // 下载时全部抓取失败，只剩一个 info.json：这里直接给「重新下载」，
            // 避免用户点进去只看到「这本漫画没有可阅读的图片」而无路可走。
            new AlertDialog.Builder(this)
                    .setTitle("没有图片")
                    .setMessage("这个目录里只有记录文件，没有图片。\n重新下载这本书？")
                    .setPositiveButton("重新下载", (dd, w) -> redownload(d))
                    .setNeutralButton("删除目录", (dd, w) -> {
                        deleteTree(d);
                        render();
                    })
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        JSONObject info = Downloader.readInfo(d);
        int lastPage = info == null ? 0 : info.optInt("last_page", 0);
        // 离线阅读复用同一个阅读器（横向/纵向翻页、缩放、设置菜单都一致），
        // 只是图片来源换成已下载的本地文件。start 页 = 上次中断处。
        android.content.Intent it = new android.content.Intent(this, ReaderActivity.class);
        it.putExtra("localDir", d.getAbsolutePath());
        it.putExtra("aid", d.getName());
        it.putExtra("page", Math.max(0, lastPage));
        String nm = info == null ? "" : info.optString("name", "");
        it.putExtra("name", nm.length() > 0 ? nm : d.getName());
        startActivity(it);
    }

    /** 目录里一张图都没有时，用 info.json 里的元信息重下一次。 */
    private void redownload(final File d) {
        JSONObject info = Downloader.readInfo(d);
        final String aid = info == null ? d.getName() : info.optString("aid", d.getName());
        String nm = info == null ? d.getName() : info.optString("name", d.getName());
        String addtime = info == null ? "" : info.optString("addtime", "");
        String author = info == null ? "" : info.optString("author", "");
        JSONArray tags = info == null ? null : info.optJSONArray("tags");
        Ui.toast(this, "开始重新下载…");
        Downloader.start(this, aid, nm, addtime, author, tags, new Downloader.Progress() {
            @Override
            public void onProgress(Downloader.Job job) {
            }

            @Override
            public void onFinish(Downloader.Job job) {
                render();
                int n = Downloader.pageCount(d);
                if (job.error != null && n == 0) {
                    Ui.toast(DownloadActivity.this, "还是没抓到：" + job.error);
                } else if (n > 0) {
                    Ui.toast(DownloadActivity.this, "已下载 " + n + " 张");
                }
            }
        });
    }

    /** 点标题：跳回原画廊详情页。 */
    private void openGallery(File d) {
        JSONObject info = Downloader.readInfo(d);
        String aid = info == null ? d.getName() : info.optString("aid", d.getName());
        String nm = info == null ? d.getName() : info.optString("name", d.getName());
        android.content.Intent it = new android.content.Intent(this, ComicActivity.class);
        it.putExtra("aid", aid);
        it.putExtra("name", nm);
        startActivity(it);
    }

    static void deleteTree(File f) {
        if (f == null) return;
        File[] cs = f.listFiles();
        if (cs != null) for (File c : cs) deleteTree(c);
        f.delete();
    }
}
