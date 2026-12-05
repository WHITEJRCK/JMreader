package com.jmreader.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.Scroller;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 阅读视图，三种翻页方式：
 * 1. MODE_VERTICAL 纵向连续滚动（默认，上下滑）；
 * 2. MODE_LTR 横向单页，向左划看下一页；
 * 3. MODE_RTL 横向单页，向右划看下一页（日漫习惯）。
 *
 * 横向模式照 EhViewer 的手感：按住拖动时两页跟着手指一起走（不松手就能看到
 * 相邻页），松手后按「落点 + 甩动速度」决定翻页还是回弹，并用一段短动画滑到位，
 * 绝不瞬间跳页。横竖两种模式都支持双指缩放（连续，最多 3 倍），
 * 双击可在 1x / 2x 之间切换（已放大时双击还原为原始大小）。
 */
public class ReaderView extends View {

    public interface Listener {
        /** 单击内容区。 */
        void onTap();

        /** 当前可见的页发生变化。 */
        void onPageChanged(int page, int total);

        /** 已滑到最后一页。 */
        void onReachEnd();
    }

    /** 上下连续滑动。 */
    public static final int MODE_VERTICAL = 0;
    /** 横向翻页，向左划 = 下一页。 */
    public static final int MODE_LTR = 1;
    /** 横向翻页，向右划 = 下一页。 */
    public static final int MODE_RTL = 2;

    /** 适应屏幕（整页可见）。 */
    public static final int FIT_SCREEN = 0;
    /** 适应宽度。 */
    public static final int FIT_WIDTH = 1;
    /** 适应高度。 */
    public static final int FIT_HEIGHT = 2;

    private final List<String> urls = new ArrayList<>();
    private final List<String> pids = new ArrayList<>();
    private final Map<Integer, Bitmap> pages = new HashMap<>();
    private final Map<Integer, Float> ratios = new HashMap<>();
    /** 每页已经重试过几次：失败一次就永远黑屏是不行的。 */
    private final Map<Integer, Integer> retries = new HashMap<>();

    private float zoom = 1f;
    private float panX = 0;
    private float panY = 0;
    private float scrollY = 0;

    private int mode = MODE_VERTICAL;
    private int fitMode = FIT_SCREEN;
    private int hPage = 0;
    private float dragX = 0;
    private float downX, downY;
    private float lastX;
    private float lastY;
    private long downTime;
    private boolean dragging;
    private boolean pendingLoad;
    private boolean pinched;
    private float edgeDragX;
    private boolean edgeForward;
    /** 放大状态下已进入「翻页拖动」：缩放保持不降，dragX 跟手拖出邻页。 */
    private boolean zoomPaging;
    /** 进入放大翻页时，手指的 x 与已折进 dragX 的 pan 基准（消除进入时的跳变）。 */
    private float flipStartX;
    private float flipBaseDrag;
    private long lastDoubleTap;
    private VelocityTracker vt;
    /** 双指捏合过程中上一次的焦点坐标：用它算「焦点移动」来驱动视角平移（相册式）。 */
    private float lastFocusX;
    private float lastFocusY;

    // 松手后的吸附动画：dragX 从 animFrom 补间到 animTo，结束时把页面提交为 animTarget。
    private boolean animating;
    private float animFrom, animTo;
    private int animTarget = -1;
    private long animStart;
    private static final int ANIM_MS = 200;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint placePaint = new Paint();
    private final Paint dotPaint = new Paint();
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();

    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tapLater;

    private final Scroller scroller;
    private final GestureDetector gestures;
    private final ScaleGestureDetector scaler;
    private final Img img;

    private String aid = "";
    private int strips;
    private int total;
    private Listener listener;
    private int currentPage = -1;
    private boolean firedEnd;

    /** 译文层：第 i 页 → 该页所有「原文框 + 译文」。按需由 ReaderActivity 填进来。 */
    private final Map<Integer, List<Trans.Item>> trans = new HashMap<>();
    private int transMode = Trans.MODE_OVERLAY;
    private float transScale = 1f;
    /** 译文竖排（日漫气泡多为竖排，竖排更省地方也更贴形状）。 */
    private boolean transVert = true;
    /** 译文文字颜色、白色底板的不透明度（0..255）。 */
    private int transTextColor = 0xFF111111;
    private int transBgAlpha = 242;
    private final Paint tBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tRect = new RectF();
    private final RectF tTextRect = new RectF();
    private final List<String> tLines = new ArrayList<>();
    private final List<String> tCols = new ArrayList<>();

    private static final int GAP_DP = 3;
    /** 双指缩放的上限：最多放大到 3 倍。 */
    private static final float MAX_ZOOM = 3f;

