package com.jmreader.app;

import android.graphics.Bitmap;
import android.graphics.RectF;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * 漫画页翻译：一页图进来，出一组「原文框 + 译文」。
 *
 * 两步走：
 * 1. OCR —— 用 ocr.space 的云端接口（整页上传，它自己会把竖排日文按行切开并
 *    给出每行/每字的像素坐标）。本地 Tesseract 对漫画竖排几乎全废，只作兜底。
 * 2. 翻译 —— 用 MyMemory 的免费接口，按行整段提交（多行用 \n 连接，接口会
 *    保持行数），行数对不上再退化成逐行。
 *
 * 坐标一律归一化到 0..1（相对整页图），这样阅读器按任意缩放绘制都不用换算。
 */
public final class Trans {

    private static final String TAG = "JMTrans";

    private Trans() {
    }

    /** 一条译文：归一化框 + 原文 + 译文。 */
    public static class Item {
        public final RectF box;
        public final String src;
        public final String dst;

        public Item(float l, float t, float r, float b, String src, String dst) {
            box = new RectF(l, t, r, b);
            this.src = src == null ? "" : src;
            this.dst = dst == null ? "" : dst;
        }
    }

    /** 盖在原文气泡上。 */
    public static final int MODE_OVERLAY = 0;
    /** 在原文旁边生成一条译文。 */
    public static final int MODE_BESIDE = 1;
    /** 页面下方统一列出本页译文。 */
    public static final int MODE_LIST = 2;

    public static String modeName(int m) {
        if (m == MODE_BESIDE) return "旁注（原文旁边）";
        if (m == MODE_LIST) return "页面下方列表";
        return "覆盖原文";
    }

    /** OCR 语言 -> ocr.space 的 language 参数。 */
    public static String ocrCode(String v) {
        if ("chi_sim".equals(v)) return "chs";
        if ("chi_tra".equals(v)) return "cht";
        if ("eng".equals(v)) return "eng";
        if ("kor".equals(v)) return "kor";
        return "jpn";
    }

    public static String ocrName(String v) {
        if ("chi_sim".equals(v)) return "简体中文";
        if ("chi_tra".equals(v)) return "繁體中文";
        if ("eng".equals(v)) return "English";
        if ("kor".equals(v)) return "한국어";
        return "日本語";
    }

    public static final String[] OCR_LANGS = {"jpn", "chi_sim", "chi_tra", "eng", "kor"};

    /** 翻译语言：值 = 接口语言代码。 */
    public static final String[][] LANGS = {
            {"zh-CN", "中文（简体）"},
            {"zh-TW", "中文（繁體）"},
            {"en", "English"},
            {"ja", "日本語"},
    };

    public static String langName(String code) {
        for (String[] l : LANGS) {
            if (l[0].equals(code)) return l[1];
        }
        return code;
    }

    // ------------------------------------------------------------- 主流程

    /**
     * 分析一页：OCR + 翻译。blocking，必须在后台线程调用。
     *
     * @param bm      整页位图（未打乱的原图位置即可，坐标会按它归一化）
     * @param ocrLang OCR 语言（见 OCR_LANGS）
     * @param from    源语言（翻译接口用，如 ja）
     * @param to      目标语言（如 zh-CN）
     * @param key     ocr.space 的 API key，空串用公共 demo key
     */
    public static List<Item> analyze(Bitmap bm, String ocrLang, String from, String to, String key) {
        List<Item> out = new ArrayList<>();
        if (bm == null || bm.isRecycled() || bm.getWidth() <= 0) return out;

        // 太大了没必要，OCR 对 1000px 宽已经够，还能省流量和时间
        int maxW = 1000;
        Bitmap up = bm;
        if (bm.getWidth() > maxW) {
            float s = maxW / (float) bm.getWidth();
            try {
                up = Bitmap.createScaledBitmap(bm, maxW,
                        Math.max(1, Math.round(bm.getHeight() * s)), true);
            } catch (Throwable e) {
                up = bm;
            }
        }
        List<Item> lines = new ArrayList<>();
        try {
            byte[] jpg = jpeg(up, 82);
            if (jpg == null || jpg.length == 0) return out;
            lines = ocr(jpg, up.getWidth(), up.getHeight(), ocrLang, key);
        } catch (Throwable e) {
            Log.e(TAG, "ocr failed", e);
        } finally {
            if (up != bm && up != null && !up.isRecycled()) up.recycle();
        }
        if (lines.isEmpty()) return out;

        // 整页译文：把各行拼起来一次翻完（省请求数、上下文连贯）
        String[] src = new String[lines.size()];
        for (int i = 0; i < lines.size(); i++) src[i] = lines.get(i).src;
        String[] dst = translateLines(src, from, to);

        for (int i = 0; i < lines.size(); i++) {
            String t = dst[i];
            if (t == null || t.trim().length() == 0) continue;
            String s = src[i];
            // OCR 会读出一些零碎的拟声词/装饰字，太短的直接丢掉
            if (s.trim().length() < 2) continue;
            RectF b = lines.get(i).box;
            out.add(new Item(b.left, b.top, b.right, b.bottom, s, t.trim()));
        }
        return out;
    }

