package com.jmreader.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;

/** 设置页：集中管理阅读、显示、首页、下载相关的偏好。 */
public class SettingsActivity extends Activity {

    private LinearLayout body;

    private interface BoolCb {
        void set(boolean v);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("设置");
        Ui.applyWindow(this);

        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(dark() ? 0xFF121212 : Ui.BG);

        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.ACCENT);
        bar.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        TextView back = Ui.text(this, "‹ 返回", 15, 0xFFFFFFFF);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = Ui.text(this, "设置", 18, 0xFFFFFFFF);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(Ui.dp(this, 14), 0, 0, 0);
        bar.addView(title, tlp);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        body = Ui.col(this);
        body.setPadding(0, 0, 0, Ui.dp(this, 24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        build();
    }

    private boolean dark() {
        return Ui.isDark(this);
    }

    private void build() {
        body.removeAllViews();

        addSection("阅读");
        addChoice("翻页方式", ReaderPrefs.modeName(ReaderPrefs.mode(this)), () -> {
            final String[] names = {"上下滑动", "从左往右", "从右往左"};
            final int[] vals = {ReaderView.MODE_VERTICAL, ReaderView.MODE_LTR, ReaderView.MODE_RTL};
            single("翻页方式", names, indexOf(vals, ReaderPrefs.mode(this)), (d, which) -> {
                ReaderPrefs.setMode(this, vals[which]);
                build();
            });
        });
        addChoice("页面缩放", ReaderPrefs.fitName(ReaderPrefs.fitMode(this)), () -> {
            final String[] names = {"匹配屏幕", "适应宽度", "适应高度"};
            final int[] vals = {ReaderView.FIT_SCREEN, ReaderView.FIT_WIDTH, ReaderView.FIT_HEIGHT};
            single("页面缩放", names, indexOf(vals, ReaderPrefs.fitMode(this)), (d, which) -> {
                ReaderPrefs.setFitMode(this, vals[which]);
                build();
            });
        });
        addChoice("自动翻页", autoLabel(), () -> {
            final String[] names = {"关闭", "3 秒", "5 秒", "10 秒", "20 秒", "30 秒"};
            final int[] vals = {0, 3, 5, 10, 20, 30};
            single("自动翻页", names, indexOf(vals, ReaderPrefs.autoPage(this)), (d, which) -> {
                ReaderPrefs.setAutoPage(this, vals[which]);
                build();
            });
        });
        addToggle("音量键翻页", ReaderPrefs.volumeKeys(this), v -> ReaderPrefs.setVolumeKeys(this, v));
        addToggle("音量键方向反转", ReaderPrefs.reverseVolume(this), v -> ReaderPrefs.setReverseVolume(this, v));
        addChoice("屏幕方向", ReaderPrefs.orientationName(ReaderPrefs.orientation(this)), () -> {
            final String[] names = {"跟随系统", "锁定横屏", "锁定竖屏"};
            final int[] vals = {ReaderPrefs.ORIENT_SYSTEM, ReaderPrefs.ORIENT_LANDSCAPE, ReaderPrefs.ORIENT_PORTRAIT};
            single("屏幕方向", names, indexOf(vals, ReaderPrefs.orientation(this)), (d, which) -> {
                ReaderPrefs.setOrientation(this, vals[which]);
                build();
            });
        });
        addToggle("全屏阅读", ReaderPrefs.fullscreen(this), v -> ReaderPrefs.setFullscreen(this, v));
        addToggle("屏幕常亮", ReaderPrefs.keepScreenOn(this), v -> ReaderPrefs.setKeepScreenOn(this, v));

        addSection("显示");
        addToggle("显示进度条", ReaderPrefs.showProgress(this), v -> ReaderPrefs.setShowProgress(this, v));
        addToggle("显示时钟", ReaderPrefs.showClock(this), v -> ReaderPrefs.setShowClock(this, v));
        addToggle("显示电量", ReaderPrefs.showBattery(this), v -> ReaderPrefs.setShowBattery(this, v));
        addChoice("主题", ReaderPrefs.themeName(ReaderPrefs.theme(this)), () -> {
            final String[] names = {"亮色", "暗色", "跟随系统"};
            single("主题", names, ReaderPrefs.theme(this), (d, which) -> {
                ReaderPrefs.setTheme(this, which);
                // 整个页面重建，保证顶栏、底色、所有行都立即换成新主题，不用退出重进。
                recreate();
            });
        });

        addSection("首页");
        addToggle("首页显示分类导航", ReaderPrefs.showHomeCategories(this),
                v -> ReaderPrefs.setShowHomeCategories(this, v));
        addChoice("每行显示个数", ReaderPrefs.gridColsName(ReaderPrefs.gridCols(this)), () -> {
            final String[] names = {"自动", "1 列", "2 列", "3 列", "4 列", "5 列", "6 列"};
            final int[] vals = {0, 1, 2, 3, 4, 5, 6};
            single("每行显示个数", names, indexOf(vals, ReaderPrefs.gridCols(this)), (d, which) -> {
                ReaderPrefs.setGridCols(this, vals[which]);
                build();
            });
        });

        addSection("下载");
        addChoice("下载路径", downloadPathLabel(), this::pickDownloadPath);
        addChoice("阅读缓存大小", cacheLabel(), () -> {
            final String[] names = {"32 MB", "64 MB", "128 MB", "256 MB"};
            final int[] vals = {32, 64, 128, 256};
            single("阅读缓存大小", names, indexOf(vals, ReaderPrefs.cacheMb(this)), (d, which) -> {
                ReaderPrefs.setCacheMb(this, vals[which]);
                build();
            });
        });

        addSection("关于");
        addInfo("JMReader 1.0.34", "一个干净的漫画阅读客户端。\n无广告、无视频、无小说、无游戏、无签到。\n数据来自你原本使用的漫画站点。");
    }

    // ------------------------------------------------------------ 构造行

    private void addSection(String s) {
        TextView t = Ui.text(this, s, 13, Ui.ACCENT);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), 0, Ui.dp(this, 6));
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        body.addView(t);
    }

    private void addChoice(String label, String value, Runnable onClick) {
        LinearLayout row = rowBase();
        row.addView(labelText(label), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = Ui.text(this, value, 13, dark() ? 0xFF9E9E9E : Ui.TEXT2);
        val.setGravity(Gravity.RIGHT);
        row.addView(val);
        row.setOnClickListener(v -> onClick.run());
        body.addView(row);
        body.addView(hline());
    }

    private void addToggle(String label, boolean value, BoolCb cb) {
        LinearLayout row = rowBase();
        row.addView(labelText(label), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((b2, isChecked) -> {
            cb.set(isChecked);
            build();
        });
        row.addView(sw);
        body.addView(row);
        body.addView(hline());
    }

    private void addInfo(String head, String msg) {
        LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        box.addView(Ui.text(this, head, 13, dark() ? 0xFFE0E0E0 : Ui.TEXT));
        TextView m = Ui.text(this, msg, 12, dark() ? 0xFF9E9E9E : Ui.TEXT2);
        m.setLineSpacing(0, 1.3f);
        m.setPadding(0, Ui.dp(this, 6), 0, 0);
        box.addView(m);
        body.addView(box);
    }

    private LinearLayout rowBase() {
        LinearLayout row = Ui.row(this);
        row.setBackgroundColor(dark() ? 0xFF1E1E1E : 0xFFFFFFFF);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        return row;
    }

    private TextView labelText(String s) {
        return Ui.text(this, s, 15, dark() ? 0xFFE0E0E0 : Ui.TEXT);
    }

    private View hline() {
        View v = new View(this);
        v.setBackgroundColor(dark() ? 0xFF2A2A2A : 0xFFEEEEEE);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    // ------------------------------------------------------------ 对话框

    private void single(String title, String[] names, int checked,
                        DialogInterface.OnClickListener onPick) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    onPick.onClick(d, which);
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static int indexOf(int[] arr, int v) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return 0;
    }

    private String autoLabel() {
        int s = ReaderPrefs.autoPage(this);
        return s <= 0 ? "关闭" : (s + " 秒");
    }

    private String cacheLabel() {
        return ReaderPrefs.cacheMb(this) + " MB（重启后生效）";
    }

    private String downloadPathLabel() {
        String p = ReaderPrefs.downloadPath(this);
        if (p == null || p.length() == 0) return "应用私有目录";
        return new File(p).getName();
    }

    private void pickDownloadPath() {
        String cur = ReaderPrefs.downloadPath(this);
        int checked = (cur == null || cur.length() == 0) ? 0 : 1;
        final String[] names = {"应用私有目录（推荐）", "公共 Download 目录"};
        single("下载路径", names, checked, (d, which) -> {
            if (which == 0) {
                ReaderPrefs.setDownloadPath(this, "");
                Ui.toast(this, "已改为应用私有目录");
            } else {
                File pub = new File(android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS), "JMReader");
                if (!pub.exists() && !pub.mkdirs()) {
                    Ui.toast(this, "无法创建公共目录，仍用私有目录");
                    ReaderPrefs.setDownloadPath(this, "");
                    build();
                    return;
                }
                ReaderPrefs.setDownloadPath(this, pub.getAbsolutePath());
                Ui.toast(this, "已改为：" + pub.getAbsolutePath());
            }
            build();
        });
    }
}
