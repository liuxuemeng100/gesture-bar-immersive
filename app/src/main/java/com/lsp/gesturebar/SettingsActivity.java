package com.lsp.gesturebar;

import android.app.Activity;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public class SettingsActivity extends Activity {

    private PickerView pickerImage;
    private TextView pickerHint;
    private TextView previewBox;
    private android.widget.EditText hexInput;
    private android.graphics.Bitmap pickerBitmap;
    private int sampledColor = 0;
    private View statusDot;
    private TextView statusText;
    private LinearLayout adaptCard;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable statusTicker = new Runnable() {
        @Override public void run() {
            refreshStatus();
            handler.postDelayed(this, 3000);
        }
    };

    private void refreshStatus() {
        if (statusText == null) return;
        // 只认本次开机、且本版模块安装之后报到的记录，旧记录不算已生效
        long bootAt = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime();
        long updatedAt = 0;
        try {
            updatedAt = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
        } catch (Throwable ignored) {}
        long freshAfter = Math.max(bootAt, updatedAt);
        java.util.Map<String, ?> allReports =
                getSharedPreferences("reports", MODE_PRIVATE).getAll();
        java.util.LinkedHashSet<String> reports = new java.util.LinkedHashSet<>();
        for (java.util.Map.Entry<String, ?> e : allReports.entrySet()) {
            if (e.getValue() instanceof Number
                    && ((Number) e.getValue()).longValue() >= freshAfter) {
                reports.add(e.getKey());
            }
        }
        java.util.LinkedHashSet<String> pkgs = new java.util.LinkedHashSet<>();
        if (service != null) {
            try {
                java.util.List<String> scope = service.getScope();
                pkgs.addAll(scope);
                // 记住作用域，之后服务连不上时也能列出没报到的 App
                getSharedPreferences("scope", MODE_PRIVATE).edit()
                        .putStringSet("pkgs", new java.util.LinkedHashSet<>(scope)).commit();
            } catch (Throwable ignored) {}
        }
        if (pkgs.isEmpty()) {
            pkgs.addAll(getSharedPreferences("scope", MODE_PRIVATE)
                    .getStringSet("pkgs", java.util.Collections.<String>emptySet()));
        }
        pkgs.addAll(reports);
        boolean connected = service != null || !reports.isEmpty();
        android.graphics.drawable.GradientDrawable dot =
                new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(connected ? 0xFF22AA5A : 0xFFE6463C);
        statusDot.setBackground(dot);
        statusText.setText(connected ? "LSPosed 服务已连接" : "无法连接 LSPosed 服务");
        adaptCard.removeAllViews();
        if (pkgs.isEmpty()) {
            adaptCard.addView(text("暂无适配记录，打开作用域里的 App 后回来查看", 14, SUB, false));
            return;
        }
        boolean first = true;
        for (String pkg : pkgs) {
            if (!first) {
                View line = new View(this);
                line.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1));
                line.setBackgroundColor(0xFFE6E7EC);
                adaptCard.addView(line);
            }
            first = false;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, dp(10));
            boolean ok = reports.contains(pkg);
            final String fpkg = pkg;
            int manual = getSharedPreferences("manual_colors", MODE_PRIVATE)
                    .getInt(pkg, 0);
            TextView name = text(appLabel(pkg), 16, TEXT, true);
            row.addView(name);
            TextView state = text(ok
                    ? (manual != 0 ? "（手动取色已生效）" : "（自动取色已生效）")
                    : "（无法生效）", 14,
                    ok ? 0xFF22AA5A : 0xFFE6463C, true);
            state.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(state);
            View swatch = new View(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(20), dp(20));
            slp.leftMargin = dp(14);
            swatch.setLayoutParams(slp);
            android.graphics.drawable.GradientDrawable sd =
                    new android.graphics.drawable.GradientDrawable();
            sd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            sd.setColor(manual != 0 ? manual : 0xFFFFFFFF);
            sd.setStroke(dp(1), 0xFFC8C8CD);
            swatch.setBackground(sd);
            row.addView(swatch);
            TextView manualBtn = text("手动填色", 14, BLUE, true);
            manualBtn.setPadding(dp(6), dp(6), 0, dp(6));
            manualBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showColorPicker(fpkg); }
            });
            row.addView(manualBtn);
            adaptCard.addView(row);
            // 单独模式：优先级高于全局模式
            LinearLayout chips = new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            chips.setPadding(0, 0, 0, dp(10));
            TextView chipsLabel = text("单独模式：", 13, SUB, false);
            chipsLabel.setPadding(0, dp(6), dp(4), dp(6));
            chips.addView(chipsLabel);
            int perApp = getSharedPreferences("app_modes", MODE_PRIVATE)
                    .getInt(pkg, 0);
            String[] labels = {"跟随全局", "全面沉浸", "隐藏小白条", "抬高内容"};
            for (int i = 0; i < labels.length; i++) {
                final int value = i;
                TextView chip = text(labels[i], 13,
                        perApp == i ? 0xFFFFFFFF : TEXT, perApp == i);
                chip.setPadding(dp(10), dp(6), dp(10), dp(6));
                android.graphics.drawable.GradientDrawable bg =
                        new android.graphics.drawable.GradientDrawable();
                bg.setCornerRadius(dp(16));
                bg.setColor(perApp == i ? BLUE : 0xFFEEEFF3);
                chip.setBackground(bg);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(6);
                chip.setLayoutParams(clp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        getSharedPreferences("app_modes", MODE_PRIVATE).edit()
                                .putInt(fpkg, value).apply();
                        refreshStatus();
                    }
                });
                chips.addView(chip);
            }
            adaptCard.addView(chips);
        }
    }

    /** 图片取色视图：双指/按钮缩放、平移、十字指示器拖动取色。 */
    private class PickerView extends android.widget.ImageView {
        private final android.graphics.Matrix baseMatrix = new android.graphics.Matrix();
        private final android.graphics.Matrix userMatrix = new android.graphics.Matrix();
        private float crossX = -1, crossY = -1;
        private float lastX, lastY;
        private boolean draggingCross = false;
        private float userScale = 1f;
        private final android.view.ScaleGestureDetector scaleDetector =
                new android.view.ScaleGestureDetector(getContext(),
                        new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            @Override
                            public boolean onScale(android.view.ScaleGestureDetector d) {
                                zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                                return true;
                            }
                        });

        PickerView(android.content.Context ctx) {
            super(ctx);
            setScaleType(ScaleType.MATRIX);
        }

        void setBitmap(android.graphics.Bitmap bmp) {
            setImageBitmap(bmp);
            userMatrix.reset();
            userScale = 1f;
            crossX = -1;
            computeBase();
            applyMatrix();
            post(new Runnable() {
                @Override public void run() {
                    if (crossX < 0) {
                        crossX = getWidth() / 2f;
                        crossY = getHeight() * 0.8f;
                    }
                    sampleCross();
                    invalidate();
                }
            });
        }

        private void computeBase() {
            if (pickerBitmap == null || getWidth() == 0) return;
            float scale = Math.min((float) getWidth() / pickerBitmap.getWidth(),
                    (float) getHeight() / pickerBitmap.getHeight());
            float dx = (getWidth() - pickerBitmap.getWidth() * scale) / 2f;
            float dy = (getHeight() - pickerBitmap.getHeight() * scale) / 2f;
            baseMatrix.setScale(scale, scale);
            baseMatrix.postTranslate(dx, dy);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            computeBase();
            applyMatrix();
        }

        private void applyMatrix() {
            android.graphics.Matrix m = new android.graphics.Matrix(baseMatrix);
            m.postConcat(userMatrix);
            setImageMatrix(m);
        }

        void zoomBy(float factor, float cx, float cy) {
            float target = Math.max(1f, Math.min(6f, userScale * factor));
            float real = target / userScale;
            userScale = target;
            if (userScale == 1f) userMatrix.reset();
            else userMatrix.postScale(real, real, cx, cy);
            applyMatrix();
            sampleCross();
        }

        void sampleCross() {
            if (pickerBitmap == null || crossX < 0) return;
            android.graphics.Matrix combined = new android.graphics.Matrix(baseMatrix);
            combined.postConcat(userMatrix);
            android.graphics.Matrix inverse = new android.graphics.Matrix();
            if (!combined.invert(inverse)) return;
            float[] pts = {crossX, crossY};
            inverse.mapPoints(pts);
            int bx = (int) pts[0], by = (int) pts[1];
            if (bx < 0 || by < 0 || bx >= pickerBitmap.getWidth()
                    || by >= pickerBitmap.getHeight()) return;
            updateSampledColor(pickerBitmap.getPixel(bx, by) | 0xFF000000);
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (pickerBitmap == null) {
                if (e.getAction() == android.view.MotionEvent.ACTION_UP) {
                    android.content.Intent intent = new android.content.Intent(
                            android.content.Intent.ACTION_GET_CONTENT);
                    intent.setType("image/*");
                    startActivityForResult(intent, 1001);
                }
                return true;
            }
            scaleDetector.onTouchEvent(e);
            if (scaleDetector.isInProgress()) return true;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    lastX = e.getX(); lastY = e.getY();
                    draggingCross = Math.hypot(e.getX() - crossX, e.getY() - crossY) < dp(60);
                    if (!draggingCross && userScale <= 1f) {
                        crossX = e.getX(); crossY = e.getY();
                        draggingCross = true;
                        sampleCross();
                        invalidate();
                    }
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (draggingCross) {
                        crossX = Math.max(0, Math.min(getWidth(), e.getX()));
                        crossY = Math.max(0, Math.min(getHeight(), e.getY()));
                        sampleCross();
                    } else if (userScale > 1f) {
                        userMatrix.postTranslate(e.getX() - lastX, e.getY() - lastY);
                        applyMatrix();
                        sampleCross();
                    }
                    lastX = e.getX(); lastY = e.getY();
                    invalidate();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    draggingCross = false;
                    break;
            }
            return true;
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (pickerBitmap == null || crossX < 0) return;
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            float r = dp(34);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(dp(7));
            paint.setColor(0xFF5A5A5A);
            canvas.drawCircle(crossX, crossY, r, paint);
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(0xFFBEBEC3);
            canvas.drawCircle(crossX, crossY, r + dp(4), paint);
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(0xFF5A5A5A);
            canvas.drawLine(crossX - r, crossY, crossX + r, crossY, paint);
            canvas.drawLine(crossX, crossY - r, crossX, crossY + r, paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(0xFFE6463C);
            canvas.drawCircle(crossX, crossY, dp(3), paint);
        }
    }

    private void showColorPicker(final String pkg) {
        final android.app.AlertDialog[] holder = new android.app.AlertDialog[1];
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView dialogTitle = text(appLabel(pkg) + " · 手动填色", 18, TEXT, true);
        dialogTitle.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(dialogTitle);
        TextView closeBtn = text("\u00D7", 22, SUB, false);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        android.graphics.drawable.GradientDrawable closeBg =
                new android.graphics.drawable.GradientDrawable();
        closeBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        closeBg.setColor(0xFFF1F2F7);
        closeBtn.setBackground(closeBg);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (holder[0] != null) holder[0].dismiss();
            }
        });
        titleRow.addView(closeBtn);
        box.addView(titleRow);

        // 图片取色区：点选截图，手指点/拖实时采样
        android.widget.FrameLayout imageFrame = new android.widget.FrameLayout(this);
        LinearLayout.LayoutParams iflp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(240));
        iflp.topMargin = dp(16);
        imageFrame.setLayoutParams(iflp);
        android.graphics.drawable.GradientDrawable frameBg =
                new android.graphics.drawable.GradientDrawable();
        frameBg.setColor(0xFFF5F5F7);
        frameBg.setCornerRadius(dp(14));
        frameBg.setStroke(dp(1), 0xFFD2D2D7);
        imageFrame.setBackground(frameBg);
        pickerImage = new PickerView(this);
        pickerImage.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        imageFrame.addView(pickerImage);
        pickerHint = text("点这里选择 App 截图\n选好后点图片任意位置取色", 15, SUB, false);
        pickerHint.setGravity(Gravity.CENTER);
        pickerHint.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        imageFrame.addView(pickerHint);
        pickerBitmap = null;
        sampledColor = 0;
        // 右下角放大/缩小按钮
        LinearLayout zoomRow = new LinearLayout(this);
        zoomRow.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.FrameLayout.LayoutParams zlp =
                new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
        zlp.gravity = Gravity.BOTTOM | Gravity.END;
        zlp.rightMargin = dp(10);
        zlp.bottomMargin = dp(10);
        zoomRow.setLayoutParams(zlp);
        for (final float factor : new float[]{0.8f, 1.25f}) {
            TextView zb = text(factor < 1 ? "−" : "+", 20, TEXT, true);
            zb.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams zblp = new LinearLayout.LayoutParams(dp(42), dp(42));
            zblp.leftMargin = dp(8);
            zb.setLayoutParams(zblp);
            zb.setBackground(roundedBox(0xFFFFFFFF));
            zb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (pickerImage != null) {
                        pickerImage.zoomBy(factor,
                                pickerImage.getWidth() / 2f, pickerImage.getHeight() / 2f);
                    }
                }
            });
            zoomRow.addView(zb);
        }
        imageFrame.addView(zoomRow);
        box.addView(imageFrame);

        // 左：色值预览方框（实时） 右：确认当前取色（同样式，文字居中）
        LinearLayout sampleRow = new LinearLayout(this);
        sampleRow.setOrientation(LinearLayout.HORIZONTAL);
        sampleRow.setPadding(0, dp(14), 0, 0);
        previewBox = text("未取色", 15, SUB, true);
        previewBox.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        plp.rightMargin = dp(10);
        previewBox.setLayoutParams(plp);
        previewBox.setBackground(roundedBox(0xFFFFFFFF));
        sampleRow.addView(previewBox);
        TextView confirmBtn = text("确认当前取色", 15, 0xFFFFFFFF, true);
        confirmBtn.setGravity(Gravity.CENTER);
        confirmBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(48), 1f));
        confirmBtn.setBackground(roundedBox(BLUE));
        confirmBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (sampledColor != 0 && hexInput != null) {
                    hexInput.setText(String.format("#%06X", sampledColor & 0xFFFFFF));
                }
            }
        });
        sampleRow.addView(confirmBtn);
        box.addView(sampleRow);

        TextView hexLabel = text("自定义颜色（十六进制）", 14, SUB, false);
        hexLabel.setPadding(0, dp(20), 0, dp(8));
        box.addView(hexLabel);
        LinearLayout hexRow = new LinearLayout(this);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);
        final android.widget.EditText hex = new android.widget.EditText(this);
        hexInput = hex;
        hex.setHint("#FCD6E2");
        hex.setHintTextColor(0xFFCDCED4);
        hex.setSingleLine(true);
        hex.setFocusable(true);
        hex.setFocusableInTouchMode(true);
        hex.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        hexRow.addView(hex);
        TextView applyBtn = text("应用", 16, BLUE, true);
        applyBtn.setPadding(dp(16), dp(10), dp(4), dp(10));
        applyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    String t = hex.getText().toString().trim();
                    if (!t.startsWith("#")) t = "#" + t;
                    saveManualColor(pkg, android.graphics.Color.parseColor(t));
                    if (holder[0] != null) holder[0].dismiss();
                } catch (Throwable ignored) {
                    hex.setError("颜色格式不对，如 #FCD6E2");
                }
            }
        });
        hexRow.addView(applyBtn);
        box.addView(hexRow);
        TextView clearBtn = text("清除手动色（恢复自动取色）", 15, 0xFFE6463C, true);
        clearBtn.setPadding(0, dp(22), 0, dp(4));
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                getSharedPreferences("manual_colors", MODE_PRIVATE)
                        .edit().remove(pkg).commit();
                refreshStatus();
                if (holder[0] != null) holder[0].dismiss();
            }
        });
        box.addView(clearBtn);
        ScrollView scrollBox = new ScrollView(this);
        scrollBox.addView(box);
        holder[0] = new android.app.AlertDialog.Builder(this).setView(scrollBox).create();
        holder[0].show();
    }

    private android.graphics.drawable.GradientDrawable roundedBox(int color) {
        android.graphics.drawable.GradientDrawable gd =
                new android.graphics.drawable.GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(dp(12));
        gd.setStroke(dp(1), 0xFFC8C8CD);
        return gd;
    }

    private void updateSampledColor(int color) {
        sampledColor = color;
        if (previewBox != null) {
            previewBox.setBackground(roundedBox(sampledColor));
            previewBox.setText(String.format("#%06X", sampledColor & 0xFFFFFF));
            double lum = (0.299 * android.graphics.Color.red(sampledColor)
                    + 0.587 * android.graphics.Color.green(sampledColor)
                    + 0.114 * android.graphics.Color.blue(sampledColor)) / 255.0;
            previewBox.setTextColor(lum > 0.6 ? TEXT : 0xFFFFFFFF);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 1001 || resultCode != RESULT_OK || data == null
                || data.getData() == null) return;
        try {
            java.io.InputStream in = getContentResolver().openInputStream(data.getData());
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in);
            if (in != null) in.close();
            if (bmp == null) return;
            if (bmp.getWidth() > 1080) {
                int h = bmp.getHeight() * 1080 / bmp.getWidth();
                bmp = android.graphics.Bitmap.createScaledBitmap(bmp, 1080, h, true);
            }
            pickerBitmap = bmp;
            if (pickerImage != null) pickerImage.setBitmap(bmp);
            if (pickerHint != null) pickerHint.setVisibility(View.GONE);
        } catch (Throwable ignored) {}
    }

    private void saveManualColor(String pkg, int color) {
        getSharedPreferences("manual_colors", MODE_PRIVATE)
                .edit().putInt(pkg, color).commit();
        refreshStatus();
    }

    private String appLabel(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        handler.removeCallbacks(statusTicker);
        handler.post(statusTicker);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(statusTicker);
        super.onPause();
    }


    private static final int BG = Color.rgb(241, 242, 247);
    private static final int CARD = Color.WHITE;
    private static final int BLUE = Color.rgb(59, 116, 246);
    private static final int BLUE_BG = Color.rgb(221, 231, 253);
    private static final int TEXT = Color.rgb(25, 25, 30);
    private static final int SUB = Color.rgb(120, 122, 130);

    private SharedPreferences local;
    private XposedService service;
    private RadioButton[] modeRadios = new RadioButton[4];

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable cardBg(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(22));
        return d;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card(int bg) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(cardBg(bg));
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView groupLabel(String s) {
        TextView t = text(s, 15, SUB, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(10);
        lp.leftMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    private int currentMode() {
        int m = local.getInt("mode", 1);
        return m >= 1 && m <= 3 ? m : 1;
    }

    private void saveMode(int mode) {
        local.edit().putInt("mode", mode).commit();
        if (service != null) {
            try {
                service.getRemotePreferences("config").edit().putInt("mode", mode).commit();
            } catch (Throwable ignored) {}
        }
        refreshRadios();
    }

    private void refreshRadios() {
        int cur = currentMode();
        for (int i = 1; i <= 3; i++) {
            if (modeRadios[i] != null) modeRadios[i].setChecked(i == cur);
        }
    }

    private View modeCard(final int mode, String title, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(cardBg(CARD));
        row.setPadding(dp(20), dp(18), dp(16), dp(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        row.setLayoutParams(lp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(text(title, 18, TEXT, true));
        TextView d = text(desc, 14, SUB, false);
        d.setPadding(0, dp(4), dp(8), 0);
        texts.addView(d);
        row.addView(texts);

        RadioButton rb = new RadioButton(this);
        rb.setButtonTintList(ColorStateList.valueOf(BLUE));
        rb.setClickable(false);
        modeRadios[mode] = rb;
        row.addView(rb);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveMode(mode); }
        });
        return row;
    }

    private void showSettingsMenu(View anchor) {
        final ComponentName alias = new ComponentName(this, "com.lsp.gesturebar.LauncherAlias");
        boolean hidden = getPackageManager().getComponentEnabledSetting(alias)
                == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        android.widget.PopupMenu menu = new android.widget.PopupMenu(this, anchor);
        android.view.MenuItem item = menu.getMenu().add(0, 1, 0, "隐藏桌面图标");
        item.setCheckable(true);
        item.setChecked(hidden);
        menu.setOnMenuItemClickListener(new android.widget.PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem mi) {
                boolean nowHidden = getPackageManager().getComponentEnabledSetting(alias)
                        == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
                getPackageManager().setComponentEnabledSetting(alias,
                        nowHidden ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
                return true;
            }
        });
        menu.show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 状态栏沉浸：透明底 + 深色图标，内容避开状态栏高度
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        local = getSharedPreferences("config", MODE_PRIVATE);
        if (local.getInt("mode", 1) == 0) local.edit().putInt("mode", 1).commit();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int statusBarH = 0;
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) statusBarH = getResources().getDimensionPixelSize(resId);
        root.setPadding(dp(18), statusBarH + dp(16), dp(18), dp(28));
        scroll.addView(root);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("小白条沉浸适配 v2.5.030", 22, TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);
        View gear = new View(this) {
            @Override protected void onDraw(android.graphics.Canvas c) {
                super.onDraw(c);
                android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                float cx = getWidth() / 2f, cy = getHeight() / 2f;
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(cx, cy, dp(17), paint);
                paint.setColor(0xFF19191E);
                float r = dp(2.4f), gap = dp(8);
                c.drawCircle(cx - gap, cy, r, paint);
                c.drawCircle(cx, cy, r, paint);
                c.drawCircle(cx + gap, cy, r, paint);
            }
        };
        gear.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSettingsMenu(v); }
        });
        titleRow.addView(gear);
        root.addView(titleRow);
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(20)));
        root.addView(spacer);

        // 状态卡
        LinearLayout info = card(CARD);
        LinearLayout infoRow = new LinearLayout(this);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        statusDot.setLayoutParams(new LinearLayout.LayoutParams(dp(10), dp(10)));
        infoRow.addView(statusDot);
        statusText = text("正在验证适配状态…", 16, SUB, false);
        statusText.setPadding(dp(8), 0, 0, 0);
        statusText.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        infoRow.addView(statusText);
        TextView badge = text("API 102", 13, BLUE, false);
        badge.setBackground(cardBg(BLUE_BG));
        badge.setPadding(dp(12), dp(4), dp(12), dp(4));
        infoRow.addView(badge);
        info.addView(infoRow);
        root.addView(info);

        // 说明卡（蓝色底，仿参考图总闸卡）
        LinearLayout tip = card(BLUE_BG);
        tip.addView(text("使用说明", 18, TEXT, true));
        TextView tipDesc = text("在 LSPosed 里启用本模块，作用域勾选要适配的 App（如哔哩哔哩），强停重开那个 App 生效。改完模式同样需要强停重开目标 App。请给本 App 开启自启动。",
                14, SUB, false);
        tipDesc.setPadding(0, dp(4), 0, 0);
        tip.addView(tipDesc);
        root.addView(tip);

        root.addView(groupLabel("沉浸模式"));
        root.addView(modeCard(1, "全面沉浸",
                "内容铺满到屏幕底部，小白条浮在底栏上"));
        root.addView(modeCard(2, "全面沉浸 + 隐藏小白条",
                "小白条平时不显示、上滑短暂出现，不遮挡底栏文字"));
        root.addView(modeCard(3, "全面沉浸 + 抬高内容",
                "底栏上移避开小白条，下方区域自动取底栏颜色填充"));

        root.addView(groupLabel("适配状态"));
        adaptCard = card(CARD);
        root.addView(adaptCard);



        setContentView(scroll);
        refreshRadios();

        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService s) {
                service = s;
                try {
                    // 把本地模式同步到远程配置，hook 进程读的是远程配置
                    s.getRemotePreferences("config").edit()
                            .putInt("mode", currentMode()).commit();
                    runOnUiThread(new Runnable() { @Override public void run() { refreshStatus(); } });
                } catch (Throwable ignored) {}
            }

            @Override
            public void onServiceDied(XposedService s) {
                service = null;
                runOnUiThread(new Runnable() { @Override public void run() { refreshStatus(); } });
            }
        });
    }
}
