package com.jmreader.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * JM 服务端协议客户端：主机发现、请求签名、AES 响应解密、图片地址拼接。
 */
public class Api {

    public interface Cb {
        void done(Object val, String err);
    }

    private static final String APP_TOKEN = "185Hcomic3PAPP7R";
    private static final String VER = "2.1.14";

    private static final String[] NEWSVR = {
            "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt",
            "https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt"
    };
    private static final String[] FALLBACK_HOSTS = {
            "www.cdnbtd.cc", "www.cdnutc.cc", "www.cdngwc.net",
            "www.cdngwc.club", "www.cdnutc.me"
    };

    private static Api sInst;

    public static synchronized Api get(Context c) {
        if (sInst == null) sInst = new Api(c.getApplicationContext());
        return sInst;
    }

    private final Context app;
    private final SharedPreferences sp;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler ui = new Handler(Looper.getMainLooper());

    private String host;
    private String imgHost = "https://cdn-msp3.jmapiproxy1.cc";
    private String jwt;
    private String avs;

    private Api(Context c) {
        app = c;
        sp = c.getSharedPreferences("jmr", Context.MODE_PRIVATE);
        host = sp.getString("host", null);
        imgHost = sp.getString("img_host", imgHost);
        jwt = sp.getString("jwt", "");
        avs = sp.getString("avs", "");
    }

    // ---------------------------------------------------------------- 会话

    public boolean isLoggedIn() {
        return jwt != null && jwt.length() > 0;
    }

    public void setLogin(String jwttoken, String avsCookie) {
        jwt = jwttoken == null ? "" : jwttoken;
        avs = avsCookie == null ? "" : avsCookie;
        sp.edit().putString("jwt", jwt).putString("avs", avs).apply();
    }

    public void logout() {
        setLogin("", "");
    }

    /** 清掉缓存的主机，下次请求重新探测线路。 */
    public void resetHost() {
        host = null;
        sp.edit().remove("host").apply();
    }

    public String imgHost() {
        return imgHost;
    }

    // ---------------------------------------------------------------- 工具

