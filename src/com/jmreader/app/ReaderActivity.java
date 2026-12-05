package com.jmreader.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 阅读页：全屏黑底、点击呼出工具条、拖动跳页、点页码弹设置菜单。 */
public class ReaderActivity extends Activity implements ReaderView.Listener {

    private String aid;
    private String localDir;
    private FrameLayout root;
    private ReaderView reader;
    private FrameLayout chrome;
    private TextView counter;
    private TextView clock;
    private TextView battery;
    private SeekBar seek;
    private LinearLayout loadingBox;
    private boolean chromeVisible = true;
    private int total;
    private boolean userSeeking;

    /** 已经翻译过（或正在翻译）的页码，避免重复请求。 */
    private final java.util.Set<Integer> transBusy = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private final java.util.Set<Integer> transDone = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private TextView transTag;
    private boolean transAlive = true;

    private BroadcastReceiver batteryReceiver;

    @Override
    protected void onDestroy() {
        transAlive = false;
        super.onDestroy();
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable autoTick = new Runnable() {
        @Override
        public void run() {
            int sec = ReaderPrefs.autoPage(ReaderActivity.this);
            if (sec <= 0 || isFinishing()) return;
            if (reader != null) reader.nextPage();
            ui.postDelayed(this, sec * 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        aid = getIntent().getStringExtra("aid");
        localDir = getIntent().getStringExtra("localDir");

        applyOrientation();
        applyFullscreen();

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        reader = new ReaderView(this);
        reader.setListener(this);
        reader.setMode(ReaderPrefs.mode(this));
        reader.setFitMode(ReaderPrefs.fitMode(this));
        syncTransStyle();
        root.addView(reader, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loadingBox = Ui.col(this);
        loadingBox.setGravity(Gravity.CENTER);
        Ui.Spinner sp = new Ui.Spinner(this);
        loadingBox.addView(sp, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
        root.addView(loadingBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        chrome = buildChrome();
        root.addView(chrome, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        applyPrefs();
        load();
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
        }
    }

    /**
     * 把翻译外观偏好推给 ReaderView。
     * 呈现方式/字号/竖排/字色/底板透明度每次从设置页返回都会重读，
     * 所以在设置里改完返回阅读页立刻生效，不必重开阅读器。
     */
    private void syncTransStyle() {
        reader.setTransStyle(ReaderPrefs.transMode(this), ReaderPrefs.transScale(this));
        reader.setTransLook(ReaderPrefs.transVertical(this),
                ReaderPrefs.transTextColor(this),
                ReaderPrefs.transBgAlpha(this));
    }

    /** 应用会影响窗口本身的偏好（常亮/自动翻页/进度显示/时钟/电量）。 */
    private void applyPrefs() {
        if (ReaderPrefs.keepScreenOn(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        ui.removeCallbacks(autoTick);
        if (ReaderPrefs.autoPage(this) > 0) ui.postDelayed(autoTick, ReaderPrefs.autoPage(this) * 1000L);
        if (seek != null) {
            seek.setVisibility(ReaderPrefs.showProgress(this) ? View.VISIBLE : View.GONE);
        }
        if (clock != null) {
            clock.setVisibility(ReaderPrefs.showClock(this) ? View.VISIBLE : View.GONE);
            if (ReaderPrefs.showClock(this)) tickClock();
        }
        if (battery != null) {
            battery.setVisibility(ReaderPrefs.showBattery(this) ? View.VISIBLE : View.GONE);
        }
    }

    private void tickClock() {
        if (clock == null || clock.getVisibility() != View.VISIBLE) return;
        clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
        ui.postDelayed(this::tickClock, 20000);
    }

    private void applyOrientation() {
        int o = ReaderPrefs.orientation(this);
        if (o == ReaderPrefs.ORIENT_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        } else if (o == ReaderPrefs.ORIENT_PORTRAIT) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    private void applyFullscreen() {
        if (!ReaderPrefs.fullscreen(this)) return;
        if (Build.VERSION.SDK_INT >= 19) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        }
    }

    private void updateBattery() {
        if (battery == null || battery.getVisibility() != View.VISIBLE) return;
        try {
            android.content.IntentFilter f = new android.content.IntentFilter(
                    Intent.ACTION_BATTERY_CHANGED);
            Intent st = registerReceiver(null, f);
            if (st == null) return;
            int level = st.getIntExtra("level", -1);
            int scale = st.getIntExtra("scale", 100);
            int pct = scale > 0 ? (int) (level * 100f / scale + 0.5f) : level;
            battery.setText(pct + "%");
        } catch (Throwable ignored) {
        }
    }

    private void startBatteryWatch() {
        if (!ReaderPrefs.showBattery(this)) return;
        if (batteryReceiver != null) return;
        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                updateBattery();
            }
        };
        try {
            registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (Throwable ignored) {
        }
        updateBattery();
    }

    private void stopBatteryWatch() {
        if (batteryReceiver != null) {
            try {
                unregisterReceiver(batteryReceiver);
            } catch (Throwable ignored) {
            }
            batteryReceiver = null;
        }
    }

    private void load() {
        final boolean chunkOnly = getIntent().getBooleanExtra("chunk", false);
        final String localDir = getIntent().getStringExtra("localDir");
        // 默认「整本连读」：把服务端切开的多个分卷拼成一条列表，避免
        // 「771 张图只能读 54 页」；按卷阅读时只拉这一卷。
        // 传了 localDir 则读已下载到本地的图（离线阅读），走同一套阅读器。
        new Thread(() -> {
            JSONObject res = null;
            String err = null;
            try {
                if (localDir != null && localDir.length() > 0) {
                    res = readLocalDir(localDir);
                } else {
                    Api api = Api.get(this);
                    res = chunkOnly ? api.readChunkSync(aid) : api.readAllSync(aid);
                }
            } catch (Throwable t) {
                err = t.getMessage() == null ? t.toString() : t.getMessage();
            }
            final JSONObject r = res;
            final String e2 = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                root.removeView(loadingBox);
                JSONArray images = r == null ? null : r.optJSONArray("images");
                if (images == null || images.length() == 0) {
                    Ui.toast(this, e2 == null ? "这本漫画没有可阅读的图片" : e2);
                    finish();
                    return;
                }
                int scramble = r.optInt("scramble_id", 0);
                reader.setPages(aid, scramble, images);
                total = images.length();
                seek.setMax(Math.max(0, total - 1));
                seek.setProgress(0);
                counter.setText(total > 0 ? "1 / " + total : "");
                int start = getIntent().getIntExtra("page", 0);
                if (start > 0 && total > 0) {
                    reader.scrollToPage(Math.min(start, total - 1));
                }
            });
        }).start();
    }

    /**
     * 把已下载目录拼成和在线一致的 {images:[{image,pid}], scramble_id} 结构：
     * 离线阅读因此可以完全复用阅读器（含缩放、翻页方式、打乱还原）。
     */
    private JSONObject readLocalDir(String dir) throws Exception {
        java.io.File d = new java.io.File(dir);
        java.io.File[] fl = d.listFiles();
        // 三种失败要分开说清楚，否则用户只看到「没有可阅读的图片」无从下手：
        // 目录不存在 / 读不到目录（权限、被删） / 目录里没有图片文件。
        if (!d.exists()) {
            throw new Exception("离线目录不存在：" + dir);
        }
        if (!d.isDirectory()) {
            throw new Exception("离线目录不是文件夹：" + dir);
        }
        if (fl == null) {
            throw new Exception("读不到离线目录（可能已被清理）：" + dir);
        }
        java.util.List<java.io.File> imgs = new java.util.ArrayList<>();
        for (java.io.File f : fl) {
            String n = f.getName().toLowerCase(Locale.US);
            if (n.endsWith(".jpg") || n.endsWith(".jpeg")
                    || n.endsWith(".webp") || n.endsWith(".png")) imgs.add(f);
        }
        java.util.Collections.sort(imgs, (a, b) -> a.getName().compareTo(b.getName()));
        if (imgs.isEmpty()) {
            throw new Exception("离线目录里没有图片（" + fl.length + " 个文件）：" + dir);
        }

        JSONObject info = Downloader.readInfo(d);
        String bookAid = info == null ? aid : info.optString("aid", aid);
        if (bookAid == null || bookAid.length() == 0) bookAid = aid;
        aid = bookAid;
        JSONArray pidArr = info == null ? null : info.optJSONArray("pids");
        JSONArray out = new JSONArray();
        for (int i = 0; i < imgs.size(); i++) {
            java.io.File f = imgs.get(i);
            JSONObject o = new JSONObject();
            o.put("image", Img.localUrl(f));
            String pid = bookAid;
            if (pidArr != null && i < pidArr.length()) {
                String p = pidArr.optString(i, "");
                if (p != null && p.length() > 0) pid = p;
            }
            o.put("pid", pid);
            out.put(o);
        }
        JSONObject res = new JSONObject();
        res.put("images", out);
        // 新下载的图已经在下载时还原好（info 里 fixed=true），scramble_id 记 0，
        // 阅读器据此不再做「全尺寸解码 + 逐条搬运」二次还原；旧目录没有 fixed
        // 标记，仍按原 scramble_id 现场还原，兼容之前下载的存量离线书。
        boolean fixed = info != null && info.optBoolean("fixed", false);
        res.put("scramble_id", fixed ? 0 : (info == null ? 0 : info.optInt("scramble_id", 0)));
        return res;
    }

    private FrameLayout buildChrome() {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶栏：固定贴顶。‹返回 + 标题（弹性）+ 时钟/电量 + 页码
        LinearLayout top = Ui.row(this);
        top.setBackgroundColor(0xCC000000);
        top.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        TextView back = Ui.text(this, "‹ 返回", 15, Color.WHITE);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 标题：弹性占据剩余宽度，最多一行，超出打省略号
        TextView title = Ui.text(this, getIntent().getStringExtra("name") == null
                ? "" : getIntent().getStringExtra("name"), 14, Color.WHITE);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        top.addView(title, tlp);
        // 翻译状态（识别中 / 已译 N 条），只在有动静时出现
        transTag = Ui.text(this, "", 11, 0xFF8BC34A);
        transTag.setPadding(0, 0, Ui.dp(this, 10), 0);
        transTag.setVisibility(View.GONE);
        top.addView(transTag);
        clock = Ui.text(this, "", 12, 0xFFAAAAAA);
        clock.setPadding(0, 0, Ui.dp(this, 12), 0);
        clock.setVisibility(View.GONE);
        top.addView(clock);
        // 电量百分比（照 EhViewer：顶栏可选显示电量）
        battery = Ui.text(this, "", 12, 0xFFAAAAAA);
        battery.setPadding(0, 0, Ui.dp(this, 12), 0);
        battery.setVisibility(View.GONE);
        top.addView(battery);
        // 页码本身就是设置入口（照 EhViewer：点页码弹菜单）
        counter = Ui.text(this, "", 13, Color.WHITE);
        int p = Ui.dp(this, 10);
        counter.setPadding(p, Ui.dp(this, 4), p, Ui.dp(this, 4));
        counter.setBackground(Ui.round(0x66000000, 8, this));
        counter.setOnClickListener(v -> showMenu());
        top.addView(counter);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        wrap.addView(top, topLp);

        // 底栏：固定贴底。进度条 + 菜单 + 适应宽度
        LinearLayout bottom = Ui.col(this);
        bottom.setBackgroundColor(0xCC000000);
        bottom.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 12));

        seek = new SeekBar(this);
        seek.setMax(0);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) {
                    counter.setText((p + 1) + " / " + total);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                reader.scrollToPage(sb.getProgress());
            }
        });
        bottom.addView(seek, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btns = Ui.row(this);
        btns.setGravity(Gravity.CENTER);
        TextView fit = chromeBtn("适应宽度");
        fit.setOnClickListener(v -> {
            ReaderPrefs.setFitMode(this, ReaderView.FIT_WIDTH);
            reader.setFitMode(ReaderView.FIT_WIDTH);
            reader.fitZoom();
            Ui.toast(this, "已适应宽度，双指可放大");
        });
        btns.addView(fit);
        TextView menu = chromeBtn("菜单");
        menu.setOnClickListener(v -> showMenu());
        btns.addView(menu);
        bottom.addView(btns, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        wrap.addView(bottom, bottomLp);

        return wrap;
    }

    private TextView chromeBtn(String s) {
        TextView t = Ui.text(this, s, 13, Color.WHITE);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        return t;
    }

    /** 设置菜单：翻页方式、页面缩放、自动翻页、屏幕常亮、显示进度/时钟。 */
    private void showMenu() {
        final String[] items = new String[]{
                "翻页方式：" + ReaderPrefs.modeName(ReaderPrefs.mode(this)),
                "页面缩放：" + ReaderPrefs.fitName(ReaderPrefs.fitMode(this)),
                "放大/还原（双击，最多 3 倍）",
                "自动翻页：" + autoLabel(),
                "屏幕常亮：" + (ReaderPrefs.keepScreenOn(this) ? "开" : "关"),
                "显示进度条：" + (ReaderPrefs.showProgress(this) ? "开" : "关"),
                "显示时钟：" + (ReaderPrefs.showClock(this) ? "开" : "关"),
                "翻译：" + (ReaderPrefs.transOn(this) ? "开" : "关")
                        + "（" + Trans.modeName(ReaderPrefs.transMode(this)) + "）…",
                "跳转到指定页…"
        };
        new AlertDialog.Builder(this)
                .setTitle("菜单")
                .setItems(items, (DialogInterface d, int which) -> {
                    switch (which) {
                        case 0:
                            pickMode();
                            break;
                        case 1:
                            pickFit();
                            break;
                        case 2:
                            reader.toggleZoom(reader.getWidth() / 2f, reader.getHeight() / 2f);
                            Ui.toast(this, reader.zoomLevel() > 1.02f ? "已放大" : "已还原");
                            break;
                        case 3:
                            pickAuto();
                            break;
                        case 4:
                            ReaderPrefs.setKeepScreenOn(this, !ReaderPrefs.keepScreenOn(this));
                            applyPrefs();
                            break;
                        case 5:
                            ReaderPrefs.setShowProgress(this, !ReaderPrefs.showProgress(this));
                            applyPrefs();
                            break;
                        case 6:
                            ReaderPrefs.setShowClock(this, !ReaderPrefs.showClock(this));
                            applyPrefs();
                            break;
                        case 7:
                            transMenu();
                            break;
                        case 8:
                            jumpDialog();
                            break;
                        default:
                            break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private String autoLabel() {
        int s = ReaderPrefs.autoPage(this);
        return s <= 0 ? "关闭" : (s + " 秒");
    }

    private void pickMode() {
        final String[] names = {"上下滑动", "从左往右", "从右往左"};
        final int[] vals = {ReaderView.MODE_VERTICAL, ReaderView.MODE_LTR, ReaderView.MODE_RTL};
        new AlertDialog.Builder(this)
                .setTitle("翻页方式")
                .setSingleChoiceItems(names, indexOf(vals, ReaderPrefs.mode(this)),
                        (DialogInterface d, int which) -> {
                            ReaderPrefs.setMode(this, vals[which]);
                            reader.setMode(vals[which]);
                            d.dismiss();
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickFit() {
        final String[] names = {"匹配屏幕", "适应宽度", "适应高度"};
        final int[] vals = {ReaderView.FIT_SCREEN, ReaderView.FIT_WIDTH, ReaderView.FIT_HEIGHT};
        new AlertDialog.Builder(this)
                .setTitle("页面缩放")
                .setSingleChoiceItems(names, indexOf(vals, ReaderPrefs.fitMode(this)),
                        (DialogInterface d, int which) -> {
                            ReaderPrefs.setFitMode(this, vals[which]);
                            reader.setFitMode(vals[which]);
                            if (!reader.horizontal()) {
                                // 上下滑动是按宽度铺满的连续滚动，单页适配规则
                                // 用不上；这里只提示一句，免得以为设置没生效。
                                Ui.toast(this, "「页面缩放」在左右翻页时生效；上下滑动可双击或双指缩放");
                            }
                            d.dismiss();
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickAuto() {
        final int[] vals = {0, 3, 5, 10, 20, 30};
        final String[] names = {"关闭", "3 秒", "5 秒", "10 秒", "20 秒", "30 秒"};
        new AlertDialog.Builder(this)
                .setTitle("自动翻页")
                .setSingleChoiceItems(names, indexOf(vals, ReaderPrefs.autoPage(this)),
                        (DialogInterface d, int which) -> {
                            ReaderPrefs.setAutoPage(this, vals[which]);
                            applyPrefs();
                            Ui.toast(this, vals[which] <= 0 ? "已关闭自动翻页"
                                    : "每 " + vals[which] + " 秒自动翻一页");
                            d.dismiss();
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private static int indexOf(int[] arr, int v) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return 0;
    }

    private void jumpDialog() {
        if (total <= 0) return;
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("1 - " + total);
        int pad = Ui.dp(this, 16);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("跳转到第几页")
                .setView(box)
                .setPositiveButton("跳转", (DialogInterface d, int w) -> {
                    int p = 1;
                    try {
                        p = Integer.parseInt(input.getText().toString().trim());
                    } catch (Exception ignored) {
                    }
                    reader.scrollToPage(Math.max(0, Math.min(total - 1, p - 1)));
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void toggleChrome() {
        chromeVisible = !chromeVisible;
        chrome.setVisibility(chromeVisible ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onTap() {
        toggleChrome();
    }

    @Override
    public void onPageChanged(int page, int totalIn) {
        total = totalIn;
        if (!userSeeking) {
            seek.setProgress(page);
            counter.setText((page + 1) + " / " + totalIn);
        }
        maybeTranslate(page);
    }

    // ---------------------------------------------------------------- 翻译

    /**
     * 翻到某一页时自动翻译。
     *
     * 不等用户操作：页面位图一解码出来就抓去 OCR + 翻译，译好了直接叠回原图
     * 对应位置。已经译过的页、正在译的页都跳过；连翻多页时旧请求的结果会被
     * 丢弃（transAlive 只跟 Activity 生命周期绑定，页面上各自按 page 存）。
     */
    private void maybeTranslate(final int page) {
        if (!ReaderPrefs.transOn(this)) return;
        if (page < 0 || page >= total) return;
        int pages = Math.max(1, ReaderPrefs.transPages(this));
        for (int i = page; i < Math.min(total, page + pages); i++) {
            requestTranslate(i, 0);
        }
    }

   /** 第 page 页发起翻译；bitmap 还没准备好时最多重试 12 次（约 6 秒）。 */
    private void requestTranslate(final int page, final int attempt) {
        if (!transAlive || isFinishing()) return;
        if (transDone.contains(page) || transBusy.contains(page)) return;
        final Bitmap bm = reader.pageBitmap(page);
        if (bm == null || bm.isRecycled()) {
            if (attempt < 12) {
                ui.postDelayed(() -> requestTranslate(page, attempt + 1), 500L);
            }
            return;
        }
        transBusy.add(page);
        setTransTag("识别中…");
        final String ocr = ReaderPrefs.transOcrLang(this);
        final String from = ReaderPrefs.transFrom(this);
        final String to = ReaderPrefs.transTarget(this);
        final String key = ReaderPrefs.transKey(this);
        new Thread(() -> {
            List<Trans.Item> items;
            try {
                items = Trans.analyze(bm, ocr, from, to, key);
            } catch (Throwable e) {
                items = new java.util.ArrayList<>();
            }
            final List<Trans.Item> res = items;
            ui.post(() -> {
                transBusy.remove(page);
                if (!transAlive || isFinishing()) return;
                if (res == null || res.isEmpty()) {
                    transDone.add(page); // 这页确实没字，别反复重试
                    setTransTag(Trans.lastError == null || Trans.lastError.length() == 0
                            ? null : "翻译失败");
                    return;
                }
                transDone.add(page);
                reader.setTrans(page, res);
                setTransTag("已译 " + res.size() + " 条");
            });
        }, "trans-" + page).start();
    }

    /** 顶栏右侧的小状态字（识别中/已译 N 条/失败），null 表示隐藏。 */
    private void setTransTag(String s) {
        if (transTag == null) return;
        if (s == null || s.length() == 0) {
            transTag.setVisibility(View.GONE);
            return;
        }
        transTag.setText(s);
        transTag.setVisibility(View.VISIBLE);
    }

    /** 重新翻译当前页（菜单里手动触发用）。 */
    private void retranslate() {
        int p = reader.currentPage();
        if (p >= 0) {
            transDone.remove(p);
            transBusy.remove(p);
            reader.clearTrans(p);
            requestTranslate(p, 0);
            Ui.toast(this, "正在重新识别第 " + (p + 1) + " 页");
        }
    }

    /** 阅读页里的翻译菜单：开关、呈现方式、重新识别。 */
    private void transMenu() {
        final String[] items = {
                "自动翻译：" + (ReaderPrefs.transOn(this) ? "开" : "关"),
                "呈现方式：" + Trans.modeName(ReaderPrefs.transMode(this)),
                "原文语言：" + Trans.ocrName(ReaderPrefs.transOcrLang(this)),
                "译成：" + Trans.langName(ReaderPrefs.transTarget(this)),
                "连续翻译：" + ReaderPrefs.transPages(this) + " 页",
                "译文竖排：" + (ReaderPrefs.transVertical(this) ? "开" : "关"),
                "更多外观设置…",
                "重新识别当前页",
        };
        new AlertDialog.Builder(this)
                .setTitle("翻译")
                .setItems(items, (DialogInterface d, int which) -> {
                    switch (which) {
                        case 0:
                            ReaderPrefs.setTransOn(this, !ReaderPrefs.transOn(this));
                            if (ReaderPrefs.transOn(this)) {
                                transDone.clear();
                                maybeTranslate(reader.currentPage());
                            } else {
                                reader.setTransStyle(ReaderPrefs.transMode(this), ReaderPrefs.transScale(this));
                                for (int i = 0; i < total; i++) reader.clearTrans(i);
                                setTransTag(null);
                            }
                            break;
                        case 1:
                            pickTransMode();
                            break;
                        case 2:
                            pickOcrLang();
                            break;
                        case 3:
                            pickTransLang();
                            break;
                        case 4:
                            pickTransPages();
                            break;
                        case 5:
                            ReaderPrefs.setTransVertical(this, !ReaderPrefs.transVertical(this));
                            syncTransStyle();
                            reader.invalidate();
                            Ui.toast(this, ReaderPrefs.transVertical(this) ? "译文改为竖排" : "译文改为横排");
                            break;
                        case 6:
                            startActivity(new Intent(this, TransActivity.class));
                            break;
                        case 7:
                            retranslate();
                            break;
                        default:
                            break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void pickTransMode() {
        final String[] names = {
                Trans.modeName(Trans.MODE_OVERLAY),
                Trans.modeName(Trans.MODE_BESIDE),
                Trans.modeName(Trans.MODE_LIST)};
        final int[] vals = {Trans.MODE_OVERLAY, Trans.MODE_BESIDE, Trans.MODE_LIST};
        int checked = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i] == ReaderPrefs.transMode(this)) checked = i;
        new AlertDialog.Builder(this)
                .setTitle("译文呈现方式")
                .setSingleChoiceItems(names, checked, (DialogInterface d, int which) -> {
                    ReaderPrefs.setTransMode(this, vals[which]);
                    reader.setTransStyle(vals[which], ReaderPrefs.transScale(this));
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickOcrLang() {
        final String[] codes = Trans.OCR_LANGS;
        String[] names = new String[codes.length];
        int checked = 0;
        for (int i = 0; i < codes.length; i++) {
            names[i] = Trans.ocrName(codes[i]);
            if (codes[i].equals(ReaderPrefs.transOcrLang(this))) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("原文语言")
                .setSingleChoiceItems(names, checked, (DialogInterface d, int which) -> {
                    ReaderPrefs.setTransOcrLang(this, codes[which]);
                    transDone.clear();
                    reader.setTransStyle(ReaderPrefs.transMode(this), ReaderPrefs.transScale(this));
                    for (int i = 0; i < total; i++) reader.clearTrans(i);
                    maybeTranslate(reader.currentPage());
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickTransLang() {
        final String[][] langs = Trans.LANGS;
        String[] names = new String[langs.length];
        int checked = 0;
        for (int i = 0; i < langs.length; i++) {
            names[i] = langs[i][1];
            if (langs[i][0].equals(ReaderPrefs.transTarget(this))) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("译成")
                .setSingleChoiceItems(names, checked, (DialogInterface d, int which) -> {
                    ReaderPrefs.setTransTarget(this, langs[which][0]);
                    transDone.clear();
                    for (int i = 0; i < total; i++) reader.clearTrans(i);
                    maybeTranslate(reader.currentPage());
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickTransPages() {
        final String[] names = {"只译当前页", "当前页 + 后 1 页", "当前页 + 后 2 页",
                "当前页 + 后 4 页", "当前页 + 后 9 页"};
        final int[] vals = {1, 2, 3, 5, 10};
        int checked = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i] == ReaderPrefs.transPages(this)) checked = i;
        new AlertDialog.Builder(this)
                .setTitle("连续翻译页数")
                .setSingleChoiceItems(names, checked, (DialogInterface d, int which) -> {
                    ReaderPrefs.setTransPages(this, vals[which]);
                    maybeTranslate(reader.currentPage());
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void onReachEnd() {
        if (ReaderPrefs.autoPage(this) <= 0) Ui.toast(this, "已经是最后一页");
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyPrefs();
        // 从设置页返回时外观可能已被改过：重推一次并让已译的页重绘。
        syncTransStyle();
        startBatteryWatch();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 离线阅读时把当前页写回 info.json，下次点封面从这页接着读。
        if (localDir != null && reader != null) {
            try {
                Downloader.saveLastPage(new java.io.File(localDir), reader.currentPage());
            } catch (Throwable ignored) {
            }
        }
        // 在线阅读也记一份进度，一定时间内重复打开这本直接从上次那页继续。
        if (aid != null && aid.length() > 0 && reader != null) {
            ReaderPrefs.saveProgress(this, aid, reader.currentPage());
        }
        ui.removeCallbacks(autoTick);
        stopBatteryWatch();
    }

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        // 音量键翻页（可在设置里开关）。交给系统自带的长按重复：短按翻一页，
        // 长按时系统会连续派发 repeatCount 递增的 ACTION_DOWN，每次都翻一页，
        // 效果就是「按住连续翻」。返回 true 吃掉事件，避免同时去调音量。
        if (ReaderPrefs.volumeKeys(this) && reader != null) {
            boolean rev = ReaderPrefs.reverseVolume(this);
            if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
                volumeFlip(rev ? -1 : +1);
                return true;
            } else if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
                volumeFlip(rev ? +1 : -1);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, android.view.KeyEvent event) {
        // 吃掉音量键的 UP，配合 onKeyDown 一起完全接管，不产生音量变化。
        if (ReaderPrefs.volumeKeys(this)
                && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                    || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    /**
     * 音量键翻一页。走 scrollToPage 立即落位，不经过横向翻页的吸附动画：
     * 否则长按连翻时上一段动画还没结束（200ms）就被下一次打断，hPage 一直
     * 不提交，页面就卡在一页上闪、永远只翻一页。
     */
    private void volumeFlip(int dir) {
        int total = reader.total();
        if (total <= 0) return;
        int p = reader.currentPage() + dir;
        if (p < 0) {
            Ui.toast(this, "已经是第一页");
            return;
        }
        if (p >= total) {
            Ui.toast(this, "已经是最后一页");
            return;
        }
        reader.scrollToPage(p);
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
