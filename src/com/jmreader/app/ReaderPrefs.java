package com.jmreader.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/** 阅读器偏好：翻页方式、页面缩放、自动翻页、屏幕常亮、显示进度/时钟。 */
public final class ReaderPrefs {

    private static final String NAME = "reader";

    private ReaderPrefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static int mode(Context c) {
        return sp(c).getInt("mode", ReaderView.MODE_VERTICAL);
    }

    public static void setMode(Context c, int v) {
        sp(c).edit().putInt("mode", v).apply();
    }

    public static int fitMode(Context c) {
        return sp(c).getInt("fit", ReaderView.FIT_SCREEN);
    }

    public static void setFitMode(Context c, int v) {
        sp(c).edit().putInt("fit", v).apply();
    }

    /** 自动翻页间隔（秒），0 表示关闭。 */
    public static int autoPage(Context c) {
        return sp(c).getInt("auto", 0);
    }

    public static void setAutoPage(Context c, int v) {
        sp(c).edit().putInt("auto", v).apply();
    }

    public static boolean keepScreenOn(Context c) {
        return sp(c).getBoolean("awake", false);
    }

    public static void setKeepScreenOn(Context c, boolean v) {
        sp(c).edit().putBoolean("awake", v).apply();
    }

    public static boolean showProgress(Context c) {
        return sp(c).getBoolean("progress", true);
    }

    public static void setShowProgress(Context c, boolean v) {
        sp(c).edit().putBoolean("progress", v).apply();
    }

    public static boolean showClock(Context c) {
        return sp(c).getBoolean("clock", false);
    }

    public static void setShowClock(Context c, boolean v) {
        sp(c).edit().putBoolean("clock", v).apply();
    }

    /** 章节/分卷列表是否用几乘几的方形网格排布（否则竖列）。 */
    public static boolean chapterGrid(Context c) {
        return sp(c).getBoolean("chapterGrid", false);
    }

    public static void setChapterGrid(Context c, boolean v) {
        sp(c).edit().putBoolean("chapterGrid", v).apply();
    }

    /** 主题：亮色 / 暗色 / 跟随系统。 */
    public static final int THEME_LIGHT = 0;
    public static final int THEME_DARK = 1;
    public static final int THEME_SYSTEM = 2;

    public static int theme(Context c) {
        return sp(c).getInt("theme", THEME_LIGHT);
    }

    public static void setTheme(Context c, int v) {
        sp(c).edit().putInt("theme", v).apply();
    }

    /** 音量键翻页。 */
    public static boolean volumeKeys(Context c) {
        return sp(c).getBoolean("volumeKeys", false);
    }

    public static void setVolumeKeys(Context c, boolean v) {
        sp(c).edit().putBoolean("volumeKeys", v).apply();
    }

    /** 音量键翻页方向反转：默认 音量+ = 上一页 / 音量- = 下一页。 */
    public static boolean reverseVolume(Context c) {
        return sp(c).getBoolean("reverseVolume", false);
    }

    public static void setReverseVolume(Context c, boolean v) {
        sp(c).edit().putBoolean("reverseVolume", v).apply();
    }

    /** 阅读页屏幕方向：0=跟随系统 / 1=锁定横屏 / 2=锁定竖屏。 */
    public static final int ORIENT_SYSTEM = 0;
    public static final int ORIENT_LANDSCAPE = 1;
    public static final int ORIENT_PORTRAIT = 2;

    public static int orientation(Context c) {
        return sp(c).getInt("orientation", ORIENT_SYSTEM);
    }

    public static void setOrientation(Context c, int v) {
        sp(c).edit().putInt("orientation", v).apply();
    }

    public static String orientationName(int v) {
        if (v == ORIENT_LANDSCAPE) return "锁定横屏";
        if (v == ORIENT_PORTRAIT) return "锁定竖屏";
        return "跟随系统";
    }

    /** 阅读页全屏（隐藏状态栏/导航栏，沉浸式）。 */
    public static boolean fullscreen(Context c) {
        return sp(c).getBoolean("fullscreen", false);
    }