    public ReaderView(Context c) {
        super(c);
        img = Img.get(c);
        scroller = new Scroller(c);
        tapLater = () -> {
            if (listener != null) listener.onTap();
        };
        bgPaint.setColor(Color.BLACK);
        placePaint.setColor(0xFF141414);
        dotPaint.setColor(0xFF2C2C2C);
        setBackgroundColor(Color.BLACK);
        setFocusable(true);

        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                if (!scroller.isFinished()) scroller.abortAnimation();
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!horizontal() && listener != null) listener.onTap();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                // 双击放大/还原：缩放藏在双指手势里不好发现，补一条更直观的入口。
                // 双击的第一下会先被当成单击排队，这里撤回，否则会顺手把工具条切掉。
                ui.removeCallbacks(tapLater);
                lastDoubleTap = System.currentTimeMillis();
                toggleZoom(e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (horizontal()) return false;
                if (zoom > 1.02f) return false;
                scroller.fling(0, (int) scrollY, 0, (int) -vy,
                        0, 0, 0, Math.max(0, contentHeight() - getHeight()));
                invalidate();
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (horizontal()) return false;
                if (scaler.isInProgress()) return false;
                scrollY += dy;
                if (zoom > 1.02f) panX += dx;
                clampScroll();
                invalidate();
                return true;
            }
        });
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                pinched = true;
                edgeDragX = 0;
                // 双指缩放一旦开始，就终止任何翻页拖动状态：不要带着残留的 dragX 把
                // 上一页/下一页也画出来，更别让它们在缩放途中被一起放大挤进来。
                dragX = 0;
                zoomPaging = false;
                // 记住捏合起点，供 onScale 里算「焦点位移」驱动视角平移（相册式缩放）。
                lastFocusX = d.getFocusX();
                lastFocusY = d.getFocusY();
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                // 捏合结束：把单指平移的基准重置到当前焦点。若仍用捏合开始前
                // 遗留的 lastX/lastY，接下来的第一下单指拖动会按那个陈旧差值
                // 平移画面 —— 就是「放大滑动后自动闪移一下」的根因。
                // pinched 先保持 true，等下一次真正的手指落下/移动再清掉，
                // 这样「捏合 → 松手」那一记 ACTION_UP 不会被误判成翻页。
                lastX = d.getFocusX();
                lastY = d.getFocusY();
                edgeDragX = 0;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float old = zoom;
                // 关键：getScaleFactor() 返回的是「相对上一次回调」的增量，不是相对
                // 手势开始的累计值。用 startZoom * factor 会在每次回调时回到起点，
                // 捏合时 zoom 始终在 1 附近上下抖 —— 就是「只放大一点就闪回去」的
                // 真正根因。正确做法是逐次乘上增量：zoom *= factor。
                zoom *= d.getScaleFactor();
                zoom = Math.max(1f, Math.min(MAX_ZOOM, zoom));
                if (horizontal()) {
                    // 相册式「跟随手指」缩放：双指焦点往哪里移，画面就往哪里移。
                    // 焦点位移驱动 panX/panY，让被捏的那块区域始终留在手指下方；
                    // 再叠加「以焦点为锚」的缩放，放大才真正发生在手指触碰处，
                    // 而不是永远从屏幕中心出发。
                    float fdx = d.getFocusX() - lastFocusX;
                    float fdy = d.getFocusY() - lastFocusY;
                    lastFocusX = d.getFocusX();
                    lastFocusY = d.getFocusY();
                    panX += fdx;
                    panY += fdy;

                    // 以焦点为锚：画面按缩放增量把「焦点相对中心」的距离放大，
                    // 保持焦点下方内容稳定，效果即「从手指处放大」。
                    float k = zoom / (old <= 0 ? 1f : old);
                    float cx = getWidth() / 2f;
                    float cy = getHeight() / 2f;
                    panX = panX * k + (cx - d.getFocusX()) * (k - 1f);
                    panY = panY * k + (cy - d.getFocusY()) * (k - 1f);
                    clampPanX();
                    invalidate();
                    return true;
                }
                if (total > 0 && getWidth() > 0) {
                    float k = zoom / (old <= 0 ? 1f : old);
                    // 以双指焦点为锚：缩放前后保持焦点下方的内容位置稳定，画面才会真正
                    // 「跟着手指」放大，而不是从页面顶部出发、看着像没放大。
                    float focusY = d.getFocusY();
                    scrollY = scrollY * k + focusY * (k - 1f);
                    clampScroll();
                }
                invalidate();
                return true;
            }
        });
        scaler.setQuickScaleEnabled(false);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    // ---------------------------------------------------------------- 译文层

    /** 设置译文呈现方式（Trans.MODE_*）和字号倍数。 */
    public void setTransStyle(int mode, float scale) {
        transMode = mode;
        transScale = scale <= 0f ? 1f : scale;
        invalidate();
    }

    /** 竖排开关、文字颜色、白色底板透明度。 */
    public void setTransLook(boolean vertical, int textColor, int bgAlpha) {
        transVert = vertical;
        transTextColor = textColor;
        transBgAlpha = Math.max(0, Math.min(255, bgAlpha));
        invalidate();
    }

    /** 塞进一页的译文；items 为空表示这页没文字/没翻译出来。 */
    public void setTrans(int page, List<Trans.Item> items) {
        if (items == null || items.isEmpty()) trans.remove(page);
        else trans.put(page, items);
        invalidate();
    }

    /** 清掉某页译文（重译前先清，避免旧框重叠）。 */
    public void clearTrans(int page) {
        trans.remove(page);
        invalidate();
    }

    public boolean hasTrans(int page) {
        return trans.containsKey(page);
    }

    /** 该页有没有文字，供上层判断要不要发起翻译。 */
    public Bitmap pageBitmap(int page) {
        return pages.get(page);
    }

    public float zoomLevel() {
        return zoom;
    }

    public boolean horizontal() {
        return mode == MODE_LTR || mode == MODE_RTL;
    }

    public int mode() {
        return mode;
    }

    public int fitMode() {
        return fitMode;
    }

    public void setFitMode(int m) {
        fitMode = m;
        invalidate();
    }

    /** 双击在 1x / 2x 之间切换（以点击点为锚点）。 */
    /** 双击/菜单共用的放大-还原切换。 */
    public void toggleZoom(float x, float y) {
        float old = zoom;
        // 双击：已放大就还原到 1x，否则放大到 2x（与双指捏合的连续 1x..3x 不同，
        // 双击给一个固定档位，作为「双击恢复原始」与快速放大两用）。
        zoom = old > 1.02f ? 1f : 2f;
        if (zoom <= 1.02f) {
            zoom = 1f;
            panX = 0;
            panY = 0;
            if (horizontal()) invalidate();
            else {
                clampScroll();
                invalidate();
            }
            return;
        }
        if (horizontal()) {
            // 放大时把双击位置大致拉到屏幕中间：点右边的角色就看右边
            float cx = getWidth() / 2f;
            panX = -(x - cx) * (zoom - 1f) * 0.8f;
            panY = 0;
            clampPanX();
            invalidate();
            return;
        }
        float k = zoom / (old <= 0 ? 1f : old);
        scrollY = (scrollY + y) * k - y;
        panX = 0;
        clampScroll();
        invalidate();
    }

    /** 切换翻页方式，保持当前页。 */
    public void setMode(int m) {
        if (m == mode) return;
        int keep = currentPage();
        mode = m;
        zoom = 1f;
        panX = 0;
        panY = 0;
        dragX = 0;
        animating = false;
        if (horizontal()) {
            hPage = Math.max(0, Math.min(Math.max(0, total - 1), keep));
        } else {
            scrollY = topOf(keep);
        }
        currentPage = -1;
        clampScroll();
        loadAround(keep);
        invalidate();
        if (listener != null && total > 0) listener.onPageChanged(keep, total);
    }

    public void fitZoom() {
        zoom = 1f;
        panX = 0;
        panY = 0;
        clampScroll();
        invalidate();
    }

    /** 设置页面数据。stripsIn 为服务端给出的 scramble_id。 */
    public void setPages(String aid, int stripsIn, JSONArray images) {
        this.aid = aid == null ? "" : aid;
        this.strips = stripsIn;
        urls.clear();
        pids.clear();
        pages.clear();
        ratios.clear();
        retries.clear();
        currentPage = -1;
        firedEnd = false;
        if (images != null) {
            for (int i = 0; i < images.length(); i++) {
                Object it = images.opt(i);
                String u = null;
                String pid = null;
                if (it instanceof JSONObject) {
                    u = ((JSONObject) it).optString("image", "");
                    pid = ((JSONObject) it).optString("pid", "");
                } else if (it instanceof String) {
                    u = (String) it;
                }
                if (u != null && u.length() > 0) {
                    urls.add(u);
                    if (pid == null || pid.length() == 0) pid = Api.photoId(u);
                    pids.add(pid == null ? "" : pid);
                }
            }
        }
        total = urls.size();
        scrollY = 0;
        panX = 0;
        panY = 0;
        hPage = 0;
        dragX = 0;
        animating = false;
        invalidate();
        if (total > 0) {
            loadAround(0);
            if (listener != null) listener.onPageChanged(0, total);
        }
    }

    public int total() {
        return total;
    }

    public int currentPage() {
        if (horizontal()) return Math.max(0, Math.min(Math.max(0, total - 1), hPage));
        return Math.max(0, pageAtTop());
    }

    /** 下一页；已经是最后一页返回 false。 */
    public boolean nextPage() {
        return goPage(1);
    }

    /** 上一页；已经是第一页返回 false。 */
    public boolean prevPage() {
        return goPage(-1);
    }

    private boolean goPage(int d) {
        if (total == 0) return false;
        // 快速连续翻页时，上一段吸附动画可能还没提交目标页。这里先把未提交的目标
        // 页坐实，否则 currentPage() 一直返回旧页，每次都被算成「翻到同一页」，
        // 表现为快速左右翻时划不动、反复显示同一张。
        if (animating && animTarget >= 0) {
            hPage = Math.max(0, Math.min(total - 1, animTarget));
            animTarget = -1;
        }
        animating = false;
        dragX = 0;
        int np = currentPage() + d;
        if (np < 0) return false;
        if (np > total - 1) {
            if (listener != null) listener.onReachEnd();
            return false;
        }
        if (horizontal()) {
            // 横向也走一段短动画，避免「啪」地一下跳过去像闪屏
            int w = Math.max(1, getWidth());
            boolean toLeft = (mode == MODE_LTR) == (d > 0);
            settle(toLeft ? -w : w, np);
            return true;
        }
        scrollToPage(np);
        return true;
    }

    // ---------------------------------------------------------------- 布局

    private int gap() {
        return Ui.dp(getContext(), GAP_DP);
    }

    private int pageWidth() {
        return Math.max(1, (int) (getWidth() * zoom));
    }

    /** 取图的目标宽度：都要乘上当前缩放，放大后才不至于糊成一片马赛克。 */
    private int loadWidth() {
        int w = horizontal() ? (int) (getWidth() * zoom) : pageWidth();
        return w <= 1 ? 0 : w;
    }

    private float ratioOf(int i) {
        Float r = ratios.get(i);
        if (r != null && r > 0.05f) return r;
        Bitmap b = pages.get(i);
        if (b != null && b.getWidth() > 0) {
            float rr = (float) b.getHeight() / b.getWidth();
            ratios.put(i, rr);
            return rr;
        }
        return 1.4f;
    }

    private int heightOf(int i) {
        return (int) (pageWidth() * ratioOf(i));
    }

    private int topOf(int i) {
        if (i <= 0) return 0;
        // 未加载页用默认比例，避免测量抖动
        int y = 0;
        for (int k = 0; k < i; k++) y += heightOf(k) + gap();
        return y;
    }

    private int contentHeight() {
        return topOf(total) + (total > 0 ? Ui.dp(getContext(), 24) : 0);
    }

    private int pageAtTop() {
        if (total == 0 || getWidth() == 0) return 0;
        int y = (int) scrollY;
        for (int i = 0; i < total; i++) {
            if (y < topOf(i + 1)) return i;
        }
        return total - 1;
    }

    private void clampScroll() {
        int max = Math.max(0, contentHeight() - getHeight());
        if (scrollY < 0) scrollY = 0;
        if (scrollY > max) scrollY = max;
        if (zoom <= 1.02f) {
            panX = 0;
        } else {
            float maxPan = Math.max(0, pageWidth() - getWidth()) / 2f;
            if (panX < -maxPan) panX = -maxPan;
            if (panX > maxPan) panX = maxPan;
        }
    }

    /** 横向模式下当前页放大后的可平移范围（横向 + 纵向两个方向）。 */
    private void clampPanX() {
        if (zoom <= 1.02f) {
            // 接近 1x 时没有可平移空间，但绝不把 zoom 本身改回 1（否则捏合中途
            // 又被压回去）。只清 panX/panY 即可。
            panX = 0;
            panY = 0;
            return;
        }
        float[] b = panBounds();
        if (b == null) return;
        float maxX = b[0], maxY = b[1];
        if (panX < -maxX) panX = -maxX;
        if (panX > maxX) panX = maxX;
        if (panY < -maxY) panY = -maxY;
        if (panY > maxY) panY = maxY;
    }

    /** 当前放大页的平移边界 {maxX, maxY}；图未就绪时返回 null。 */
    private float[] panBounds() {
        Bitmap bm = pages.get(hPage);
        if (bm == null) return null;
        fitRect(bm.getWidth(), bm.getHeight(), dstRect);
        float scaledW = dstRect.width() * zoom;
        float scaledH = dstRect.height() * zoom;
        float maxX = Math.max(0, (scaledW - getWidth()) / 2f);
        float maxY = Math.max(0, (scaledH - getHeight()) / 2f);
        return new float[]{maxX, maxY};
    }

    public void scrollToPage(int p) {
        if (total == 0) return;
        p = Math.max(0, Math.min(total - 1, p));
        if (horizontal()) {
            animating = false;
            dragX = 0;
            panX = 0;
            panY = 0;
            edgeDragX = 0;
            zoomPaging = false;
            hPage = p;
            loadAround(p);
            invalidate();
            if (listener != null) listener.onPageChanged(p, total);
            return;
        }
        scrollY = topOf(p);
        clampScroll();
        loadAround(p);
        invalidate();
    }

    // ---------------------------------------------------------------- 加载

    private void loadAround(int p) {
        for (int i = Math.max(0, p - 1); i <= Math.min(total - 1, p + 3); i++) {
            loadOne(i);
        }
        prune(p);
    }

    /**
     * 丢掉离当前页太远的位图。
     * <p>
     * 整本可能有七八百页，全留在 pages 里很快就会把堆撑爆；一旦分配失败，
     * 解码回来的就是 null，屏幕上那片就是纯色/黑块 —— 也就是「翻着翻着
     * 某几页变空白、过一会又恢复」。这里只从 map 里摘掉引用、不 recycle，
     * 因为这些位图同时被 Img 的 LruCache 持有，回收掉会让缓存里留下坏图。
     */
    private void prune(int keep) {
        if (pages.size() <= 12) return;
        java.util.Iterator<Integer> it = pages.keySet().iterator();
        while (it.hasNext()) {
            int i = it.next();
            if (Math.abs(i - keep) > 8) it.remove();
        }
    }

    private void loadOne(final int i) {
        if (i < 0 || i >= total) return;
        final int want = loadWidth();
        Bitmap have = pages.get(i);
        if (have != null) {
            // 放大后原来按屏宽解码的位图会被拉伸变糊；差得多就按新宽度重取一张。
            if (want <= 0 || have.getWidth() * 10 >= want * 7) return;
        }
        // 视图还没测量出宽度时不能取图：此时宽度为 0，会按 1px 目标解码，
        // 得到一张近乎纯色的位图并被当成正片缓存下来 —— 页面上就是「前几页
        // 一片纯色，稍后又自己恢复」。等 onSizeChanged 再补。
        if (getWidth() <= 0) {
            pendingLoad = true;
            return;
        }
        final String url = urls.get(i);
        // 条数 n 与是否需要还原都按「这张图自己所属的 id」算：多卷作品的
        // 每一卷 photo id 不同，用 album id 会算错条数（图片上下错位）。
        final String pid = pidOf(i);
        final int n = Api.scrambleStrips(pid.length() > 0 ? pid : aid, fileNameOf(url));
        final boolean need = Api.needsUnscramble(pid.length() > 0 ? pid : aid, strips) && n > 1;
        img.load(url, want, need ? n : 0, new Img.Cb() {
            @Override
            public void ok(Bitmap bm) {
                pages.put(i, bm);
                if (bm.getWidth() > 0) {
                    ratios.put(i, (float) bm.getHeight() / bm.getWidth());
                }
                invalidate();
            }

            @Override
            public void fail(String e) {
                // 失败一次就再也不加载的话，那一页会一直是空白占位块，
                // 只有滑走再滑回来才「有时恢复」——就是用户看到的现象。
                Integer n = retries.get(i);
                int k = n == null ? 0 : n;
                if (k >= 3) return;
                retries.put(i, k + 1);
                ui.postDelayed(() -> {
                    if (i >= 0 && i < total && !pages.containsKey(i)) loadOne(i);
                }, 400L * (k + 1));
            }
        });
    }

    /** 第 i 张图所属的 photo id（多卷时每卷不同）；取不到则回退到 aid。 */
    private String pidOf(int i) {
        if (i >= 0 && i < pids.size()) {
            String p = pids.get(i);
            if (p != null && p.length() > 0) return p;
        }
        return aid;
    }

    /** 从图片 URL 取文件名主干，如 00001。 */
    static String fileNameOf(String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        String path = q >= 0 ? url.substring(0, q) : url;
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // ---------------------------------------------------------------- 绘制

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        clampScroll();
        if (pendingLoad && total > 0) {
            pendingLoad = false;
            loadAround(currentPage());
        }
    }

    @Override
    protected void onDraw(Canvas cv) {
        cv.drawRect(0, 0, getWidth(), getHeight(), bgPaint);

        if (!scroller.isFinished() && scroller.computeScrollOffset()) {
            scrollY = scroller.getCurrY();
            clampScroll();
            postInvalidateOnAnimation();
        }

        if (total == 0) return;

        if (horizontal()) {
            stepAnimation();
            drawHorizontal(cv);
            // 横向模式的页码变化由 goPage/scrollToPage/动画结束主动回调，这里只补加载
            drawTransPanel(cv);
            return;
        }
        drawVertical(cv);

        int p = pageAtTop();
        if (p != currentPage) {
            currentPage = p;
            if (listener != null) listener.onPageChanged(p, total);
            loadAround(p);
        }
        drawTransPanel(cv);
    }

    /** 列表模式：整页译文贴在屏幕底部（半透明底板 + 折行）。 */
    private void drawTransPanel(Canvas cv) {
        if (transMode != Trans.MODE_LIST || total == 0) return;
        int page = currentPage();
        List<Trans.Item> items = trans.get(page);
        if (items == null || items.isEmpty()) return;

        float pad = Ui.dp(getContext(), 12);
        float w = getWidth() - pad * 2;
        float size = Math.max(Ui.dp(getContext(), 11), getWidth() * 0.03f * transScale);
        tText.setTextSize(size);
        tText.setColor(transTextColor);
        Paint.FontMetrics fm = tText.getFontMetrics();
        float lineH = fm.descent - fm.ascent;

        // 先量高度，再决定底板从哪儿起
        tLines.clear();
        int rows = 0;
        List<List<String>> blocks = new ArrayList<>();
        for (int k = 0; k < items.size(); k++) {
            String s = items.get(k).dst;
            if (s == null || s.length() == 0) continue;
            wrap(s, w - pad * 2);
            blocks.add(new ArrayList<>(tLines));
            rows += tLines.size() + 1;
        }
        if (rows == 0) return;
        float boxH = rows * lineH + pad * 2;
        float top = getHeight() - boxH - Ui.dp(getContext(), 16);
        if (top < getHeight() * 0.35f) top = getHeight() * 0.35f;

        // 列表底板：跟着用户设的透明度走，但至少留一点底，否则整块文字漂在画面上没法读
        int bgA = Math.max(120, transBgAlpha);
        tBg.setColor((bgA << 24) | 0x00FFFFFF);
        tRect.set(pad * 0.6f, top, getWidth() - pad * 0.6f, getHeight() - Ui.dp(getContext(), 10));
        cv.drawRoundRect(tRect, Ui.dp(getContext(), 10), Ui.dp(getContext(), 10), tBg);

        float y = top + pad - fm.ascent;
        tText.setColor(inkOnLight());
        for (int k = 0; k < blocks.size(); k++) {
            for (String ln : blocks.get(k)) {
                cv.drawText(ln, pad, y, tText);
                y += lineH;
            }
            y += lineH * 0.35f;
        }
    }

    /** 白底上的字：用户选了白/浅色字时自动翻成深色，否则一片白看不清。 */
    private int inkOnLight() {
        int lum = ((transTextColor >> 16 & 0xFF) * 299
                + (transTextColor >> 8 & 0xFF) * 587
                + (transTextColor & 0xFF) * 114) / 1000;
        return lum > 170 ? 0xFF111111 : transTextColor;
    }

    /** 推进松手后的吸附动画。 */
    private void stepAnimation() {
        if (!animating) return;
        float t = animStart == 0 ? 1f
                : Math.min(1f, (System.currentTimeMillis() - animStart) / (float) ANIM_MS);
        float e = 1f - (1f - t) * (1f - t);
        dragX = animFrom + (animTo - animFrom) * e;
        if (t >= 1f) {
            animating = false;
            dragX = 0;
            if (animTarget >= 0) {
                hPage = animTarget;
                animTarget = -1;
                loadAround(hPage);
                if (listener != null) listener.onPageChanged(hPage, total);
            }
        }
        postInvalidateOnAnimation();
    }

    /** 启动一段吸附动画；target<0 表示只回弹不换页。 */
    private void settle(float to, int target) {
        animFrom = dragX;
        animTo = to;
        animTarget = target;
        animStart = System.currentTimeMillis();
        animating = true;
        // 先把邻居页备好，动画过程中才不是空框
        int probe = target >= 0 ? target : hPage;
        loadAround(probe);
        postInvalidateOnAnimation();
    }

    /** 放大状态下翻页：先还原缩放，再走和不放大完全相同的平滑吸附动画。 */
    private void smoothFlip(int dir) {
        if (zoom > 1.02f) {
            zoom = 1f;
            panX = 0;
            panY = 0;
        }
        int np = hPage + dir;
        if (np < 0 || np > total - 1) return;
        int w = Math.max(1, getWidth());
        // dir>0 是下一页；toLeft = 动画终点把当前页往左推（下一页从右边进来）。
        boolean toLeft = (mode == MODE_LTR) == (dir > 0);
        edgeDragX = 0;
        settle(toLeft ? -w : w, np);
    }

    private void drawVertical(Canvas cv) {
        int w = pageWidth();
        int left = (int) ((getWidth() - w) / 2f + panX);

        for (int i = 0; i < total; i++) {
            int y = topOf(i) - (int) scrollY;
            int h = heightOf(i);
            if (y + h < 0) continue;
            if (y > getHeight()) break;

            Bitmap bm = pages.get(i);
            if (bm != null) {
                srcRect.set(0, 0, bm.getWidth(), bm.getHeight());
                dstRect.set(left, y, left + w, y + h);
                cv.drawBitmap(bm, srcRect, dstRect, bmpPaint);
                drawTransOnPage(cv, i, dstRect);
            } else {
                cv.drawRect(left, y, left + w, y + h, placePaint);
                float cx = left + w / 2f;
                float cy = y + Math.min(h / 2f, getHeight() / 2f);
                cv.drawCircle(cx, cy, Ui.dp(getContext(), 13), dotPaint);
            }
        }

        if (!firedEnd && total > 0 && scrollY >= Math.max(0, contentHeight() - getHeight() - Ui.dp(getContext(), 24))) {
            firedEnd = true;
            if (listener != null) listener.onReachEnd();
        }
        if (firedEnd && scrollY < Math.max(0, contentHeight() - getHeight() - Ui.dp(getContext(), 120))) {
            firedEnd = false;
        }
    }

    /** 单页适配的绘制矩形（dst 输出，尺寸按 fitMode 计算）。 */
    private void fitRect(int bw, int bh, Rect out) {
        int vw = Math.max(1, getWidth()), vh = Math.max(1, getHeight());
        float sw = (float) vw / Math.max(1, bw);
        float sh = (float) vh / Math.max(1, bh);
        float s;
        if (fitMode == FIT_WIDTH) s = sw;
        else if (fitMode == FIT_HEIGHT) s = sh;
        else s = Math.min(sw, sh);
        int w = Math.max(1, (int) (bw * s));
        int h = Math.max(1, (int) (bh * s));
        int left = (vw - w) / 2;
        int top = (vh - h) / 2;
        out.set(left, top, left + w, top + h);
    }

    private void drawHorizontal(Canvas cv) {
        int vw = Math.max(1, getWidth());
        int idx = Math.max(0, Math.min(total - 1, hPage));
        float off = dragX;

        drawPage(cv, idx, off, idx == hPage);
        if (off == 0) return;
        // 手指往哪边划，相邻页就从哪一边露出来；但「露出来的是下一页还是
        // 上一页」取决于阅读方向：LTR 往左划是下一页，RTL 往右划是下一页。
        boolean swipeLeft = off < 0;
        boolean forward;
        if (mode == MODE_LTR) forward = swipeLeft;
        else forward = !swipeLeft;
        int neighbor = forward ? idx + 1 : idx - 1;
        // 邻页永远按满屏 1x 画（不放大）：翻页拖动时只有「当前这一页」保持放大，
        // 上一页/下一页从边缘以原始尺寸滑入，不会跟着双指缩放一起被放大挤过来。
        drawPage(cv, neighbor, off + (swipeLeft ? vw : -vw), false);
    }

    private void drawPage(Canvas cv, int i, float dx, boolean zoomed) {
        if (i < 0 || i >= total) return;
        int vw = Math.max(1, getWidth());
        Bitmap bm = pages.get(i);
        if (bm == null) {
            cv.drawRect(dx, 0, dx + vw, getHeight(), placePaint);
            cv.drawCircle(dx + vw / 2f, getHeight() / 2f, Ui.dp(getContext(), 13), dotPaint);
            return;
        }
        fitRect(bm.getWidth(), bm.getHeight(), dstRect);
        if (zoomed && zoom > 1.02f) {
            // 放大：以屏幕中心为基准按 zoom 缩放，再叠加平移
            int cx = (dstRect.left + dstRect.right) / 2;
            int cy = (dstRect.top + dstRect.bottom) / 2;
            int hw = (int) (dstRect.width() * zoom / 2f);
            int hh = (int) (dstRect.height() * zoom / 2f);
            dstRect.set(cx - hw, cy - hh, cx + hw, cy + hh);
            int px = (int) panX;
            int py = (int) panY;
            dstRect.offset(px, py);
        }
        dstRect.offset((int) dx, 0);
        srcRect.set(0, 0, bm.getWidth(), bm.getHeight());
        cv.drawBitmap(bm, srcRect, dstRect, bmpPaint);
        drawTransOnPage(cv, i, dstRect);
    }

    // ------------------------------------------------------------ 译文绘制

    /**
     * 在一页已绘制好的图片矩形上叠加译文。
     *
     * 译文框是归一化坐标（0..1，相对整页图），所以不管是竖滑的
     * dstRect 还是横翻的（含缩放/平移后的）dstRect，都能用同一套换算贴住。
     */
    private void drawTransOnPage(Canvas cv, int page, Rect dst) {
        List<Trans.Item> items = trans.get(page);
        if (items == null || items.isEmpty() || dst.width() <= 0) return;

        int mode = transMode;
        float dw = dst.width(), dh = dst.height();

        if (mode == Trans.MODE_LIST) {
            // 列表模式不跟页面走，统一画在视口底部（见 drawTransPanel），
            // 跟着页面画会被下一页盖掉。
            return;
        }

        // 单条译文的字号基准：跟着页面宽度走，横屏大字、竖屏小字都能看清。
        // 漫画一页通常 2~6 条，字号取宽度的 3.4%，再乘用户设置。
        float base = dw * 0.034f * transScale;
        if (base < Ui.dp(getContext(), 9)) base = Ui.dp(getContext(), 9);
        if (base > dw * 0.09f) base = dw * 0.09f;

        tText.setTextSize(base);
        tText.setColor(transTextColor);
        tText.setTypeface(android.graphics.Typeface.DEFAULT);

        for (int k = 0; k < items.size(); k++) {
            Trans.Item it = items.get(k);
            RectF b = it.box;
            float l = dst.left + b.left * dw;
            float t = dst.top + b.top * dh;
            float r = dst.left + b.right * dw;
            float bt = dst.top + b.bottom * dh;
            if (r - l < 2 || bt - t < 2) continue;
            String text = it.dst;
            if (text == null || text.length() == 0) continue;

            if (mode == Trans.MODE_OVERLAY) {
                drawOverlay(cv, text, l, t, r, bt);
            } else {
                drawBeside(cv, text, l, t, r, bt, dw);
            }
        }
    }

    /** 覆盖：把原文框擦白，再把译文按框宽折行塞进去。 */
    private void drawOverlay(Canvas cv, String text, float l, float t, float r, float bt) {
        float pad = Math.max(2f, (r - l) * 0.04f);
        tRect.set(l - pad, t - pad, r + pad, bt + pad);
        if (tRect.width() < 4 || tRect.height() < 4) return;

        // 底板用纯白 + 用户设定的不透明度：0 就是完全透明（只留译文），
        // 255 就是实心白（最彻底地盖住原文）。
        tBg.setColor((transBgAlpha << 24) | 0x00FFFFFF);
        cv.drawRoundRect(tRect, pad * 1.6f, pad * 1.6f, tBg);

        tText.setColor(transTextColor);
        if (transVert) {
            drawVerticalText(cv, text, tRect, pad);
            return;
        }

        float avail = tRect.width() - pad * 2;
        if (avail < 8) return;
        wrap(text, avail);
        if (tLines.isEmpty()) return;

        Paint.FontMetrics fm = tText.getFontMetrics();
        float lineH = fm.descent - fm.ascent;
        float totalH = lineH * tLines.size();
        // 字数太多塞不进框：整体缩字号直到放得下（最多缩到 60%）
        float size = tText.getTextSize();
        float limitH = tRect.height() - pad * 2;
        if (totalH > limitH && limitH > 0) {
            float f = limitH / totalH;
            if (f < 0.6f) f = 0.6f;
            tText.setTextSize(size * f);
            fm = tText.getFontMetrics();
            lineH = fm.descent - fm.ascent;
            totalH = lineH * tLines.size();
            wrap(text, avail / f);
        }
        float y = tRect.top + pad - fm.ascent;
        for (int i = 0; i < tLines.size(); i++) {
            cv.drawText(tLines.get(i), tRect.left + pad, y, tText);
            y += lineH;
        }
        tText.setTextSize(size);
    }

    /** 旁注：在原文框右侧或左侧找一块空位贴译文，不加底色只加细描边保证可读。 */
    private void drawBeside(Canvas cv, String text, float l, float t, float r, float bt, float dw) {
        float size = tText.getTextSize() * 0.86f;
        tText.setTextSize(size);
        Paint.FontMetrics fm = tText.getFontMetrics();
        float lineH = fm.descent - fm.ascent;

        if (transVert) {
            // 竖排旁注：列宽够一个字即可，高度按可用空间给
            float wCol = Math.max(size * 1.6f, dw * 0.05f);
            float x = (r + dw * 0.02f + wCol <= dstRight(dw)) ? r + dw * 0.02f : l - wCol - dw * 0.02f;
            if (x < 0) x = 0;
            int len = text.replace(" ", "").length();
            int rows = Math.max(1, (int) ((bt - t) / (lineH * 0.96f)));
            int cols = Math.max(1, (int) Math.ceil(len / (float) rows));
            float boxW = cols * size * 1.08f;
            tBg.setColor((Math.min(transBgAlpha + 20, 255) << 24) | 0x00111111);
            tRect.set(x - 3, t - 3, x + boxW + 3, bt + 3);
            cv.drawRoundRect(tRect, 4, 4, tBg);
            tText.setColor(transTextColor);
            drawVerticalText(cv, text, tRect, 3);
            tText.setTextSize(size / 0.86f);
            return;
        }

        float wCol = Math.max(dw * 0.26f, size * 5f);
        // 右边放得下就放右边，否则放左边
        float x = (r + dw * 0.02f + wCol <= dstRight(dw)) ? r + dw * 0.02f : l - wCol - dw * 0.02f;
        if (x < 0) x = 0;
        wrap(text, wCol);
        if (tLines.isEmpty()) return;

        float boxH = lineH * tLines.size();
        float y = t + Math.min(0, (bt - t - boxH) / 2f);

        // 旁注自带深色底（否则浅色页面上看不清），只把原文白底透明度换算过来
        tBg.setColor((Math.min(transBgAlpha + 20, 255) << 24) | 0x00111111);
        tRect.set(x - 3, y - 3, x + wCol + 3, y + boxH + 3);
        cv.drawRoundRect(tRect, 4, 4, tBg);
        tText.setColor(inkOnSide());
        float ty = y - fm.ascent;
        for (int i = 0; i < tLines.size(); i++) {
            cv.drawText(tLines.get(i), x, ty, tText);
            ty += lineH;
        }
        tText.setColor(transTextColor);
        tText.setTextSize(size / 0.86f);
    }

    /**
     * 旁注底板是深色，字色由用户颜色决定；如果用户选了深色字，在深底上
     * 会自动翻成白色，否则等于没字。
     */
    private int inkOnSide() {
        int lum = ((transTextColor >> 16 & 0xFF) * 299
                + (transTextColor >> 8 & 0xFF) * 587
                + (transTextColor & 0xFF) * 114) / 1000;
        return lum > 120 ? 0xFFFFFFFF : transTextColor;
    }

    /**
     * 竖排绘制：从右往左一列列排（日式），单列自上而下。
     * 放不下时按面积比缩字号（最多缩到 55%），保证整句都进框。
     */
    private void drawVerticalText(Canvas cv, String text, RectF box, float pad) {
        String s = text.replace('\n', ' ').replace(" ", "");
        if (s.length() == 0) return;
        float availW = box.width() - pad * 2;
        float availH = box.height() - pad * 2;
        if (availW < 6 || availH < 6) return;

        // 这里会把字号调小去塞内容，必须自己复原，否则下一条译文会继承小字号
        final float origSize = tText.getTextSize();
        float size = origSize;
        float minSize = Math.max(Ui.dp(getContext(), 6), size * 0.45f);
        Paint.FontMetrics fm = tText.getFontMetrics();
        float step = (fm.descent - fm.ascent) * 0.96f;
        float colW = size * 1.08f;
        float rows, cols;
        for (int iter = 0; iter < 5; iter++) {
            tText.setTextSize(size);
            fm = tText.getFontMetrics();
            step = (fm.descent - fm.ascent) * 0.96f;
            colW = size * 1.08f;
            rows = Math.max(1f, availH / step);
            cols = Math.max(1f, availW / colW);
            if (rows * cols >= s.length()) break;
            float f = (float) Math.sqrt((double) s.length() / (rows * cols));
            if (f > 0.97f) f = 0.97f;
            float next = size * f;
            if (next < minSize) {
                size = Math.min(size, minSize);
                break;
            }
            size = next;
        }
        tText.setTextSize(size);
        fm = tText.getFontMetrics();
        step = (fm.descent - fm.ascent) * 0.96f;
        colW = size * 1.08f;
        int maxRows = Math.max(1, (int) (availH / step + 0.0001f));

        Paint.Align oldAlign = tText.getTextAlign();
        tText.setTextAlign(Paint.Align.CENTER);
        int idx = 0;
        float cx = box.right - pad - colW * 0.5f;
        while (idx < s.length() && cx >= box.left - colW * 0.5f) {
            int n = Math.min(maxRows, s.length() - idx);
            float y = box.top + pad - fm.ascent;
            for (int k = 0; k < n; k++) {
                cv.drawText(s.substring(idx + k, idx + k + 1), cx, y, tText);
                y += step;
            }
            idx += n;
            cx -= colW;
        }
        tText.setTextAlign(oldAlign);
        tText.setTextSize(origSize);
    }

    private float dstRight(float dw) {
        return getWidth();
    }

    /** 按最大宽度折行（中文按字折，英文优先在空格处断）。 */
    private void wrap(String text, float maxW) {
        tLines.clear();
        if (text == null || text.length() == 0 || maxW <= 0) return;
        String s = text.replace('\n', ' ');
        int start = 0;
        int n = s.length();
        while (start < n) {
            int count = tText.breakText(s, start, n, true, maxW, null);
            if (count <= 0) count = 1;
            int end = start + count;
            if (end < n) {
                // 别把英文单词从中间劈开：往前找一个空格
                int sp = s.lastIndexOf(' ', end - 1);
                if (sp > start + 1 && end - sp < count * 0.6f) end = sp + 1;
            }
            String line = s.substring(start, end).trim();
            if (line.length() > 0) tLines.add(line);
            start = end;
            while (start < n && s.charAt(start) == ' ') start++;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        if (!scaler.isInProgress()) gestures.onTouchEvent(e);

        if (horizontal()) {
            handleHorizontal(e);
            return true;
        }

        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            loadAround(Math.max(0, pageAtTop()));
        }
        return true;
    }

    private void handleHorizontal(MotionEvent e) {
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(e);

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (animating) {
                    // 动画途中又按下：先把目标页坐实，否则紧接着的这次手势会以旧页
                    // 为基准再算一次「翻一页」，导致快速翻页时反复停在同一张。
                    if (animTarget >= 0) {
                        hPage = Math.max(0, Math.min(total - 1, animTarget));
                        animTarget = -1;
                    }
                    animating = false;
                    dragX = 0;
                }
                downX = e.getX();
                lastX = downX;
                downY = e.getY();
                lastY = downY;
                downTime = System.currentTimeMillis();
                dragX = 0;
                edgeDragX = 0;
                edgeForward = false;
                zoomPaging = false;
                flipStartX = 0;
                flipBaseDrag = 0;
                dragging = true;
                // 提前把左右邻居准备好，拖动时才看得见两页
                loadAround(hPage);
                invalidate();
                return;

            case MotionEvent.ACTION_MOVE:
                if (!dragging) return;
                if (scaler.isInProgress()) return;
                if (zoom > 1.02f && !zoomPaging) {
                    float dx = e.getX() - lastX;
                    float dy = e.getY() - lastY;
                    lastX = e.getX();
                    lastY = e.getY();
                    // 放大后单指平移画面；但拖到页面横向边缘继续往外拖时，仍要能翻页
                    // （仿 EhViewer：放大看细节，划到这一页最边上接着划就翻到邻页）。
                    float[] b = panBounds();
                    float maxX = b == null ? 0 : b[0];
                    // panX 是画布偏移：panX=+maxX 表示已滑到图「左边缘」，panX=-maxX
                    // 表示已滑到图「右边缘」（都是负得越多越靠右，正得越多越靠左）。
                    boolean atLeftEdge = panX >= maxX - 0.5f;
                    boolean atRightEdge = panX <= -maxX + 0.5f;
                    boolean swipeLeft = dx < 0;
                    boolean swipeRight = dx > 0;
                    boolean wantNext, wantPrev;
                    if (mode == MODE_LTR) {
                        // 左→右阅读：下一页从右进来，往左划；划到图右边缘继续左划即翻下一页
                        wantNext = swipeLeft && atRightEdge;
                        wantPrev = swipeRight && atLeftEdge;
                    } else {
                        // 右→左阅读（日漫）：下一页从左进来，往右划；划到图左边缘继续右划即翻下一页
                        wantNext = swipeRight && atLeftEdge;
                        wantPrev = swipeLeft && atRightEdge;
                    }
                    if ((wantNext && hPage < total - 1) || (wantPrev && hPage > 0)) {
                        // 划到边缘：进入「翻页拖动」。关键：缩放不降回 1，保持当前的
                        // zoom/panY，这样在完全翻到下一页之前，本页仍是放大的单页；
                        // dragX 从本次手指位移开始跟手，邻页放大状态一起拖出来。
                        zoomPaging = true;
                        flipStartX = e.getX();
                        flipBaseDrag = 0;
                        dragX = 0;
                        edgeDragX = 0;
                        loadAround(hPage);
                        invalidate();
                        return;
                    }
                    panX += dx;
                    panY += dy;
                    clampPanX();
                    invalidate();
                    return;
                }
                if (zoomPaging) {
                    // 放大翻页拖动：dragX 直接跟手（不含进入前的 pan），缩放不变。
                    dragX = e.getX() - flipStartX + flipBaseDrag;
                    lastX = e.getX();
                    invalidate();
                    return;
                }
                dragX = e.getX() - downX;
                lastX = e.getX();
                invalidate();
                return;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return;
                dragging = false;
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                long dt = System.currentTimeMillis() - downTime;
                boolean wasZoomPaging = zoomPaging;
                zoomPaging = false;

                if (pinched) {
                    // 缩放手势刚结束：这一下松手不能拿去判定翻页，否则两指
                    // 缩放会把页面甩走。
                    pinched = false;
                    dragX = 0;
                    edgeDragX = 0;
                    clampPanX();
                    invalidate();
                    recycleVt();
                    return;
                }
                if (wasZoomPaging) {
                    // 放大翻页拖动的松手：拖动期间 dragX 已经跟手（= e.getX()-flipStartX），
                    // 所以这里拿 dragX 当「拖了多少」，而不是拿 downX 起算的 dx。落页时
                    // 先把缩放收回 1x，再走和不放大完全一样的平滑吸附（拖过半/甩动判定）。
                    vt.computeCurrentVelocity(1000);
                    float vxv = vt.getXVelocity();
                    int w0 = Math.max(1, getWidth());
                    boolean fwd;
                    if (Math.abs(dragX) > w0 * 0.45f) {
                        boolean swipeLeft = dragX < 0;
                        fwd = (mode == MODE_LTR) == swipeLeft;
                    } else if (Math.abs(vxv) > 500f) {
                        fwd = (mode == MODE_LTR) == (vxv < 0);
                    } else {
                        zoom = 1f; panX = 0; panY = 0;
                        settle(0, -1);
                        recycleVt();
                        return;
                    }
                    int np0 = fwd ? hPage + 1 : hPage - 1;
                    if (np0 < 0 || np0 > total - 1) {
                        zoom = 1f; panX = 0; panY = 0;
                        settle(0, -1);
                        if (listener != null && np0 > total - 1) listener.onReachEnd();
                        recycleVt();
                        return;
                    }
                    zoom = 1f; panX = 0; panY = 0;
                    boolean toLeft0 = (mode == MODE_LTR) == fwd;
                    settle(toLeft0 ? -w0 : w0, np0);
                    recycleVt();
                    return;
                }
                if (zoom > 1.02f && !wasZoomPaging) {
                    edgeDragX = 0;
                    clampPanX();
                    // 放大后单击也要能调出/隐藏菜单：和未放大一样走 tapLater（延迟避让双击），
                    // 否则「放大后单击屏幕不能调出菜单」。
                    if (Math.abs(dx) < Ui.dp(getContext(), 10)
                            && Math.abs(dy) < Ui.dp(getContext(), 10) && dt < 400) {
                        dragX = 0;
                        invalidate();
                        recycleVt();
                        ui.removeCallbacks(tapLater);
                        if (System.currentTimeMillis() - lastDoubleTap > 350) {
                            ui.postDelayed(tapLater, 220);
                        }
                        return;
                    }
                    // 放大后：慢速拖动是平移画面，快速横向甩动（fling）仍是翻页。
                    // 这样不用非得先拖到边缘，直接快速左右一划就能翻到邻页。
                    vt.computeCurrentVelocity(1000);
                    float vx = vt.getXVelocity();
                    float vy = vt.getYVelocity();
                    if (Math.abs(vx) > 900f && Math.abs(vx) > Math.abs(vy)) {
                        boolean swipeLeft = vx < 0;
                        boolean forward = (mode == MODE_LTR) == swipeLeft;
                        int np = forward ? hPage + 1 : hPage - 1;
                        if (np >= 0 && np <= total - 1) {
                            smoothFlip(forward ? +1 : -1);
                            recycleVt();
                            return;
                        }
                    }
                    invalidate();
                    recycleVt();
                    return;
                }

                boolean tap = Math.abs(dx) < Ui.dp(getContext(), 10)
                        && Math.abs(dy) < Ui.dp(getContext(), 10) && dt < 400;
                if (tap) {
                    dragX = 0;
                    invalidate();
                    recycleVt();
                    // 延迟一点点再回调：紧接着的第二下可能是双击（放大），
                    // 由 onDoubleTap 撤回这次单击；双击的第二下自己也不再补发。
                    ui.removeCallbacks(tapLater);
                    if (System.currentTimeMillis() - lastDoubleTap > 350) {
                        ui.postDelayed(tapLater, 220);
                    }
                    return;
                }

                vt.computeCurrentVelocity(1000);
                float vx = vt.getXVelocity();
                int w = Math.max(1, getWidth());
                // 照 EhViewer：松手时看哪一页占屏更多——拖过一半就翻到邻页，
                // 不到一半就吸回原页；另外「快速拨一下」（甩动速度够大）也算翻页。
                // 因为拖的过程中页面一直跟着手指走，这个判据看起来很自然，
                // 不会像固定阈值那样「滑了半天没反应」。
                boolean forward;
                if (Math.abs(dx) > w * 0.45f) {
                    boolean swipeLeft = dx < 0;
                    forward = (mode == MODE_LTR) == swipeLeft;
                } else if (Math.abs(vx) > 500f) {
                    forward = (mode == MODE_LTR) == (vx < 0);
                } else {
                    // 不够格：回弹
                    settle(0, -1);
                    recycleVt();
                    return;
                }

                int np = forward ? hPage + 1 : hPage - 1;
                if (np < 0 || np > total - 1) {
                    settle(0, -1);
                    if (listener != null && np > total - 1) listener.onReachEnd();
                    recycleVt();
                    return;
                }
                // dirLeft：动画终点把当前页推到左边（下一页从右边进来）
                boolean toLeft = (mode == MODE_LTR) == forward;
                settle(toLeft ? -w : w, np);
                recycleVt();
                return;
        }
    }

    private void recycleVt() {
        if (vt != null) {
            vt.recycle();
            vt = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        ui.removeCallbacks(tapLater);
        recycleVt();
        super.onDetachedFromWindow();
    }
}
