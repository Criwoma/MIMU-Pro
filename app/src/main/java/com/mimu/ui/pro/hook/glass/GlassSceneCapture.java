package com.mimu.ui.pro.hook.glass;

import android.graphics.Bitmap;
import android.graphics.Rect;
import java.lang.reflect.Method;

/** Captures the app-layer scene below the DW99 SystemUI status-bar layer. */
final class GlassSceneCapture {
    private static final int LAST_APP_LAYER = 180999;
    private GlassSceneCapture() {}

    static Bitmap capture(int width, int height, int rotation) throws Exception {
        return capture(width, height, rotation, width, height);
    }

    /** 抓取应用层，并让 SurfaceFlinger 直接缩放输出到 outW x outH，避免在 Java 里再拷一遍全尺寸位图。 */
    static Bitmap capture(int width, int height, int rotation, int outW, int outH) throws Exception {
        Class<?> surfaceControl = Class.forName("android.view.SurfaceControl");
        Method screenshot = surfaceControl.getDeclaredMethod("screenshot", Rect.class,
                int.class, int.class, int.class, int.class, boolean.class, int.class);
        screenshot.setAccessible(true);
        int ow = Math.max(1, Math.min(outW, width));
        int oh = Math.max(1, Math.min(outH, height));
        Bitmap raw = (Bitmap) screenshot.invoke(null, new Rect(0, 0, width, height),
                ow, oh, 0, LAST_APP_LAYER, false, rotation);
        if (raw == null) throw new IllegalStateException("App-layer screenshot returned null");
        Bitmap copy = raw.copy(Bitmap.Config.ARGB_8888, false);
        if (copy != raw) raw.recycle();
        if (copy == null) throw new IllegalStateException("Cannot copy app-layer screenshot");
        return copy;
    }
}