    static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 解密后从字符串里抠出第一个完整 JSON 值。 */
    static String extractJson(String s) {
        int start = -1;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '{' || ch == '[') { start = i; break; }
        }
        if (start < 0) return null;
        int depth = 0;
        boolean inStr = false, esc = false;
        for (int i = start; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (ch == '\\') esc = true;
                else if (ch == '"') inStr = false;
                continue;
            }
            if (ch == '"') { inStr = true; continue; }
            if (ch == '{' || ch == '[') depth++;
            else if (ch == '}' || ch == ']') {
                depth--;
                if (depth == 0) return s.substring(start, i + 1);
            }
        }
        return null;
    }

    /** AES-ECB 解密，key 为 32 字符十六进制串的 UTF-8 字节。 */
    static String aesDecrypt(byte[] data, String keyHex) {
        try {
            SecretKeySpec k = new SecretKeySpec(keyHex.getBytes("UTF-8"), "AES");
            try {
                Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
                c.init(Cipher.DECRYPT_MODE, k);
                return new String(c.doFinal(data), "UTF-8");
            } catch (Exception padFail) {
                Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
                c.init(Cipher.DECRYPT_MODE, k);
                String s = new String(c.doFinal(data), "UTF-8");
                return extractJson(s) != null ? s : s;
            }
        } catch (Exception e) {
            Log.w("JmApi", "aes fail: " + e);
            return null;
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    static String buildQuery(String[] kv) {
        if (kv == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i + 1] == null) continue;
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(kv[i])).append('=').append(enc(kv[i + 1]));
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- 主机发现

    /** 同步探测可用主机，必须在后台线程调用。 */
    public synchronized String ensureHost() {
        if (host != null && host.length() > 0) return host;
        host = discover();
        if (host == null) host = FALLBACK_HOSTS[0];
        sp.edit().putString("host", host).apply();
        return host;
    }

    private String discover() {
        for (String u : NEWSVR) {
            try {
                byte[] raw = httpGetBytes(u, null);
                if (raw == null) continue;
                String b64 = new String(raw, "UTF-8").replaceAll("\\s", "");
                String key = md5("diosfjckwpqpdfjkvnqQjsik");
                String plain = aesDecrypt(Base64.decode(b64, Base64.DEFAULT), key);
                if (plain == null) continue;
                String json = extractJson(plain);
                if (json == null) continue;
                JSONObject o = new JSONObject(json);
                JSONArray srv = o.optJSONArray("Server");
                if (srv == null) srv = o.optJSONArray("Setting");
                if (srv != null && srv.length() > 0) {
                    // 中文路径名可能出现在 jm3_Server，优先用 Server 的第一项
                    return srv.getString(0);
                }
            } catch (Exception e) {
                Log.w("JmApi", "discover " + u + " -> " + e);
            }
        }
        return null;
    }

    /** 探测一轮并挑第一个真的能出数据的线路。 */
    public void warmUp(final Cb cb) {        run(() -> {
            String h = ensureHost();
            String err = null;
            for (String cand : allHosts(h)) {
                try {
                    Object r = exec("setting", new String[]{"lang", "TW"});
                    if (r instanceof JSONObject) {
                        JSONObject o = (JSONObject) r;
                        String ih = o.optString("img_host", "");
                        if (ih.startsWith("http")) {
                            imgHost = ih;
                            sp.edit().putString("img_host", ih).apply();
                        }
                        String b = o.optString("base_url", "");
                        if (b.startsWith("http")) {
                            String bh = b.replaceFirst("^https?://", "").replaceAll("/.*$", "");
                            if (bh.length() > 0 && !bh.equals(host)) {
                                host = bh;
                                sp.edit().putString("host", bh).apply();
                            }
                        }
                        cbDone(cb, o, null);
                        return;
                    }
                    err = "setting 返回异常";
                } catch (Exception e) {
                    err = e.getMessage();
                    host = null; // 换下一条
                    ensureHostFrom(cand);
                }
            }
            cbDone(cb, null, err == null ? "无法连接服务器" : err);
        });
    }

    private String[] allHosts(String first) {
        List<String> l = new ArrayList<>();
        if (first != null) l.add(first);
        for (String h : FALLBACK_HOSTS) if (!h.equals(first)) l.add(h);
        return l.toArray(new String[0]);
    }

    private void ensureHostFrom(String h) {
        host = h;
        sp.edit().putString("host", h).apply();
    }

    // ---------------------------------------------------------------- HTTP

    private void run(Runnable r) {
        pool.execute(r);
    }

    private void cbDone(final Cb cb, final Object val, final String err) {
        if (cb == null) return;
        ui.post(() -> cb.done(val, err));
    }

    byte[] httpGetBytes(String url, String[] headers) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setRequestProperty("User-Agent", "okhttp/4.12.0");
            if (headers != null) {
                for (int i = 0; i + 1 < headers.length; i += 2) {
                    if (headers[i + 1] != null) c.setRequestProperty(headers[i], headers[i + 1]);
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Exception e) {
            Log.w("JmApi", "GET " + url + " -> " + e);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** 发一次请求并返回解密后的 JSON（JSONObject / JSONArray）。 */
    private Object exec(String path, String[] params) throws Exception {
        return exec0(path, params, null);
    }

    /**
     * 带换线重试的请求。
     * <p>
     * 服务端偶尔会返回空响应或被截断的响应（表现为 JSON 报
     * “End of input at character 0 of”），此时换一条线路重来一次通常就好了。
     * 业务错误（401 未登录、403 等）不重试，直接抛给上层。
     */
    private Object execRetry(String path, String[] params) throws Exception {
        String first = ensureHost();
        String[] list = allHosts(first);
        Exception last = null;
        // 全线路都挂时不能把用户按在转圈上：给整轮一个总时限，
        // 超了就带着最后一条错误返回（上层显示原因，用户可以下拉重试）。
        long deadline = System.currentTimeMillis() + 20000L;
        for (String cand : list) {
            ensureHostFrom(cand);
            for (int attempt = 0; attempt < 2; attempt++) {
                if (System.currentTimeMillis() > deadline) {
                    ensureHostFrom(first);
                    throw last == null ? new Exception("连接服务器超时") : last;
                }
                try {
                    Object ok = exec0(path, params, null);
                    // 这条线路能出数据，就把它记成当前线路（相当于一次健康检查）
                    return ok;
                } catch (ApiException ae) {
                    throw ae;
                } catch (Exception e) {
                    last = e;
                    Log.w("JmApi", path + " @" + cand + " 第" + (attempt + 1) + "次失败: " + e);
                }
            }
        }
        // 全部线路都失败：把当前线路还原，别把一条坏线路长期留在偏好里
        ensureHostFrom(first);
        throw last == null ? new Exception("无法连接服务器") : last;
    }

    private Object exec0(String path, String[] params, String[] form) throws Exception {
        String h = ensureHost();
        String q = buildQuery(params);
        String url = "https://" + h + "/" + path + (q.length() > 0 ? "?" + q : "");

        long ts = System.currentTimeMillis() / 1000L;
        String tp = ts + "," + VER;
        String tok = md5(ts + APP_TOKEN);

        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", "okhttp/4.12.0");
        c.setRequestProperty("Tokenparam", tp);
        c.setRequestProperty("Token", tok);
        if (isLoggedIn()) c.setRequestProperty("Authorization", "Bearer " + jwt);
        if (avs != null && avs.length() > 0) c.setRequestProperty("Cookie", "AVS=" + avs);

        if (form != null) {
            String boundary = "----jmr" + System.currentTimeMillis();
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i + 1 < form.length; i += 2) {
                if (form[i + 1] == null) continue;
                sb.append("--").append(boundary).append("\r\n");
                sb.append("Content-Disposition: form-data; name=\"").append(form[i]).append("\"\r\n\r\n");
                sb.append(form[i + 1]).append("\r\n");
            }
            sb.append("--").append(boundary).append("--\r\n");
            OutputStream os = c.getOutputStream();
            os.write(sb.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
        }

        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
        }
        c.disconnect();

        String body = new String(bo.toByteArray(), "UTF-8");
        if (body.length() == 0) {
            // 服务端偶发空响应；抛出去让 execRetry 换线重试，
            // 否则上层只会看到 JSON 的 “End of input at character 0”。
            throw new Exception("服务器返回空响应（线路 " + h + "）");
        }
        JSONObject env;
        try {
            env = new JSONObject(body);
        } catch (Exception pe) {
            // 半截 JSON（连接被对端掐断）会报 "End of input at character N"，
            // 这对用户没有任何信息量，换成能看懂的说法并交给换线重试。
            throw new Exception("服务器响应不完整（收到 " + body.length() + " 字节）");
        }
        int ec = env.optInt("code", 0);
        if (ec != 200) {
            String msg = env.optString("errorMsg", "");
            if (msg == null || msg.length() == 0) msg = "请求失败(" + ec + ")";
            // 401 一律视为未登录
            throw new ApiException(msg, ec);
        }
        String data = env.optString("data", "");
        if (data == null || data.length() == 0) return new JSONObject();
        String plain = aesDecrypt(Base64.decode(data, Base64.DEFAULT), tok);
        if (plain == null) throw new Exception("解密失败");
        String json = extractJson(plain);
        if (json == null) return new JSONObject();
        try {
            if (json.startsWith("[")) return new JSONArray(json);
            return new JSONObject(json);
        } catch (Exception pe) {
            throw new Exception("返回数据解析失败（" + json.length() + " 字节）");
        }
    }

    public static class ApiException extends Exception {
        public final int code;
        ApiException(String m, int c) { super(m); code = c; }
    }

    // ---------------------------------------------------------------- 异步封装

    private void getAsync(final String path, final String[] params, final Cb cb) {
        run(() -> {
            try {
                // 所有读接口都走换线重试：单条线路偶发空/截断响应不该
                // 直接把「end of input」这种原始报错甩给用户。
                Object r = execRetry(path, params);
                cbDone(cb, r, null);
            } catch (Exception e) {
                cbDone(cb, null, e.getMessage());
            }
        });
    }

    private void postAsync(final String path, final String[] form, final Cb cb) {
        run(() -> {
            try {
                Object r = exec0(path, new String[]{"lang", "TW"}, form);
                cbDone(cb, r, null);
            } catch (Exception e) {
                cbDone(cb, null, e.getMessage());
            }
        });
    }

    // ---------------------------------------------------------------- 业务接口

    /** 首页推荐板块。 */
    public void promote(int page, Cb cb) {
        getAsync("promote", new String[]{"page", String.valueOf(page), "lang", "TW"}, cb);
    }

    public void latest(int page, Cb cb) {
        getAsync("latest", new String[]{"page", String.valueOf(page), "lang", "TW"}, cb);
    }

    public void randomRecommend(Cb cb) {
        getAsync("random_recommend", new String[]{"lang", "TW"}, cb);
    }

    public void categories(Cb cb) {
        getAsync("categories", new String[]{"lang", "TW"}, cb);
    }

    /**
     * 列表/筛选/排行。o 为空表示最新；mv 总排行、mv_m 月排行、mp_w 周排行、tf 最多爱心。
     */
    public void filter(int page, String o, String cid, String searchQuery, Cb cb) {
        List<String> p = new ArrayList<>();
        p.add("page"); p.add(String.valueOf(page));
        p.add("lang"); p.add("TW");
        if (o != null && o.length() > 0) { p.add("o"); p.add(o); }
        if (cid != null && cid.length() > 0) { p.add("c"); p.add(cid); }
        if (searchQuery != null && searchQuery.length() > 0) {
            p.add("search_query"); p.add(searchQuery);
        }
        getAsync("categories/filter", p.toArray(new String[0]), cb);
    }

    public void search(String q, int page, String type, Cb cb) {
        search(q, page, type, "", cb);
    }

    /** order 为排序 key：""=最新 / tf=最多爱心 / mv=总排行 / mv_m=月排行 / mp=图片最多 / old=最旧。 */
    public void search(String q, int page, String type, String order, Cb cb) {
        search(q, page, type, order, null, cb);
    }

    /**
     * 带分类过滤的搜索。cid 是 JM 分类的 slug（如 doujin/single/hanman），
     * 传 null 或空串表示不限分类。实测 search 支持 c 参数与 o 参数同时生效。
     */
    public void search(String q, int page, String type, String order, String cid, Cb cb) {
        List<String> p = new ArrayList<>();
        p.add("search_query"); p.add(q);
        p.add("page"); p.add(String.valueOf(page));
        p.add("lang"); p.add("TW");
        if (type != null && type.length() > 0) { p.add("search_type"); p.add(type); }
        if (order != null && order.length() > 0) { p.add("o"); p.add(order); }
        if (cid != null && cid.length() > 0) { p.add("c"); p.add(cid); }
        getAsync("search", p.toArray(new String[0]), cb);
    }

    public void album(String aid, Cb cb) {
        getAsync("album", new String[]{"id", aid, "lang", "TW"}, cb);
    }

    public void chapter(String aid, Cb cb) {
        getAsync("chapter", new String[]{"id", aid, "lang", "TW"}, cb);
    }

    public void comicRead(String aid, Cb cb) {
        getAsync("comic_read", new String[]{"id", aid, "lang", "TW"}, cb);
    }

    /** 同步版，供下载线程用。 */
    public Object comicReadSync(String aid) throws Exception {
        return execRetry("comic_read", new String[]{"id", aid, "lang", "TW"});
    }

    /** 只取一个分卷（不展开 series），供「按卷阅读」用。 */
    public JSONObject readChunkSync(String id) throws Exception {
        JSONArray all = new JSONArray();
        Object v = execRetry("comic_read", new String[]{"id", id, "lang", "TW"});
        int scrambleId = 0;
        if (v instanceof JSONObject) {
            JSONObject jo = (JSONObject) v;
            scrambleId = jo.optInt("scramble_id", 0);
            JSONArray imgs = jo.optJSONArray("images");
            if (imgs != null) {
                for (int i = 0; i < imgs.length(); i++) {
                    Object it = imgs.opt(i);
                    String u = null;
                    if (it instanceof JSONObject) u = ((JSONObject) it).optString("image", "");
                    else if (it instanceof String) u = (String) it;
                    if (u == null || u.length() == 0) continue;
                    String pid = photoId(u);
                    JSONObject e = new JSONObject();
                    e.put("image", u);
                    e.put("pid", pid.length() > 0 ? pid : id);
                    all.put(e);
                }
            }
        }
        JSONObject out = new JSONObject();
        out.put("images", all);
        out.put("scramble_id", scrambleId);
        return out;
    }

    /** 一本漫画的所有分卷 id（无 series 时返回只含 aid 的单元素列表）。 */
    public List<String> seriesIdsSync(String aid) throws Exception {
        List<String> ids = new ArrayList<>();
        Object v = execRetry("chapter", new String[]{"id", aid, "lang", "TW"});
        if (v instanceof JSONObject) {
            JSONArray s = ((JSONObject) v).optJSONArray("series");
            if (s != null) {
                for (int i = 0; i < s.length(); i++) {
                    JSONObject o = s.optJSONObject(i);
                    String id = o == null ? "" : o.optString("id", "");
                    if (id.length() > 0 && !ids.contains(id)) ids.add(id);
                }
            }
        }
        if (ids.isEmpty()) ids.add(aid);
        return ids;
    }

    /**
     * 拉取一本漫画的全部图片（把所有分卷按顺序拼起来）。
     *
     * 服务端的 comic_read 一次只给一个分卷（series 段），长本的第 2 段之后
     * 要拿 chapter 里的 series 列表逐个取。返回 {"images":[{image,pid}...],
     * "scramble_id":n}，pid 是该图所属 id，用于算打乱条数。
     */
    public JSONObject readAllSync(String aid) throws Exception {
        JSONArray all = new JSONArray();
        int scrambleId = 0;
        List<String> ids = seriesIdsSync(aid);
        String lastErr = null;
        for (String id : ids) {
            Object v;
            try {
                v = execRetry("comic_read", new String[]{"id", id, "lang", "TW"});
            } catch (Exception we) {
                // 单卷失败先跳过（长本里某卷被下架很常见），但要把原因留下来：
                // 如果所有卷都失败，上层看到的应该是真实原因而不是「没有图片」。
                lastErr = we.getMessage();
                continue;
            }
            if (!(v instanceof JSONObject)) continue;
            JSONObject jo = (JSONObject) v;
            if (scrambleId == 0) scrambleId = jo.optInt("scramble_id", 0);
            JSONArray imgs = jo.optJSONArray("images");
            if (imgs == null) continue;
            for (int i = 0; i < imgs.length(); i++) {
                Object it = imgs.opt(i);
                String u = null;
                if (it instanceof JSONObject) u = ((JSONObject) it).optString("image", "");
                else if (it instanceof String) u = (String) it;
                if (u == null || u.length() == 0) continue;
                String pid = photoId(u);
                JSONObject e = new JSONObject();
                e.put("image", u);
                e.put("pid", pid.length() > 0 ? pid : id);
                all.put(e);
            }
        }
        if (all.length() == 0 && lastErr != null) {
            throw new Exception("拿不到这本的图片：" + lastErr);
        }
        JSONObject out = new JSONObject();
        out.put("images", all);
        out.put("scramble_id", scrambleId);
        return out;
    }

    public void hotTags(Cb cb) {
        getAsync("hot_tags", new String[]{"lang", "TW"}, cb);
    }

    public void week(Cb cb) {
        getAsync("week", new String[]{"lang", "TW"}, cb);
    }

    public void weekFilter(String id, String type, int page, Cb cb) {
        getAsync("week/filter", new String[]{
                "id", id == null ? "" : id,
                "type", (type == null || type.length() == 0) ? "all" : type,
                "page", String.valueOf(page), "lang", "TW"}, cb);
    }

    public void forum(int page, Cb cb) {
        getAsync("forum", new String[]{"page", String.valueOf(page), "lang", "TW"}, cb);
    }

    /**
     * 漫画详情页的评论走的是论坛接口（forum + aid），不是 comment。
     * comment 接口只用于「发表评论」，读评论一律 401。
     */
    public void comments(String aid, int page, Cb cb) {
        getAsync("forum", new String[]{"mode", "all", "page", String.valueOf(page),
                "aid", aid, "lang", "TW"}, cb);
    }

    public void sendComment(String aid, String text, Cb cb) {
        postAsync("comment", new String[]{"aid", aid, "comment", text, "lang", "TW"}, cb);
    }

    public void favoriteList(int page, Cb cb) {
        getAsync("favorite", new String[]{"page", String.valueOf(page), "lang", "TW"}, cb);
    }

    public void favoriteFolders(Cb cb) {
        getAsync("favorite_folder", new String[]{"lang", "TW"}, cb);
    }

    public void addFavorite(String aid, Cb cb) {
        postAsync("favorite", new String[]{"aid", aid}, cb);
    }

    public void trackingList(Cb cb) {
        getAsync("album_tracking", new String[]{"lang", "TW"}, cb);
    }

    public void track(String aid, Cb cb) {
        postAsync("album_sertracking", new String[]{"aid", aid}, cb);
    }

    public void like(String aid, Cb cb) {
        postAsync("like", new String[]{"aid", aid}, cb);
    }

    public void history(int page, Cb cb) {
        getAsync("watch_list", new String[]{"page", String.valueOf(page), "lang", "TW"}, cb);
    }

    public void login(String user, String pass, Cb cb) {
        postAsync("login", new String[]{
                "username", user, "password", pass, "lang", "TW"}, cb);
    }

    // ---------------------------------------------------------------- 图片

    /** 封面地址：{img_host}/media/albums/{id}.jpg */
    public String coverUrl(String aid, String addtime) {
        String u = imgHost + "/media/albums/" + aid + ".jpg";
        if (addtime != null && addtime.length() > 0) u += "?v=" + addtime;
        return u;
    }

    /**
     * 图片打乱还原：服务端把一张图切成 n 条竖条并打乱顺序，n 由
     * md5(aid + 文件名主干) 末位字符决定。
     */
    public static int scrambleStrips(String aid, String fileName) {
        String h = md5(aid + fileName);
        if (h.length() == 0) return 0;
        int r = h.charAt(h.length() - 1);
        int pv;
        try {
            pv = Integer.parseInt(aid);
        } catch (Exception e) {
            return 0;
        }
        if (pv >= 268850 && pv <= 421925) r %= 10;
        else if (pv >= 421926) r %= 8;
        // 注意：aid < 268850 时 r 是字符码（48..57 / 97..102），不取模，
        // switch 落空即为 10 条 —— 与原客户端 JS 的 default 分支一致。
        switch (r) {
            case 0: return 2;
            case 1: return 4;
            case 2: return 6;
            case 3: return 8;
            case 4: return 10;
            case 5: return 12;
            case 6: return 14;
            case 7: return 16;
            case 8: return 18;
            case 9: return 20;
            default: return 10;
        }
    }

    /**
     * 从图片 URL 取「图片所属 id」：/media/photos/&lt;id&gt;/xxxxx.webp 里的 id。
     *
     * 注意：这通常等于 album 的 aid，但**多卷作品的每一卷各有自己的 id**，
     * 而打乱条数 n 与是否还原都以这个 id 为准（原客户端 JS 也是拿它去算）。
     * 用 album id 去算别的卷，条数会算错，表现就是图片上下半截错位。
     */
    public static String photoId(String url) {
        if (url == null) return "";
        int k = url.indexOf("/photos/");
        if (k < 0) return "";
        int s = k + 8;
        int e = url.indexOf('/', s);
        if (e < 0) return "";
        return url.substring(s, e);
    }

    /**
     * 该页是否需要还原。
     *
     * scrambleId<=0 时一律不还原：老下载的 info.json 可能没写这一项（读到 0），
     * 而 0 会让「aid >= scrambleId」恒为真，于是把本来没打乱的图切成条带重排，
     * 页面上就是一页被分成几段、顺序错乱。没有可信的 scramble_id 时必须原样显示。
     */
    public static boolean needsUnscramble(String aid, int scrambleId) {
        if (scrambleId <= 0) return false;
        try {
            return Integer.parseInt(aid) >= scrambleId;
        } catch (Exception e) {
            return false;
        }
    }
}