    public static void setFullscreen(Context c, boolean v) {
        sp(c).edit().putBoolean("fullscreen", v).apply();
    }

    /** 阅读页顶栏显示电量百分比。 */
    public static boolean showBattery(Context c) {
        return sp(c).getBoolean("battery", false);
    }

    public static void setShowBattery(Context c, boolean v) {
        sp(c).edit().putBoolean("battery", v).apply();
    }

    /** 阅读缓存上限（MB）。 */
    public static int cacheMb(Context c) {
        return sp(c).getInt("cacheMb", 64);
    }

    public static void setCacheMb(Context c, int v) {
        sp(c).edit().putInt("cacheMb", v).apply();
    }

    /** 首页是否显示分类导航条。 */
    public static boolean showHomeCategories(Context c) {
        return sp(c).getBoolean("homeCategories", true);
    }

    public static void setShowHomeCategories(Context c, boolean v) {
        sp(c).edit().putBoolean("homeCategories", v).apply();
    }

    /** 网格/列表每行显示个数：0 = 自动（按屏宽，横屏多竖屏少），1..6 = 固定列数。 */
    public static int gridCols(Context c) {
        return sp(c).getInt("gridCols", 0);
    }

    public static void setGridCols(Context c, int v) {
        sp(c).edit().putInt("gridCols", v).apply();
    }

    public static String gridColsName(int v) {
        if (v <= 0) return "自动";
        return v + " 列";
    }

    /** 解析实际列数：固定列数优先，0 = 按屏宽自动（横屏多、竖屏少）。 */
    public static int gridColsResolved(Context c) {
        int v = gridCols(c);
        if (v > 0) return v;
        float dp = c.getResources().getDisplayMetrics().widthPixels
                / c.getResources().getDisplayMetrics().density;
        if (dp >= 900) return 6;
        if (dp >= 700) return 5;
        if (dp >= 560) return 4;
        return 3;
    }

    /** 下载目录（空串 = 应用私有目录）。 */
    public static String downloadPath(Context c) {
        return sp(c).getString("dlPath", "");
    }

    public static void setDownloadPath(Context c, String v) {
        sp(c).edit().putString("dlPath", v == null ? "" : v).apply();
    }

    /** 记录某本漫画的阅读进度（页码 + 时间戳），下次再打开可从上次位置继续。 */
    public static void saveProgress(Context c, String aid, int page) {
        if (aid == null || aid.length() == 0 || page < 0) return;
        sp(c).edit()
                .putInt("pg_" + aid, page)
                .putLong("pt_" + aid, System.currentTimeMillis())
                .apply();
    }

    /** 读取有效期内的阅读进度页码（0 基）；没有记录或已过期返回 -1。 */
    public static int progressPage(Context c, String aid) {
        if (aid == null || aid.length() == 0) return -1;
        long t = sp(c).getLong("pt_" + aid, 0L);
        if (t <= 0) return -1;
        if (System.currentTimeMillis() - t > PROGRESS_TTL_MS) return -1;
        return sp(c).getInt("pg_" + aid, 0);
    }

    private static final long PROGRESS_TTL_MS = 7L * 24 * 3600 * 1000;

    /** 搜索过滤用的自定义标签（逗号分隔，用户在搜索页「＋」里自己加的）。 */
    public static String searchTags(Context c) {
        return sp(c).getString("searchTags", "");
    }

    public static void setSearchTags(Context c, String v) {
        sp(c).edit().putString("searchTags", v == null ? "" : v).apply();
    }

    /** 搜索过滤选中的分类 slug（空串 = 不限分类）。 */
    public static String searchCat(Context c) {
        return sp(c).getString("searchCat", "");
    }

    public static void setSearchCat(Context c, String v) {
        sp(c).edit().putString("searchCat", v == null ? "" : v).apply();
    }

    // ---------------------------------------------------------------- 翻译

    /** 打开漫画时自动翻译当前页（及后面几页）。 */
    public static boolean transOn(Context c) {
        return sp(c).getBoolean("transOn", true);
    }