    private static byte[] jpeg(Bitmap bm, int q) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, q, bo);
            return bo.toByteArray();
        } catch (Throwable e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- OCR

    /** 上传一页做 OCR，返回归一化坐标的原文行。 */
    private static List<Item> ocr(byte[] jpg, int w, int h, String ocrLang, String key) {
        List<Item> out = new ArrayList<>();
        String apiKey = (key == null || key.trim().length() == 0) ? "helloworld" : key.trim();
        String boundary = "----JMReader" + System.currentTimeMillis();
        HttpURLConnection c = null;
        try {
            URL url = new URL("https://api.ocr.space/parse/image");
            c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(45000);
            c.setRequestProperty("apikey", apiKey);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

            OutputStream os = c.getOutputStream();
            field(os, boundary, "language", ocrCode(ocrLang));
            field(os, boundary, "isOverlayRequired", "true");
            field(os, boundary, "scale", "false");
            field(os, boundary, "OCREngine", "2");
            field(os, boundary, "detectOrientation", "true");
            field(os, boundary, "filetype", "JPG");
            // 文件部分
            StringBuilder head = new StringBuilder();
            head.append("--").append(boundary).append("\r\n");
            head.append("Content-Disposition: form-data; name=\"file\"; filename=\"page.jpg\"\r\n");
            head.append("Content-Type: image/jpeg\r\n\r\n");
            os.write(head.toString().getBytes("UTF-8"));
            os.write(jpg);
            os.write("\r\n".getBytes("UTF-8"));
            os.write(("--" + boundary + "--\r\n").getBytes("UTF-8"));
            os.flush();
            os.close();

            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "ocr http " + code);
                return out;
            }
            String body = read(c.getInputStream());
            JSONObject o = new JSONObject(body);
            String err = o.optString("ErrorMessage", "");
            if (err != null && err.length() > 0 && !"null".equals(err)) {
                String flat = err;
                if (flat.startsWith("[")) {
                    JSONArray ea = o.optJSONArray("ErrorMessage");
                    if (ea != null && ea.length() > 0) flat = ea.optString(0, "");
                }
                Log.w(TAG, "ocr err " + flat);
                lastError = flat;
                return out;
            }
            JSONArray pr = o.optJSONArray("ParsedResults");
            if (pr == null || pr.length() == 0) return out;
            JSONObject p0 = pr.optJSONObject(0);
            if (p0 == null) return out;
            JSONObject ov = p0.optJSONObject("TextOverlay");
            JSONArray ls = ov == null ? null : ov.optJSONArray("Lines");
            if (ls == null) return out;

            float fw = Math.max(1, w), fh = Math.max(1, h);
            for (int i = 0; i < ls.length(); i++) {
                JSONObject ln = ls.optJSONObject(i);
                if (ln == null) continue;
                String text = ln.optString("LineText", "").trim();
                if (text.length() == 0) continue;
                JSONArray ws = ln.optJSONArray("Words");
                float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE;
                float x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
                if (ws != null && ws.length() > 0) {
                    for (int k = 0; k < ws.length(); k++) {
                        JSONObject wd = ws.optJSONObject(k);
                        if (wd == null) continue;
                        float l = (float) wd.optDouble("Left", 0);
                        float t = (float) wd.optDouble("Top", 0);
                        float ww = (float) wd.optDouble("Width", 0);
                        float hh = (float) wd.optDouble("Height", 0);
                        if (l < x0) x0 = l;
                        if (t < y0) y0 = t;
                        if (l + ww > x1) x1 = l + ww;
                        if (t + hh > y1) y1 = t + hh;
                    }
                }
                if (x1 <= x0 || y1 <= y0) {
                    // 没有逐字坐标时退回整行给出的范围
                    float t = (float) ln.optDouble("MinTop", 0);
                    float hh = (float) ln.optDouble("MaxHeight", 0);
                    x0 = 0;
                    y0 = t;
                    x1 = fw;
                    y1 = t + hh;
                }
                out.add(new Item(clamp(x0 / fw), clamp(y0 / fh), clamp(x1 / fw), clamp(y1 / fh),
                        text, null));
            }
            return out;
        } catch (Throwable e) {
            Log.e(TAG, "ocr request failed", e);
            lastError = String.valueOf(e);
            return out;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static float clamp(float v) {
        if (v < 0f) return 0f;
        if (v > 1f) return 1f;
        return v;
    }

    private static void field(OutputStream os, String boundary, String name, String value)
            throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("--").append(boundary).append("\r\n");
        sb.append("Content-Disposition: form-data; name=\"").append(name).append("\"\r\n\r\n");
        sb.append(value).append("\r\n");
        os.write(sb.toString().getBytes("UTF-8"));
    }

    /** 最近一次失败原因，设置页/菜单里能直接看到，省得瞎猜。 */
    public static String lastError = "";

    // -------------------------------------------------------------- 翻译

    /**
     * 逐行翻译。返回与输入等长，失败的位置是 null。
     *
     * 一次提交整段能保留上下文、也更省请求；但接口对单次长度有上限，
     * 所以按字符数切片，每片内部仍用 \n 连接。
     */
    public static String[] translateLines(String[] lines, String from, String to) {
        String[] out = new String[lines.length];
        if (lines.length == 0) return out;
        int i = 0;
        while (i < lines.length) {
            StringBuilder sb = new StringBuilder();
            int j = i;
            while (j < lines.length) {
                String t = lines[j] == null ? "" : lines[j].replace('\n', ' ');
                if (sb.length() > 0 && sb.length() + t.length() + 1 > 420) break;
                if (sb.length() > 0) sb.append('\n');
                sb.append(t);
                j++;
            }
            if (j == i) j = i + 1; // 单行就超长：硬塞一行进去
            String whole = sb.toString();
            int n = j - i;
            String res = request(whole, from, to);
            boolean ok = false;
            if (res != null) {
                String[] parts = res.split("\n", -1);
                if (parts.length == n) {
                    for (int k = 0; k < n; k++) {
                        String s = parts[k].trim();
                        out[i + k] = s.length() == 0 ? null : s;
                    }
                    ok = true;
                }
            }
            if (!ok) {
                for (int k = i; k < j; k++) {
                    String s = request(lines[k], from, to);
                    out[k] = (s != null && s.trim().length() > 0) ? s.trim() : null;
                }
            }
            i = j;
        }
        return out;
    }

    /** 单次翻译，失败返回 null。 */
    public static String request(String text, String from, String to) {
        if (text == null || text.trim().length() == 0) return null;
        String f = (from == null || from.length() == 0) ? "Autodetect" : from;
        String t = (to == null || to.length() == 0) ? "zh-CN" : to;
        String pair = f + "|" + t;
        HttpURLConnection c = null;
        try {
            String u = "https://api.mymemory.translated.net/get?q="
                    + URLEncoder.encode(text, "UTF-8")
                    + "&langpair=" + URLEncoder.encode(pair, "UTF-8");
            c = (HttpURLConnection) new URL(u).openConnection();
            c.setConnectTimeout(12000);
            c.setReadTimeout(25000);
            c.setRequestProperty("User-Agent", "JMReader/1.1 (Android)");
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                lastError = "翻译接口 HTTP " + code;
                return null;
            }
            String body = read(c.getInputStream());
            JSONObject o = new JSONObject(body);
            int st = o.optInt("responseStatus", 0);
            if (st != 200) {
                String d = o.optString("responseDetails", "");
                lastError = "翻译接口 " + st + " " + d;
                return null;
            }
            JSONObject data = o.optJSONObject("responseData");
            if (data == null) return null;
            String r = data.optString("translatedText", "");
            if (r.length() == 0) return null;
            if (r.startsWith("MYMEMORY WARNING")) {
                lastError = "翻译接口已达当日额度上限";
                return null;
            }
            // 接口偶尔回 HTML 实体
            r = r.replace("&quot;", "\"").replace("&#39;", "'")
                    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">");
            return r;
        } catch (Throwable e) {
            Log.e(TAG, "translate failed", e);
            lastError = String.valueOf(e);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }
}
