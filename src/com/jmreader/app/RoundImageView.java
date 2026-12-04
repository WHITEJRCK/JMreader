package com.jmreader.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * 圆角封面视图：绘制阶段按「视图真实宽高」裁剪圆角并做 CENTER_CROP。
 *
 * 之前是「先按估算宽高生成圆角位图、再交给 ImageView 的 CENTER_CROP 显示」，
 * 估算宽高和最终布局尺寸不一致时，CENTER_CROP 会二次裁切，把顶部圆角连同封面
 * 边缘一起切掉，于是只剩下面两角是圆的。把裁切放到 onDraw、直接对齐视图边界后，
 * 四个角一定都是圆的，也不会再裁掉封面内容。
 */
public class RoundImageView extends ImageView {

    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private float radiusPx;

    public RoundImageView(Context c) {
        super(c);
        radiusPx = Ui.dp(c, 6);
    }

    public void setRadiusDp(float dp) {
        radiusPx = Ui.dp(getContext(), dp);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Drawable d = getDrawable();
        if (!(d instanceof BitmapDrawable)) {
            super.onDraw(canvas);
            return;
        }
        Bitmap bm = ((BitmapDrawable) d).getBitmap();
        if (bm == null || bm.isRecycled()) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // CENTER_CROP：按视图宽高比居中取最大可用区域，不拉伸变形。
        float viewRatio = (float) w / h;
        float srcRatio = (float) bm.getWidth() / bm.getHeight();
        int sw, sh, sx, sy;
        if (srcRatio > viewRatio) {
            sh = bm.getHeight();
            sw = Math.max(1, (int) (sh * viewRatio));
            sx = (bm.getWidth() - sw) / 2;
            sy = 0;
        } else {
            sw = bm.getWidth();
            sh = Math.max(1, (int) (sw / viewRatio));
            sx = 0;
            sy = (bm.getHeight() - sh) / 2;
        }
        srcRect.set(sx, sy, sx + sw, sy + sh);
        dstRect.set(0, 0, w, h);

        float r = Math.min(radiusPx, Math.min(w, h) / 2f);
        clip.reset();
        rect.set(0, 0, w, h);
        clip.addRoundRect(rect, r, r, Path.Direction.CW);

        int save = canvas.save();
        canvas.clipPath(clip);
        canvas.drawBitmap(bm, srcRect, dstRect, paint);
        canvas.restoreToCount(save);
    }
}
