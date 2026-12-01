package com.gamebox.runtime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.PopupWindow;

/**
 * Theme-colored floating cursor arrow rendered in a non-focusable PopupWindow.
 */
final class CursorOverlay {

    private static final String TAG = "GameboxRuntime";
    private static final int CURSOR_STROKE_COLOR = 0xCC202020;

    private PopupWindow window;
    private int activeColor;

    void show(View anchor, int color, float x, float y) {
        if (anchor == null) return;
        int ix = (int) x;
        int iy = (int) y;
        if (window != null && activeColor == color) {
            window.update(ix, iy, -1, -1);
            return;
        }
        hide();
        float d = anchor.getResources().getDisplayMetrics().density;
        CursorArrow arrow = new CursorArrow(anchor.getContext(), color, d);
        PopupWindow win = new PopupWindow(arrow, Math.round(20.0f * d), Math.round(28.0f * d));
        win.setTouchable(false);
        win.setFocusable(false);
        win.setClippingEnabled(false);
        win.setBackgroundDrawable(new ColorDrawable(0));
        win.setAnimationStyle(0);
        try {
            win.showAtLocation(anchor.getRootView(), Gravity.NO_GRAVITY, ix, iy);
            win.update(ix, iy, -1, -1);
            window = win;
            activeColor = color;
        } catch (Throwable t) {
            Log.w(TAG, "cursor show failed: " + t);
        }
    }

    void moveTo(float x, float y) {
        if (window != null) {
            window.update((int) x, (int) y, -1, -1);
        }
    }

    void hide() {
        if (window != null) {
            try {
                window.dismiss();
            } catch (Throwable ignored) {
            }
            window = null;
        }
    }

    private static final class CursorArrow extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        CursorArrow(Context ctx, int color, float density) {
            super(ctx);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1.0f, 1.6f * density));
            stroke.setColor(CURSOR_STROKE_COLOR);

            float[][] pts = {
                {0.0f, 0.0f}, {0.0f, 20.0f}, {4.6f, 15.4f},
                {7.6f, 22.0f}, {10.6f, 20.6f}, {7.6f, 14.0f}, {13.4f, 14.0f}
            };
            path.moveTo(pts[0][0] * density, pts[0][1] * density);
            for (int i = 1; i < pts.length; i++) {
                path.lineTo(pts[i][0] * density, pts[i][1] * density);
            }
            path.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawPath(path, fill);
            canvas.drawPath(path, stroke);
        }
    }
}
