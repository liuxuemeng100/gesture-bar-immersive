package com.lsp.gesturebar;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * 小白条沉浸适配（通用版，libxposed API 102）
 * 作用域里勾选哪个 App，就对哪个 App 生效。
 *
 * 模式（模块设置里选，默认全面沉浸）：
 *   1 = 全面沉浸：导航栏透明 + 关垫色 + setDecorFitsSystemWindows(false)
 *   2 = 全面沉浸+隐藏小白条：小白条平时不显示，上滑短暂出现
 *   3 = 全面沉浸+抬高内容：内容区加导航栏高度底部边距，下方区域动态取底栏颜色填充
 * （原「仅透明」模式已移除，存量值 0 按 1 处理）
 */
public class MainHook extends XposedModule {

    private static final String TAG = "GestureBarImmersive";
    private static final String SELF = "com.lsp.gesturebar";

    private volatile int cachedMode = 1;
    private volatile int manualColor = 0;
    private volatile long cachedAt = 0;

    private int mode() { return cachedMode; }

    /** 向模块自己的 Provider 读模式；LSPosed 远程配置同步不上时这条路仍然通。 */
    private int refreshMode(android.content.Context ctx) {
        long now = System.currentTimeMillis();
        if (now - cachedAt < 2000) return cachedMode;
        try {
            android.os.Bundle b = ctx.getContentResolver().call(
                    android.net.Uri.parse("content://com.lsp.gesturebar.mode"),
                    "getMode", ctx.getPackageName(), null);
            if (b != null) {
                cachedAt = now;
                int m = b.getInt("mode", 1);
                cachedMode = m >= 1 && m <= 3 ? m : 1;
                manualColor = b.getInt("manualColor", 0);
                return cachedMode;
            }
        } catch (Throwable ignored) {}
        // 模块 App 被划掉后 Provider 可能读不到：绝不因此回退默认模式，
        // 远程配置里真有存过才用它，否则保持上次读到的模式/手动色
        try {
            android.content.SharedPreferences remote = getRemotePreferences("config");
            if (remote.contains("mode")) {
                cachedAt = now;
                int m = remote.getInt("mode", cachedMode);
                if (m >= 1 && m <= 3) cachedMode = m;
            }
        } catch (Throwable ignored) {}
        return cachedMode;
    }

