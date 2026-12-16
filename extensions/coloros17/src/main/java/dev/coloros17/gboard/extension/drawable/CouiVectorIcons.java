package dev.coloros17.gboard.extension.drawable;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Pixel-calibrated ColorOS 17 / XiaoBu Keyboard outline vector icons:
 * - Microphone (hollow capsule + U cradle + stem/foot)
 * - Emoji smiley (thin hollow ring + crisp eyes + warm arc)
 * - Shift arrow (rounded hollow up-arrow; fills when shifted/activated)
 * - Backspace (sleek pointed-left rounded pentagon + centered cross)
 * - Back arrow (ColorOS 17 Settings circular top-bar back button)
 */
public final class CouiVectorIcons {
    public static final int ICON_MIC = 1;
    public static final int ICON_EMOJI = 2;
    public static final int ICON_SHIFT = 3;
    public static final int ICON_BACKSPACE = 4;
    public static final int ICON_BACK_ARROW = 5;

    private CouiVectorIcons() {
    }

    public static CouiIconDrawable create(int iconType, float density, int tintColor, float sizeDp) {
        return new CouiIconDrawable(iconType, density, tintColor, sizeDp);
    }

    public static final class CouiIconDrawable extends Drawable {
        private final int iconType;
        private final float density;
        private final int intrinsicPx;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rectF = new RectF();

        private int color;
        private boolean activated;
        private boolean selected;

        CouiIconDrawable(int iconType, float density, int tintColor, float sizeDp) {
            this.iconType = iconType;
            this.density = density;
            this.intrinsicPx = Math.max(16, Math.round(sizeDp * density));
            this.color = tintColor;

            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setColor(tintColor);

            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(tintColor);
        }

        public int getIconType() {
            return iconType;
        }

        public void setIconColor(int tintColor) {
            if (this.color == tintColor) return;
            this.color = tintColor;
            strokePaint.setColor(tintColor);
            fillPaint.setColor(tintColor);
            invalidateSelf();
        }

        @Override
        public int getIntrinsicWidth() {
            return intrinsicPx;
        }

        @Override
        public int getIntrinsicHeight() {
            return intrinsicPx;
        }

        @Override
        public boolean isStateful() {
            return iconType == ICON_SHIFT;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            if (iconType != ICON_SHIFT) return false;
            boolean act = false;
            boolean sel = false;
            if (state != null) {
                for (int s : state) {
                    if (s == android.R.attr.state_activated) act = true;
                    else if (s == android.R.attr.state_selected) sel = true;
                }
            }
            if (act != activated || sel != selected) {
                activated = act;
                selected = sel;
                invalidateSelf();
                return true;
            }
            return false;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int bw = b.width();
            int bh = b.height();
            if (bw <= 2 || bh <= 2) return;

            // Keep crisp uniform visual size centered inside whatever ImageView bounds Gboard provides
            float size = Math.min(Math.min(bw, bh), intrinsicPx * 1.15f);
            float scale = size / 24f;
            float ox = b.left + (bw - size) * 0.5f;
            float oy = b.top + (bh - size) * 0.5f;

            int saved = canvas.save();
            canvas.translate(ox, oy);
            try {
                switch (iconType) {
                    case ICON_MIC:
                        drawMic(canvas, scale);
                        break;
                    case ICON_EMOJI:
                        drawEmoji(canvas, scale);
                        break;
                    case ICON_SHIFT:
                        drawShift(canvas, scale);
                        break;
                    case ICON_BACKSPACE:
                        drawBackspace(canvas, scale);
                        break;
                    case ICON_BACK_ARROW:
                        drawBackArrow(canvas, scale);
                        break;
                }
            } finally {
                canvas.restoreToCount(saved);
            }
        }

        private void drawMic(Canvas canvas, float s) {
            strokePaint.setPathEffect(null);
            strokePaint.setStrokeWidth(1.78f * s);
            // Hollow rounded microphone capsule
            rectF.set(8.8f * s, 3.6f * s, 15.2f * s, 13.6f * s);
            canvas.drawRoundRect(rectF, 3.2f * s, 3.2f * s, strokePaint);
            // Open U-shaped acoustic cradle
            rectF.set(5.9f * s, 7.6f * s, 18.1f * s, 16.9f * s);
            canvas.drawArc(rectF, 12f, 156f, false, strokePaint);
            // Short vertical stem + subtle rounded base
            canvas.drawLine(12f * s, 16.9f * s, 12f * s, 20.1f * s, strokePaint);
            canvas.drawLine(9.7f * s, 20.2f * s, 14.3f * s, 20.2f * s, strokePaint);
        }