    public static void setTransOn(Context c, boolean v) {
        sp(c).edit().putBoolean("transOn", v).apply();
    }

    /** 译文呈现方式：覆盖原文 / 旁注 / 页面下方列表。 */
    public static int transMode(Context c) {
        return sp(c).getInt("transMode", Trans.MODE_OVERLAY);
    }

    public static void setTransMode(Context c, int v) {
        sp(c).edit().putInt("transMode", v).apply();
    }

    /** 原文语言（OCR 语言），见 Trans.OCR_LANGS。 */
    public static String transOcrLang(Context c) {
        return sp(c).getString("transOcr", "jpn");
    }

    public static void setTransOcrLang(Context c, String v) {
        sp(c).edit().putString("transOcr", v == null ? "jpn" : v).apply();
    }

    /** 译文语言。 */
    public static String transTarget(Context c) {
        return sp(c).getString("transTo", "zh-CN");
    }

    public static void setTransTarget(Context c, String v) {
        sp(c).edit().putString("transTo", v == null ? "zh-CN" : v).apply();
    }

    /** OCR 语言对应的翻译源语言代码；空串 = 让接口自动判断。 */
    public static String transFrom(Context c) {
        String o = transOcrLang(c);
        if ("jpn".equals(o)) return "ja";
        if ("chi_sim".equals(o) || "chi_tra".equals(o)) return "zh-CN";
        if ("eng".equals(o)) return "en";
        if ("kor".equals(o)) return "ko";
        return "";
    }

    /** 自动连续翻译的页数（含当前页）。 */
    public static int transPages(Context c) {
        return sp(c).getInt("transPages", 1);
    }

    public static void setTransPages(Context c, int v) {
        sp(c).edit().putInt("transPages", Math.max(1, Math.min(10, v))).apply();
    }

    /** 用户自己的 ocr.space key；空串用内置的公共 demo key（有频率限制）。 */
    public static String transKey(Context c) {
        return sp(c).getString("transKey", "");
    }

    public static void setTransKey(Context c, String v) {
        sp(c).edit().putString("transKey", v == null ? "" : v.trim()).apply();
    }

    /** 译文文字大小倍数（相对屏幕宽度的比例，1.0 = 跟原文框自适应）。 */
    public static float transScale(Context c) {
        return sp(c).getFloat("transScale", 1f);
    }

    public static void setTransScale(Context c, float v) {
        sp(c).edit().putFloat("transScale", Math.max(0.6f, Math.min(2f, v))).apply();
    }

    /** 译文是否竖排（日漫原文多是竖排，竖排阅读时更贴合气泡形状）。 */
    public static boolean transVertical(Context c) {
        return sp(c).getBoolean("transVert", true);
    }

    public static void setTransVertical(Context c, boolean v) {
        sp(c).edit().putBoolean("transVert", v).apply();
    }

    /** 译文文字颜色（ARGB）。 */
    public static int transTextColor(Context c) {
        return sp(c).getInt("transTextColor", 0xFF111111);
    }

    public static void setTransTextColor(Context c, int v) {
        sp(c).edit().putInt("transTextColor", v).apply();
    }

    /** 译文底板白色的不透明度（0 = 全透明，255 = 不透明白）。 */
    public static int transBgAlpha(Context c) {
        return sp(c).getInt("transBgAlpha", 242);
    }

    public static void setTransBgAlpha(Context c, int v) {
        sp(c).edit().putInt("transBgAlpha", Math.max(0, Math.min(255, v))).apply();
    }

    public static String themeName(int t) {
        if (t == THEME_DARK) return "暗色";
        if (t == THEME_SYSTEM) return "跟随系统";
        return "亮色";
    }

    public static String modeName(int m) {
        if (m == ReaderView.MODE_LTR) return "从左往右";
        if (m == ReaderView.MODE_RTL) return "从右往左";
        return "上下滑动";
    }

    public static String fitName(int f) {
        if (f == ReaderView.FIT_WIDTH) return "适应宽度";
        if (f == ReaderView.FIT_HEIGHT) return "适应高度";
        return "匹配屏幕";
    }
}
