package com.jmreader.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 离线下载：一次性把整本的图片抓到 /sdcard/Android/data/<pkg>/files/downloads/<aid>/ 下。
 * 目录里额外写一个 info.json 记录标题、页数、是否完成，方便管理页展示。
 */
public class Downloader {

    private static final String TAG = "JmDownload";
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler UI = new Handler(Looper.getMainLooper());

    /** 一次下载的整体状态。 */
    public static class Job {
        public final String aid;
        public final String name;
        public final AtomicBoolean cancelled = new AtomicBoolean(false);
        public volatile int total;
        public volatile int done;
        /** 抓取失败的页数（每页失败都跳过继续，最后汇总）。 */
        public volatile int failed;
        /** 前几条失败原因，写进 info.json，排查「下载了但打不开」用。 */
        public final List<String> failReasons =
                java.util.Collections.synchronizedList(new ArrayList<String>());
        public volatile String error;

        Job(String aid, String name) {
            this.aid = aid;
            this.name = name;
        }

        public int percent() {
            return total <= 0 ? 0 : (int) (done * 100L / total);
        }
    }

    public interface Progress {
        void onProgress(Job job);

        void onFinish(Job job);
    }

    public static File rootDir() {
        File d;
        if (App.appCtx != null) {
            String p = ReaderPrefs.downloadPath(App.appCtx);
            d = (p != null && p.length() > 0) ? new File(p)
                    : new File(App.baseDir, "downloads");
        } else {
            d = new File(App.baseDir, "downloads");
        }
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File bookDir(String aid) {
        return new File(rootDir(), aid);
    }

    /** 已下载的页数（不含 info.json）。 */
    public static int pageCount(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return 0;
        int n = 0;
        for (File f : fs) {
            String nm = f.getName();
            if (nm.endsWith(".webp") || nm.endsWith(".jpg") || nm.endsWith(".png")) n++;
        }
        return n;
    }

    public static JSONObject readInfo(File dir) {
        try {
            File f = new File(dir, "info.json");
            if (!f.exists()) return null;
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n <= 0) break;
                off += n;
            }
            in.close();
            return new JSONObject(new String(b, "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    /** 记录离线阅读上次翻到的页（0 基），下次点封面从这页接着读。 */
    public static void saveLastPage(File dir, int page) {
        try {
            File f = new File(dir, "info.json");
            JSONObject info = readInfo(dir);
            if (info == null) info = new JSONObject();
            info.put("last_page", page);
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(info.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 开始下载一整本。已存在的图片会跳过（可重复点、可断点续传）。
     */
    public static Job start(final Context ctx, final String aid, final String name,
                            final String addtime, final String author, final JSONArray tags,
                            final Progress cb) {
        final Job job = new Job(aid, name);
        final Api api = Api.get(ctx);
        POOL.execute(() -> {
            File dir = bookDir(aid);
            if (!dir.exists()) dir.mkdirs();
            try {
                // 整本下载要走 readAllSync：long 本分多个卷，单纯的 comic_read
                // 只给第一段，用户会以为「下载完了但只读得到开头」。
                Object v = api.readAllSync(aid);
                JSONArray images = null;
                int scrambleId = 0;
                if (v instanceof JSONObject) {
                    images = ((JSONObject) v).optJSONArray("images");
                    scrambleId = ((JSONObject) v).optInt("scramble_id", 0);
                }
                if (images == null || images.length() == 0) {
                    job.error = "没有拿到章节图片";
                    finish(job, cb);
                    return;
                }
                job.total = images.length();

                List<String> urls = new ArrayList<>();
                List<String> pids = new ArrayList<>();
                for (int i = 0; i < images.length(); i++) {
                    JSONObject o = images.optJSONObject(i);
                    String u = o == null ? images.optString(i, "") : o.optString("image", "");
                    if (u != null && u.length() > 0) {
                        urls.add(u);
                        String pid = o == null ? "" : o.optString("pid", "");
                        if (pid == null || pid.length() == 0) pid = Api.photoId(u);
                        pids.add(pid == null || pid.length() == 0 ? aid : pid);
                    }
                }
                job.total = urls.size();
                final int scramble = scrambleId;

                // 并行抓图：771 页串行要十几分钟，4 并发能压到两三分钟。
                // 抓取线程只做网络+落盘，进度回调仍然经 UI handler 回主线程。
                final java.util.concurrent.atomic.AtomicInteger next =
                        new java.util.concurrent.atomic.AtomicInteger(0);
                int workers = urls.size() < 4 ? Math.max(1, urls.size()) : 4;
                List<Thread> ts = new ArrayList<>();
                for (int w = 0; w < workers; w++) {
                    Thread t = new Thread(() -> {
                        while (true) {
                            if (job.cancelled.get()) return;
                            int i = next.getAndIncrement();
                            if (i >= urls.size()) return;
                            String u = urls.get(i);
                            String pid = i < pids.size() ? pids.get(i) : aid;
                            if (pid == null || pid.length() == 0) pid = aid;
                            // 下载时就把打乱一次性还原成正常 PNG：离线阅读就不用再对每页做
                            // 「全尺寸解码 + getPixels/setPixels 逐条搬运 + 缩放」这套重活，
                            // 打开就是直接解码，不会再「离线还要加载半天/黑屏」。
                            String stem = ReaderView.fileNameOf(u);
                            int n = Api.scrambleStrips(pid, stem);
                            boolean needFix = Api.needsUnscramble(pid, scramble) && n > 1;
                            String ext = needFix ? ".webp"
                                    : (u.contains(".png") ? ".png"
                                        : u.contains(".jpg") ? ".jpg" : ".webp");
                            File out = new File(dir, String.format("%05d%s", i + 1, ext));
                            // 半截文件（可能长度 >1024、头也完整）要重新抓，否则离线
                            // 阅读时那几页解码失败 → 一片黑屏。用 fetch 里的
                            // Content-Length 校验 + isImage 双保险判定。
                            boolean ok;
                            String why = null;
                            if (out.exists() && out.length() > 1024 && isImage(out)) {
                                ok = true;
                            } else {
                                ok = false;
                                String[] reason = new String[1];
                                byte[] data = fetch(u, reason);
                                if (data == null || data.length < 512 || !isImageData(data)) {
                                    // 站点偶尔限流/超时，重试一次再判失败，避免整本空目录。
                                    if (reason[0] == null) reason[0] = "内容不是图片";
                                    data = fetch(u, reason);
                                    if (data == null || data.length < 512 || !isImageData(data)) {
                                        why = reason[0] == null ? "抓取失败" : reason[0];
                                    }
                                }
                                if (data != null && data.length >= 512 && isImageData(data)) {
                                    if (needFix) data = Img.fixScrambled(data, pid, stem, scramble);
                                    // 原子写：先写 .tmp 再改名，中途被杀不会留下半截文件。
                                    File tmp = new File(dir, out.getName() + ".tmp");
                                    try {
                                        FileOutputStream fo = new FileOutputStream(tmp);
                                        fo.write(data);
                                        fo.close();
                                        if (!tmp.renameTo(out)) {
                                            out.delete();
                                            ok = tmp.renameTo(out);
                                        } else {
                                            ok = true;
                                        }
                                    } catch (Throwable ignored) {
                                    } finally {
                                        if (tmp.exists()) tmp.delete();
                                    }
                                    if (!ok && why == null) why = "落盘失败";
                                }
                            }
                            if (!ok) {
                                job.failed++;
                                if (why != null && job.failReasons.size() < 5) {
                                    job.failReasons.add((i + 1) + ": " + why);
                                }
                            }
                            job.done++;
                            notifyProgress(job, cb);
                        }
                    });
                    t.setDaemon(true);
                    t.start();
                    ts.add(t);
                }
                for (Thread t : ts) {
                    try {
                        t.join();
                    } catch (InterruptedException ignored) {
                    }
                }
                if (job.cancelled.get()) {
                    job.error = "已取消";
                    finish(job, cb);
                    return;
                }

                JSONObject info = new JSONObject();
                info.put("aid", aid);
                info.put("name", name);
                if (addtime != null && addtime.length() > 0) info.put("addtime", addtime);
                if (author != null && author.length() > 0) info.put("author", author);
                if (tags != null) info.put("tags", tags);
                info.put("total", job.total);
                info.put("done", pageCount(dir));
                // 有页抓失败时不能把 finished 写成 true：详情页会据此判「已下载好了」
                // 而拒绝续传，用户就永远缺那几页。
                info.put("failed", job.failed);
                JSONArray whyArr = new JSONArray();
                synchronized (job.failReasons) {
                    for (String s : job.failReasons) whyArr.put(s);
                }
                info.put("fail_reasons", whyArr);
                // 图片已在下载时还原成正常图，存的是正常 PNG：离线阅读不再二次还原。
                info.put("fixed", true);
                info.put("scramble_id", 0);
                // 每页所属 id 一并存下来：离线还原要按它算打乱条数，
                // 多卷作品的页来自不同 id，只存一个 album id 会算错。
                JSONArray pidArr = new JSONArray();
                for (String p : pids) pidArr.put(p);
                info.put("pids", pidArr);
                info.put("finished", job.failed == 0);
                info.put("time", System.currentTimeMillis());
                FileOutputStream fo = new FileOutputStream(new File(dir, "info.json"));
                fo.write(info.toString().getBytes("UTF-8"));
                fo.close();
                if (job.failed > 0) {
                    job.error = "有 " + job.failed + " 张没抓到";
                }
            } catch (Throwable t) {
                Log.w(TAG, "download failed", t);
                job.error = t.toString();
            }
            finish(job, cb);
        });
        return job;
    }

    private static volatile long lastUi;

    /** 进度回调限流到约 8 次/秒：771 页每页都 post 会挤占主线程。 */
    private static void notifyProgress(final Job job, final Progress cb) {
        if (cb == null) return;
        long now = System.currentTimeMillis();
        if (now - lastUi < 120 && job.done < job.total) return;
        lastUi = now;
        UI.post(() -> cb.onProgress(job));
    }

    private static void finish(final Job job, final Progress cb) {
        if (cb == null) return;
        UI.post(() -> cb.onFinish(job));
    }

    /**
     * 文件是不是一张可解码的完整图片。
     * 下载中断会留下只有头部的半截文件，长度可能已经 >1024 字节；下次从断点
     * 续传时如果只按长度判定「已存在」，就会把半截文件当成好的留在目录里，
     * 阅读时那几页解码失败 → 一片纯色。
     */
    private static boolean isImage(File f) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            return o.outWidth > 0 && o.outHeight > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 内存里这堆字节是不是一张能解码的完整图（写完落盘前先验一次，防半截）。 */
    private static boolean isImageData(byte[] data) {
        if (data == null || data.length < 512) return false;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
            return o.outWidth > 0 && o.outHeight > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static byte[] fetch(String url) {
        return fetch(url, null);
    }

    /** @param why 传出失败原因（HTTP 码 / 异常），成功后保持 null。 */
    private static byte[] fetch(String url, String[] why) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12)");
            c.setRequestProperty("Referer", "https://18comic.vip");
            int code = c.getResponseCode();
            if (code >= 400) {
                if (why != null && why.length > 0) why[0] = "HTTP " + code;
                return null;
            }
            InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            byte[] data = bo.toByteArray();
            long expect = c.getContentLength();
            if (expect > 0 && data.length < expect) {
                if (why != null && why.length > 0) why[0] = "只收到 " + data.length + "/" + expect;
                return null;
            }
            return data;
        } catch (Exception e) {
            Log.w(TAG, "fetch " + url + " -> " + e);
            if (why != null && why.length > 0) why[0] = e.getClass().getSimpleName();
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
