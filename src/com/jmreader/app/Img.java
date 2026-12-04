package com.jmreader.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 图片加载：内存 LRU + 磁盘缓存 + 打乱还原。 */
public class Img {

    public interface Cb {
        void ok(Bitmap bm);
        void fail(String e);
    }

    private static Img sInst;

    /** 本地文件伪 URL 前缀：Img.load 见到它就直接读磁盘，不联网。 */
    public static final String LOCAL_PREFIX = "file://";

    public static String localUrl(File f) {
        return LOCAL_PREFIX + f.getAbsolutePath();
    }

    public static synchronized Img get(Context c) {
        if (sInst == null) sInst = new Img(c.getApplicationContext());
        return sInst;
    }

    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> mem;
    private final File diskDir;
    private final ThreadPoolExecutor pool;
    private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);

    private Img(Context c) {
        app = c;
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        int cacheMb = ReaderPrefs.cacheMb(app);
        int capKb = cacheMb > 0 ? cacheMb * 1024 : maxKb / 6;
        mem = new LruCache<String, Bitmap>(capKb) {
            @Override
            protected int sizeOf(String k, Bitmap v) {
                return v.getByteCount() / 1024;
            }
        };
        diskDir = new File(c.getCacheDir(), "img");
        if (!diskDir.exists()) diskDir.mkdirs();
        // 队列必须无界：列表滚动时一屏能挂几十个封面，有界队列一旦拒绝就把异常
        // 抛到主线程直接崩溃。真正的限流靠 3 个线程与内存/磁盘缓存。
        pool = new ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS,
                new LinkedBlockingDeque<>(),
                r -> {
                    Thread t = new Thread(r, "img");
                    t.setPriority(Thread.NORM_PRIORITY - 1);
                    return t;
                });
    }

    public static boolean online(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    private File diskFile(String url) {
        return new File(diskDir, Api.md5(url));
    }

    /** 只查内存缓存，命中就立即返回，否则返回 null。 */
    public Bitmap peek(String url) {
        return mem.get(url);
    }

    /** 把已解码的位图塞进内存缓存（下载器等场景复用）。 */
    public void put(String url, Bitmap bm) {
        if (url != null && bm != null) mem.put(url, bm);
    }

    /**
     * 异步取图。targetW<=0 表示按原始尺寸；strips>0 表示需要还原打乱。
     */
    public void load(final String url, final int targetW0, final int strips, final Cb cb) {
        if (url == null) {
            if (cb != null) cb.fail("empty url");
            return;
        }
        // targetW 太小说明调用方还没测量出视图宽度。此时按它解码只会得到一张
        // 几像素宽的位图，铺满屏幕就是一片纯色 —— 正是「前几页纯色、过一会
        // 又恢复」的成因之一。小于 64px 一律当作「按原尺寸」。
        final int targetW = (targetW0 > 0 && targetW0 < 64) ? 0 : targetW0;
        final String key = url + "#" + targetW + "#" + strips;
        Bitmap k2 = mem.get(key);
        if (k2 != null) {
            if (cb != null) cb.ok(k2);
            return;
        }
        try {
            pool.execute(() -> runTask(url, targetW, strips, cb, key));
        } catch (Throwable t) {
            failOnUi(cb, "排队失败");
        }
    }

    private void runTask(String url, int targetW, int strips, Cb cb, String key) {
        try {
            // file:// 直接读本地文件（离线阅读），其余走磁盘缓存 + 下载
            byte[] data;
            if (url != null && url.startsWith(LOCAL_PREFIX)) {
                data = readLocal(url.substring(LOCAL_PREFIX.length()));
            } else {
                data = readDisk(url);
                if (data == null) data = download(url);
            }
            if (data == null) {
                failOnUi(cb, "下载失败");
                return;
            }
            // 打乱还原必须基于原图高度：条带几何 u = H % strips 与 H 同余，
            // 一旦先降采样，H 变了（如 1000 -> 500，u 从 4 变 8），条带边界整体错位，
            // 页面上就是一条条横向细缝。所以先全尺寸解码 + 还原，最后再缩放到显示宽度。
            Bitmap bm;
            if (strips > 0) {
                bm = decode(data, 0);
                if (bm == null) {
                    failOnUi(cb, "解码失败");
                    return;
                }
                Bitmap fixed = unscramble(bm, strips);
                if (fixed != null && fixed != bm) {
                    bm = fixed;
                }
                if (targetW > 0 && bm.getWidth() > targetW) {
                    try {
                        int h2 = Math.max(1, (int) ((long) bm.getHeight() * targetW / bm.getWidth()));
                        Bitmap scaled = Bitmap.createScaledBitmap(bm, targetW, h2, true);
                        if (scaled != bm) bm = scaled;
                    } catch (Throwable ignored) {
                    }
                }
            } else {
                bm = decode(data, targetW);
                if (bm == null) {
                    failOnUi(cb, "解码失败");
                    return;
                }
            }
            // 只按带宽度信息的复合键缓存：裸 url 键不带宽度，谁先解码谁占坑，
            // 之后别的宽度命中它就会拿到尺寸不对的图（列表小图被当成阅读大图）。
            mem.put(key, bm);
            final Bitmap out = bm;
            ui.post(() -> { if (cb != null) cb.ok(out); });
        } catch (Throwable t) {
            Log.w("JmImg", "load " + url + " -> " + t);
            failOnUi(cb, String.valueOf(t.getMessage()));
        }
    }

    private void failOnUi(final Cb cb, final String e) {
        ui.post(() -> { if (cb != null) cb.fail(e); });
    }

    private byte[] readDisk(String url) {
        File f = diskFile(url);
        // 小于 1KB 的缓存文件基本不可能是完整的漫画页（多半是半截），当未命中处理
        if (!f.exists() || f.length() < 1024) return null;
        try {
            return readAll(new java.io.FileInputStream(f));
        } catch (Exception e) {
            return null;
        }
    }

    /** 读本地绝对路径（离线阅读用）。 */
    private static byte[] readLocal(String path) {
        try {
            File f = new File(path);
            if (!f.exists() || f.length() == 0) return null;
            return readAll(new java.io.FileInputStream(f));
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] download(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12)");
            c.setRequestProperty("Referer", "https://" + "18comic.vip" + "/");
            int code = c.getResponseCode();
            if (code != 200) {
                Log.w("JmImg", "http " + code + " " + url);
                return null;
            }
            long expect = -1;
            try {
                expect = c.getContentLength();
            } catch (Throwable ignored) {
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            byte[] data = bo.toByteArray();
            // 传一半断掉时 in.read 会正常返回 -1，拿到的是一张残缺的图：
            // 解码可能「成功」但下半部分是灰块/纯色。必须按 Content-Length 校验，
            // 凑不齐就当失败，下次重新抓。
            if (expect > 0 && data.length < expect) {
                Log.w("JmImg", "short read " + data.length + "/" + expect + " " + url);
                return null;
            }
            // 先写临时文件再改名：直接往缓存文件里写，中途被杀会留下半截文件，
            // 之后每次读盘都拿到它，那一页就永远是纯色。
            try {
                File f = diskFile(url);
                File tmp = new File(f.getAbsolutePath() + ".tmp");
                FileOutputStream fo = new FileOutputStream(tmp);
                fo.write(data);
                fo.close();
                if (!tmp.renameTo(f)) {
                    // 有些机型 rename 覆盖已存在文件会失败，退化成先删再改名
                    f.delete();
                    tmp.renameTo(f);
                }
            } catch (Exception ignore) {
            }
            return data;
        } catch (Exception e) {
            Log.w("JmImg", "dl " + url + " -> " + e);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toByteArray();
    }

    private static Bitmap decode(byte[] data, int targetW) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int w = o.outWidth;
        if (targetW > 0 && w > targetW * 2) {
            int sample = 1;
            while (w / (sample * 2) >= targetW) sample *= 2;
            o.inSampleSize = sample;
        }
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (bm == null) {
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        }
        return bm;
    }

    /**
     * 下载时一次性还原：把打乱的图片字节解码 → 还原 → 重新编码。
     * 离线阅读因此永远不用再做「全尺寸解码 + 逐条搬运」这套重活，打开就快；
     * 不需要还原的图原样返回，避免多余的重编码损失。
     */
    public static byte[] fixScrambled(byte[] data, String pid, String stem, int scrambleId) {
        if (data == null || data.length < 512) return data;
        int n = Api.scrambleStrips(pid, stem);
        if (!(Api.needsUnscramble(pid, scrambleId) && n > 1)) return data;
        Bitmap bm = decode(data, 0);
        if (bm == null) return data;
        Bitmap fixed = unscramble(bm, n);
        if (fixed == null || fixed == bm) return data;
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            // 存 WebP 而不是 JPEG：原始章节图就是 webp，改回原格式既能对齐
            // 「原本图片格式」的要求，质量又比 JPEG 好（漫画线条更干净），
            // 体积比无损 PNG 小得多，离线阅读解码也快。
            fixed.compress(Bitmap.CompressFormat.WEBP, 100, bo);
            byte[] out = bo.toByteArray();
            if (out != null && out.length >= 512) return out;
        } catch (Throwable t) {
            Log.w("JmImg", "fixScrambled encode failed", t);
        }
        return data;
    }

    /**
     * 把被切成 strips 条并打乱顺序的图还原。
     * 服务端规则：底部条带先放，条带顺序整体倒置。
     */
    public static Bitmap unscramble(Bitmap src, int strips) {
        if (strips <= 1 || src == null) return src;
        int W = src.getWidth(), H = src.getHeight();
        if (W <= 0 || H <= 0) return src;
        Bitmap out;
        try {
            out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) {
            return src;
        }
        // 用 getPixels/setPixels 做整数像素搬运：Canvas.drawBitmap 即使 src/dst 等大
        // 也可能因 bitmap 与 canvas 的 density 不一致而走缩放路径，在条带边界混入
        // 邻近像素，页面上表现为一条条横向细缝。纯数组拷贝不经过 Canvas，绝对精确。
        int u = H % strips;
        for (int f = 0; f < strips; f++) {
            int h = H / strips;
            int p0 = h * f;
            int g = H - h * (f + 1) - u;
            if (f == 0) h += u;
            else p0 += u;
            if (h <= 0) continue;
            if (p0 < 0) { h += p0; p0 = 0; }
            if (p0 + h > H) h = H - p0;
            if (h <= 0) continue;
            // 目标位置：源图第 f 条（自底向上）= 目标的第 f 条（自顶向下）
            int dstTop = p0;
            int srcTop = g;
            if (srcTop < 0) srcTop = 0;
            if (srcTop + h > H) h = H - srcTop;
            if (h <= 0) continue;
            int[] buf;
            try {
                buf = new int[W * h];
            } catch (Throwable t) {
                return src;
            }
            try {
                src.getPixels(buf, 0, W, 0, srcTop, W, h);
                out.setPixels(buf, 0, W, 0, dstTop, W, h);
            } catch (Throwable t) {
                return src;
            }
        }
        return out;
    }
}