        private void drawEmoji(Canvas canvas, float s) {
            strokePaint.setPathEffect(null);
            strokePaint.setStrokeWidth(1.75f * s);
            // Crisp thin hollow ring
            canvas.drawCircle(12f * s, 12f * s, 8.4f * s, strokePaint);
            // Two crisp circular eyes
            canvas.drawCircle(9.15f * s, 10.15f * s, 1.12f * s, fillPaint);
            canvas.drawCircle(14.85f * s, 10.15f * s, 1.12f * s, fillPaint);
            // Gentle curved ColorOS smile
            rectF.set(8.0f * s, 8.5f * s, 16.0f * s, 16.1f * s);
            canvas.drawArc(rectF, 26f, 128f, false, strokePaint);
        }

        private void drawShift(Canvas canvas, float s) {
            strokePaint.setStrokeWidth(1.82f * s);
            CornerPathEffect corner = new CornerPathEffect(1.4f * s);
            strokePaint.setPathEffect(corner);
            fillPaint.setPathEffect(corner);

            path.reset();
            path.moveTo(12f * s, 4.2f * s);
            path.lineTo(19.3f * s, 12.1f * s);
            path.lineTo(15.3f * s, 12.1f * s);
            path.lineTo(15.3f * s, 18.6f * s);
            path.lineTo(8.7f * s, 18.6f * s);
            path.lineTo(8.7f * s, 12.1f * s);
            path.lineTo(4.7f * s, 12.1f * s);
            path.close();

            if (activated || selected) {
                canvas.drawPath(path, fillPaint);
                if (selected) {
                    strokePaint.setPathEffect(null);
                    canvas.drawLine(8.6f * s, 20.8f * s, 15.4f * s, 20.8f * s, strokePaint);
                }
            } else {
                canvas.drawPath(path, strokePaint);
            }
            strokePaint.setPathEffect(null);
            fillPaint.setPathEffect(null);
        }

        private void drawBackspace(Canvas canvas, float s) {
            strokePaint.setStrokeWidth(1.78f * s);
            strokePaint.setPathEffect(new CornerPathEffect(1.65f * s));
            path.reset();
            path.moveTo(3.5f * s, 12.0f * s);
            path.lineTo(8.5f * s, 5.9f * s);
            path.lineTo(19.9f * s, 5.9f * s);
            path.lineTo(19.9f * s, 18.1f * s);
            path.lineTo(8.5f * s, 18.1f * s);
            path.close();
            canvas.drawPath(path, strokePaint);

            // Crisp centered X inside the backspace key
            strokePaint.setPathEffect(null);
            strokePaint.setStrokeWidth(1.78f * s);
            canvas.drawLine(11.3f * s, 9.6f * s, 16.1f * s, 14.4f * s, strokePaint);
            canvas.drawLine(16.1f * s, 9.6f * s, 11.3f * s, 14.4f * s, strokePaint);
        }

        private void drawBackArrow(Canvas canvas, float s) {
            // Calibrated 1:1 against native OPPO CPH2797 ColorOS 17 circular back arrow (17-18-20):
            // Sleek, crisp thin stroke (~1.24u), generous horizontal shaft, wide 45-degree chevron
            strokePaint.setPathEffect(null);
            strokePaint.setStrokeWidth(1.24f * s);
            canvas.drawLine(19.6f * s, 12.0f * s, 4.8f * s, 12.0f * s, strokePaint);
            path.reset();
            path.moveTo(11.8f * s, 5.0f * s);
            path.lineTo(4.7f * s, 12.0f * s);
            path.lineTo(11.8f * s, 19.0f * s);
            canvas.drawPath(path, strokePaint);
        }

        @Override
        public void setAlpha(int alpha) {
            strokePaint.setAlpha(alpha);
            fillPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            strokePaint.setColorFilter(colorFilter);
            fillPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public void setTint(int tintColor) {
            setIconColor(tintColor);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