    private void apply(Window w) {
        if (w == null) return;
        try {
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            if (mode() != 3) w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                w.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
            }
            View decor = w.getDecorView();
            if (decor != null) {
                decor.post(new Runnable() {
                    @Override public void run() {
                        try {
                            if (mode() != 3) w.setNavigationBarColor(Color.TRANSPARENT);
                            if (Build.VERSION.SDK_INT >= 29) {
                                w.setNavigationBarContrastEnforced(false);
                            }
                            applyModeExtra(w);
                        } catch (Throwable ignored) {}
                    }
                });
                // 视频页等晚布局页面：延时再应用一次，拿到真实导航栏高度
                decor.postDelayed(new Runnable() {
                    @Override public void run() {
                        try { applyModeExtra(w); } catch (Throwable ignored) {}
                    }
                }, 800);
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "apply failed", t);
        }
    }

    /** 抬高模式改 content 底部 padding 前的原值，切走模式时恢复。 */
    private final java.util.Map<View, Integer> originalBottomPadding =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<View, Integer>());

    /** 切离抬高模式时清掉色带和抬高 padding，否则换模式不强停会残留。 */
    private void cleanupRaiseMode(Window w) {
        stopColorLoop(w);
        View decor = w.getDecorView();
        if (decor == null) return;
        clearClipBounds(decor);
        if (decor instanceof android.widget.FrameLayout) {
            View strip = ((android.widget.FrameLayout) decor)
                    .findViewWithTag("gesturebar-strip");
            if (strip != null) ((android.widget.FrameLayout) decor).removeView(strip);
        }
        View content = decor.findViewById(android.R.id.content);
        if (content != null) {
            Integer orig = originalBottomPadding.remove(content);
            if (orig != null) {
                content.setPadding(content.getPaddingLeft(), content.getPaddingTop(),
                        content.getPaddingRight(), orig);
            }
        }
    }

    private void applyModeExtra(Window w) {
        int m = mode();
        View decor = w.getDecorView();
        if (decor == null) return;
        if (m != 3) cleanupRaiseMode(w);
        if (m == 2 && Build.VERSION.SDK_INT >= 30) {
            hideNavBar(w);
            // 有些 App 会在我们隐藏后自己再把导航栏显示回来，延时重复藏几次
            for (long delay : new long[]{250, 700, 1600}) {
                decor.postDelayed(new Runnable() {
                    @Override public void run() { if (mode() == 2) hideNavBar(w); }
                }, delay);
            }
        } else if (m == 3 && Build.VERSION.SDK_INT >= 30) {
            WindowInsets insets = decor.getRootWindowInsets();
            int nav = insets != null
                    ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom : 0;
            View content = decor.findViewById(android.R.id.content);
            if (content != null && nav > 0) {
                if (!originalBottomPadding.containsKey(content)) {
                    originalBottomPadding.put(content, content.getPaddingBottom());
                }
                // 按 v2.4.024 已验证的布局：内容底部抬高导航栏高度、顶部不动，
                // 顶栏滚动固定；底部改完全透明+渐隐，不再取色填充
                content.setPadding(content.getPaddingLeft(), content.getPaddingTop(),
                        content.getPaddingRight(), nav);
            }
            // 让可滚动内容画进底部 padding 区，半透明色带下能透出真实内容
            allowDrawIntoBottomPadding(decor, nav, false);
            startColorLoop(w, nav);
        } else if (m == 1 && Build.VERSION.SDK_INT >= 30) {
            WindowInsets insets = decor.getRootWindowInsets();
            int nav = insets != null
                    ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom : 0;
            startColorLoop(w, nav);
        }
    }



    private android.graphics.Bitmap captureMirror(View decor, int nav) {
        try {
            int w = decor.getWidth(), h = decor.getHeight();
            if (w <= 0 || nav <= 0 || h <= nav * 2) return null;
            int scale = 16; // 大幅缩小再拉伸 = 毛玻璃模糊，不再有翻转文字
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                    Math.max(1, w / scale), Math.max(2, nav / scale),
                    android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
            canvas.scale(1f / scale, 1f / scale);
            canvas.translate(0, -(h - nav * 2));
            decor.draw(canvas);
            android.graphics.Matrix flip = new android.graphics.Matrix();
            flip.preScale(1, -1);
            return android.graphics.Bitmap.createBitmap(
                    bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), flip, true);
        } catch (Throwable t) {
            return null;
        }
    }

    private void allowDrawIntoBottomPadding(View v) {
        allowDrawIntoBottomPadding(v, 0, false);
    }

    private void allowDrawIntoBottomPadding(View v, int nav, boolean inTopBar) {
        try {
            if (!(v instanceof android.view.ViewGroup)) return;
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            String name = v.getClass().getName();
            boolean topBar = inTopBar || name.contains("AppBarLayout")
                    || name.contains("Toolbar") || name.contains("TabLayout");
            boolean scrollable = name.contains("RecyclerView")
                    || name.contains("ScrollView") || name.contains("ListView")
                    || name.contains("GridView") || name.contains("WebView");
            if (topBar) {
                // 顶栏区域保持裁剪，内容不许画进来
                g.setClipChildren(true);
                g.setClipToPadding(true);
            } else {
                g.setClipChildren(false);
                g.setClipToPadding(false);
                if (scrollable && g.getWidth() > 0 && g.getHeight() > 0) {
                    // 关键：可滚动容器只向下放行（画进小白条区），
                    // 顶部裁剪锁死在自身上边缘，滚动图片盖不住标签栏
                    int extra = nav + (int) (72 * g.getResources()
                            .getDisplayMetrics().density);
                    g.setClipBounds(new android.graphics.Rect(
                            0, 0, g.getWidth(), g.getHeight() + extra));
                }
            }
            for (int i = 0; i < g.getChildCount(); i++) {
                allowDrawIntoBottomPadding(g.getChildAt(i), nav, topBar);
            }
        } catch (Throwable ignored) {}
    }

    private void clearClipBounds(View v) {
        try {
            v.setClipBounds(null);
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    clearClipBounds(g.getChildAt(i));
                }
            }
        } catch (Throwable ignored) {}
    }

    private volatile long lastReport = 0;

    /** 适配真正执行后回模块报到，设置页据此显示连接/生效状态。 */
    private void reportApplied(android.content.Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastReport < 30000) return;
        lastReport = now;
        try {
            ctx.getContentResolver().call(
                    android.net.Uri.parse("content://com.lsp.gesturebar.mode"),
                    "report", ctx.getPackageName(), null);
        } catch (Throwable ignored) {}
    }

    /** 动态取色：采样底栏下边缘颜色，填充抬高后下方那条导航区域。 */
    private void fillNavStripWithSampledColor(Window w, int nav) {
        try {
            View decor = w.getDecorView();
            if (decor == null || decor.getWidth() == 0 || decor.getHeight() == 0) return;
            int color = appNavColor;
            if (color == 0) {
                int cur = w.getNavigationBarColor();
                if (Color.alpha(cur) > 200) color = cur;
            }
            if (color == 0) color = sampleBottomBarColor(decor, nav);
            if (color == 0) return;
            // 只填导航栏区域，绝不改 decor/content 背景（会盖掉 App 主题色）
            w.setNavigationBarColor(color);
            // 系统不一定画导航栏底色，再在 decor 底部垫一条等高色带兜底
            if (nav > 0 && decor instanceof android.widget.FrameLayout) {
                android.widget.FrameLayout frame = (android.widget.FrameLayout) decor;
                View strip = frame.findViewWithTag("gesturebar-strip");
                if (strip == null) {
                    strip = new View(decor.getContext());
                    strip.setTag("gesturebar-strip");
                    android.widget.FrameLayout.LayoutParams lp =
                            new android.widget.FrameLayout.LayoutParams(
                                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT, nav);
                    lp.gravity = android.view.Gravity.BOTTOM;
                    strip.setLayoutParams(lp);
                    frame.addView(strip);
                }
                strip.setBackgroundColor(color);
                strip.bringToFront();
            }
            log(Log.INFO, TAG, "fill mode=" + mode() + " appNav=#"
                    + Integer.toHexString(appNavColor) + " color=#"
                    + Integer.toHexString(color) + " nav=" + nav);
            // 按颜色深浅切小白条图标深浅
            double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color)
                    + 0.114 * Color.blue(color)) / 255.0;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = decor.getWindowInsetsController();
                if (c != null) {
                    c.setSystemBarsAppearance(
                            lum > 0.6 ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "dynamic color fill failed", t);
        }
    }

    private int sampleBottomBarColor(View decor, int nav) {
        int scale = 4;
        int bw = Math.max(1, decor.getWidth() / scale);
        // 只画底部一条区域（导航栏高度 + 上方 24dp），实时采样不拖慢 App
        int region = nav + (int) (24 * decor.getResources().getDisplayMetrics().density);
        int bh = Math.max(1, region / scale);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                bw, bh, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
        canvas.scale(1f / scale, 1f / scale);
        canvas.translate(0, -(decor.getHeight() - region));
        decor.draw(canvas);
        // 采样带：紧贴小白条上方约 10dp 取主色——底栏下边缘/内容底色，
        // 带太高会把图标文字和主题图上部算进来，颜色发脏
        int yBottom = bh - Math.max(1, nav / scale) - 2;
        if (yBottom < 0) yBottom = bh - 2;
        int band = Math.max(2, (int) (10 * decor.getResources()
                .getDisplayMetrics().density) / scale);
        int yTop = Math.max(0, yBottom - band);
        java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();
        for (int y = yTop; y <= yBottom; y += 2) {
            for (int x = bw / 10; x < bw * 9 / 10; x += 2) {
                int px = bmp.getPixel(x, y);
                if (Color.alpha(px) < 200) continue;
                int key = Color.rgb(Color.red(px) & 0xF8, Color.green(px) & 0xF8,
                        Color.blue(px) & 0xF8);
                Integer c = counts.get(key);
                counts.put(key, c == null ? 1 : c + 1);
            }
        }
        bmp.recycle();
        int best = 0, bestCount = 0;
        for (java.util.Map.Entry<Integer, Integer> e : counts.entrySet()) {
            if (e.getValue() > bestCount) { bestCount = e.getValue(); best = e.getKey(); }
        }
        return best;
    }

    private volatile int appNavColor = 0;
    private volatile int lastPaintedColor = 0;

    /** 记录 App 自己设置的导航栏颜色，取色填充优先用它，比像素采样准。 */
    private void captureNavColor(io.github.libxposed.api.XposedInterface.Chain chain) {
        try {
            int c = (Integer) chain.getArg(0);
            if (Color.alpha(c) > 200) appNavColor = c;
        } catch (Throwable ignored) {}
    }

    private final java.util.Map<Window, Object[]> colorWatchers =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<Window, Object[]>());
    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /** 事件触发取色：页面变更（布局/滚动）时采样一次，不做定时轮询，省电。 */
    private void startColorLoop(final Window w, final int nav) {
        stopColorLoop(w);
        View decor = w.getDecorView();
        if (decor == null) return;
        final int[] lastColor = {0};
        final long[] lastSampleAt = {0};
        final Runnable sample = new Runnable() {
            @Override public void run() {
                // 全面沉浸(1)和抬高内容(3)都要画底部渐隐；
                // 之前这里只放行 3，模式 1 的渐隐代码永远执行不到
                if (mode() != 1 && mode() != 3) return;
                try {
                    View d = w.getDecorView();
                    if (d != null && d.getWidth() > 0) {
                        refreshMode(d.getContext());
                        if (mode() == 3) allowDrawIntoBottomPadding(d, nav, false);
                        // 手动填色优先于动态取色
                        int color = manualColor != 0 ? manualColor
                                : sampleBottomBarColor(d, nav);
                        if (color != 0) {
                            // 每次都重画并置顶：切页时 App 新加的白色内容层
                            // 可能盖住色带，颜色没变也要把色带带回最上层
                            lastColor[0] = color;
                            paintNavStrip(w, d, nav, color);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        };
        // 防抖：连续变更只在停下 200ms 后采一次
        final Runnable debounced = new Runnable() {
            @Override public void run() {
                sample.run();
                // 切页过渡中快速补采两次，动画一结束颜色就跟上，不拖泥带水
                mainHandler.removeCallbacks(sample);
                mainHandler.postDelayed(sample, 250);
                mainHandler.postDelayed(sample, 600);
            }
        };
        android.view.ViewTreeObserver.OnGlobalLayoutListener layoutListener =
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        long now = System.currentTimeMillis();
                        if (now - lastSampleAt[0] >= 50) {
                            lastSampleAt[0] = now;
                            sample.run();
                        }
                        mainHandler.removeCallbacks(debounced);
                        mainHandler.postDelayed(debounced, 80);
                    }
                };
        android.view.ViewTreeObserver.OnScrollChangedListener scrollListener =
                new android.view.ViewTreeObserver.OnScrollChangedListener() {
                    @Override public void onScrollChanged() {
                        mainHandler.removeCallbacks(debounced);
                        mainHandler.postDelayed(debounced, 80);
                    }
                };
        decor.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        decor.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
        colorWatchers.put(w, new Object[]{layoutListener, scrollListener, debounced, sample});
        // 首次进入 + 底栏晚加载兜底各采一次
        mainHandler.post(sample);
        mainHandler.postDelayed(sample, 600);
    }

    private void stopColorLoop(Window w) {
        Object[] watcher = colorWatchers.remove(w);
        if (watcher == null) return;
        mainHandler.removeCallbacks((Runnable) watcher[2]);
        if (watcher.length > 3) mainHandler.removeCallbacks((Runnable) watcher[3]);
        try {
            View decor = w.getDecorView();
            if (decor != null && decor.getViewTreeObserver().isAlive()) {
                decor.getViewTreeObserver().removeOnGlobalLayoutListener(
                        (android.view.ViewTreeObserver.OnGlobalLayoutListener) watcher[0]);
                decor.getViewTreeObserver().removeOnScrollChangedListener(
                        (android.view.ViewTreeObserver.OnScrollChangedListener) watcher[1]);
            }
        } catch (Throwable ignored) {}
    }


    // 渐隐底色用页面明暗决定纯白/纯黑，不用内容取色，避免色块分界
    private int fadeBase(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.5 ? 255 : 0;
    }

    private void raiseBottomBar(View decor, int nav) {
        // 只把贴底的底栏整体上移，内容照常铺满底部滚动
        try {
            java.util.ArrayDeque<View> stack = new java.util.ArrayDeque<>();
            stack.push(decor);
            int[] loc = new int[2];
            while (!stack.isEmpty()) {
                View v = stack.pop();
                if (v != decor && v.getWidth() >= decor.getWidth() * 0.9f
                        && v.getHeight() >= 100 && v.getHeight() <= 280
                        && v.getTranslationY() == 0) {
                    v.getLocationOnScreen(loc);
                    if (loc[1] + v.getHeight() >= decor.getHeight() - 12) {
                        v.setTranslationY(-nav);
                        continue;
                    }
                }
                if (v instanceof android.view.ViewGroup) {
                    android.view.ViewGroup g = (android.view.ViewGroup) v;
                    for (int i = 0; i < g.getChildCount(); i++) stack.push(g.getChildAt(i));
                }
            }
        } catch (Throwable ignored) {}
    }

    private void paintNavStrip(Window w, View decor, int nav, int color) {
        if (mode() == 3 || mode() == 1) {
            // 填充区完全透明：去掉色带，导航栏透明，内容与小白条浑然一体
            w.setNavigationBarColor(Color.TRANSPARENT);
            // 关掉系统给透明导航栏加的黑色对比衬底
            if (Build.VERSION.SDK_INT >= 29) {
                w.setNavigationBarContrastEnforced(false);
            }
            if (decor instanceof android.widget.FrameLayout && nav > 0) {
                // 底部渐隐：取色渐变罩，文字滚到底部淡出，不硬压小白条
                android.widget.FrameLayout frame = (android.widget.FrameLayout) decor;
                View strip = frame.findViewWithTag("gesturebar-strip");
                if (strip == null) {
                    strip = new View(decor.getContext());
                    strip.setTag("gesturebar-strip");
                    frame.addView(strip);
                }
                android.widget.FrameLayout.LayoutParams lp =
                        new android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                nav * 3 / 2);
                lp.gravity = android.view.Gravity.BOTTOM;
                strip.setLayoutParams(lp);
                strip.setVisibility(View.GONE); // 去掉渐隐，只留完全透明
                strip.setClickable(false);
                strip.setFocusable(false);
                android.graphics.drawable.GradientDrawable fade =
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable
                                        .Orientation.TOP_BOTTOM,
                                new int[]{Color.TRANSPARENT,
                                        Color.argb(170, fadeBase(color),
                                                fadeBase(color), fadeBase(color)),
                                        Color.argb(255, fadeBase(color),
                                                fadeBase(color), fadeBase(color))});
                strip.setBackground(fade);
                strip.bringToFront();
            }
            // 顶栏完全不动：不改 AppBar 的 scrollFlags/behavior，恢复 v2.4.024 时 App 自己的固定行为
            // 只有抬高内容模式才上移底栏；全面沉浸底栏保持贴底，只加渐隐
            if (mode() == 3) raiseBottomBar(decor, nav);
            return;
        }
        // 半透明填充：取色带透明度，内容隐约透出，不再是一块实色
        int translucent = Color.argb(170, Color.red(color),
                Color.green(color), Color.blue(color));
        lastPaintedColor = translucent;
        w.setNavigationBarColor(translucent);
        if (nav > 0 && decor instanceof android.widget.FrameLayout) {
            android.widget.FrameLayout frame = (android.widget.FrameLayout) decor;
            View strip = frame.findViewWithTag("gesturebar-strip");
            if (strip == null) {
                strip = new View(decor.getContext());
                strip.setTag("gesturebar-strip");
                android.widget.FrameLayout.LayoutParams lp =
                        new android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, nav);
                lp.gravity = android.view.Gravity.BOTTOM;
                strip.setLayoutParams(lp);
                frame.addView(strip);
            }
            // 镜像内容：把色带上方等高区域翻转贴进色带，视觉上内容延伸到底部
            android.graphics.Bitmap mirror = captureMirror(decor, nav);
            if (mirror != null) {
                android.graphics.drawable.BitmapDrawable bd =
                        new android.graphics.drawable.BitmapDrawable(
                                decor.getResources(), mirror);
                bd.setAlpha(210);
                // 渐变罩：顶部接近取色、向下渐透，分界自然过渡不生硬
                android.graphics.drawable.GradientDrawable fade =
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable
                                        .Orientation.TOP_BOTTOM,
                                new int[]{
                                        Color.argb(235, Color.red(color),
                                                Color.green(color), Color.blue(color)),
                                        Color.argb(90, Color.red(color),
                                                Color.green(color), Color.blue(color)),
                                        Color.argb(35, Color.red(color),
                                                Color.green(color), Color.blue(color))});
                strip.setBackground(new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{bd, fade}));
            } else {
                strip.setBackgroundColor(translucent);
            }
            strip.bringToFront();
        }
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) / 255.0;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = decor.getWindowInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(
                        lum > 0.6 ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }
    }

    private void hideNavBar(Window w) {
        try {
            View decor = w.getDecorView();
            if (decor == null) return;
            WindowInsetsController c = decor.getWindowInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.navigationBars());
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        if (SELF.equals(pkg) || "android".equals(pkg)
                || "com.android.systemui".equals(pkg)) return;
        if (!param.isFirstPackage()) return;

        int installed = 0;
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            hook(onResume).intercept(chain -> {
                Object r = chain.proceed();
                Activity a = (Activity) chain.getThisObject();
                refreshMode(a);
                apply(a.getWindow());
                reportApplied(a);
                return r;
            });
            installed++;

            Method onPause = Activity.class.getDeclaredMethod("onPause");
            hook(onPause).intercept(chain -> {
                stopColorLoop(((Activity) chain.getThisObject()).getWindow());
                return chain.proceed();
            });
            installed++;

            Method onFocus = Activity.class.getDeclaredMethod(
                    "onWindowFocusChanged", boolean.class);
            hook(onFocus).intercept(chain -> {
                Object r = chain.proceed();
                if (Boolean.TRUE.equals(chain.getArg(0))) {
                    Activity a = (Activity) chain.getThisObject();
                refreshMode(a);
                apply(a.getWindow());
                reportApplied(a);
                }
                return r;
            });
            installed++;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "hook Activity failed", t);
        }

        try {
            Class<?> phoneWindow = Class.forName(
                    "com.android.internal.policy.PhoneWindow", false, param.getClassLoader());
            hook(phoneWindow.getDeclaredMethod("setNavigationBarColor", int.class))
                    .intercept(chain -> {
                        // 完全透明方案：所有模式导航栏一律透明，App 自己改色也顶回去
                        if (true)
                            return chain.proceed(new Object[]{Color.TRANSPARENT});
                        // 手动填色是锁定色：App 切页自己改导航栏颜色一律改回手动色，
                        // 从始至终只显示设置的颜色，不随页面变化
                        if (manualColor != 0)
                            return chain.proceed(new Object[]{Color.argb(170,
                                Color.red(manualColor), Color.green(manualColor),
                                Color.blue(manualColor))});
                        // 动态取色时也顶住：App 切页先把导航栏改白是闪白的来源，
                        // 先保持上次填充色，等采样到新页颜色再由模块更新
                        captureNavColor(chain);
                        return chain.proceed(new Object[]{
                                lastPaintedColor != 0 ? lastPaintedColor
                                        : (Integer) chain.getArg(0)});
                    });
            installed++;
            if (Build.VERSION.SDK_INT >= 29) {
                hook(phoneWindow.getDeclaredMethod(
                        "setNavigationBarContrastEnforced", boolean.class))
                        .intercept(chain -> chain.proceed(new Object[]{false}));
                installed++;
            }
            if (Build.VERSION.SDK_INT >= 30) {
                hook(phoneWindow.getDeclaredMethod(
                        "setDecorFitsSystemWindows", boolean.class))
                        .intercept(chain -> chain.proceed(new Object[]{false}));
                installed++;
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "hook PhoneWindow failed", t);
        }

        log(Log.INFO, TAG, pkg + " hooks=" + installed + " mode=" + mode()
                + " api=" + getApiVersion());
    }
}
