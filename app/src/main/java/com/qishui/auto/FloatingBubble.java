package com.qishui.auto;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 屏幕悬浮球：放在屏幕左侧偏上位置（避开右上角「领取成功」与中央领奖按钮）。
 * 单击：开始 / 停止；拖动：移动位置；长按：收起悬浮球。
 */
public class FloatingBubble {
    private WindowManager wm;
    private View root;
    private WindowManager.LayoutParams lp;
    private TextView mainTv, subTv;
    private boolean shown = false;
    private final Handler ui = new Handler(Looper.getMainLooper());

    public void show(final Context ctx, final Runnable onToggle, final Runnable onHide) {
        ui.post(() -> {
            if (shown) return;
            try {
                wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                LinearLayout box = new LinearLayout(ctx);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(dp(ctx, 10), dp(ctx, 6), dp(ctx, 10), dp(ctx, 6));
                box.setGravity(Gravity.CENTER);

                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#CC1E1E1E"));
                bg.setCornerRadius(dp(ctx, 16));
                bg.setStroke(dp(ctx, 1), Color.parseColor("#66FFFFFF"));
                box.setBackground(bg);

                mainTv = new TextView(ctx);
                mainTv.setText("▶ 开始");
                mainTv.setTextColor(Color.WHITE);
                mainTv.setTextSize(13);
                mainTv.setGravity(Gravity.CENTER);

                subTv = new TextView(ctx);
                subTv.setText("点我启动");
                subTv.setTextColor(Color.parseColor("#B8F5C8"));
                subTv.setTextSize(10);
                subTv.setGravity(Gravity.CENTER);

                box.addView(mainTv);
                box.addView(subTv);
                root = box;

                int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE;
                lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.START;
                lp.x = dp(ctx, 6);
                lp.y = dp(ctx, 180);

                box.setOnTouchListener(new View.OnTouchListener() {
                    float downRawX, downRawY;
                    int startX, startY;
                    long downTs;

                    @Override
                    public boolean onTouch(View v, MotionEvent e) {
                        switch (e.getActionMasked()) {
                            case MotionEvent.ACTION_DOWN:
                                downRawX = e.getRawX();
                                downRawY = e.getRawY();
                                startX = lp.x;
                                startY = lp.y;
                                downTs = System.currentTimeMillis();
                                return true;
                            case MotionEvent.ACTION_MOVE:
                                int dx = (int) (e.getRawX() - downRawX);
                                int dy = (int) (e.getRawY() - downRawY);
                                lp.x = startX + dx;
                                lp.y = Math.max(0, startY + dy);
                                try { wm.updateViewLayout(root, lp); } catch (Throwable ignored) {}
                                return true;
                            case MotionEvent.ACTION_UP:
                                int absDx = (int) Math.abs(e.getRawX() - downRawX);
                                int absDy = (int) Math.abs(e.getRawY() - downRawY);
                                long dur = System.currentTimeMillis() - downTs;
                                if (absDx < 12 && absDy < 12) {
                                    if (dur > 650) onHide.run();
                                    else onToggle.run();
                                }
                                return true;
                            default:
                                return false;
                        }
                    }
                });

                wm.addView(root, lp);
                shown = true;
            } catch (Throwable t) {
                LogBus.add("悬浮球显示失败（需开启悬浮窗权限）: " + t.getMessage());
            }
        });
    }

    public void update(final boolean running, final int clickCount, final String status, final boolean keepScreenOn) {
        ui.post(() -> {
            if (!shown || root == null) return;
            try {
                mainTv.setText(running ? "■ 停止" : "▶ 开始");
                String s = (clickCount > 0 ? (clickCount + "次 · ") : "") + (status == null ? "" : status);
                if (s.length() > 10) s = s.substring(0, 10);
                subTv.setText(s.isEmpty() ? (running ? "运行中" : "已暂停") : s);

                int baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                if (keepScreenOn) baseFlags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
                if (lp.flags != baseFlags) {
                    lp.flags = baseFlags;
                    wm.updateViewLayout(root, lp);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    public void hide() {
        ui.post(() -> {
            if (!shown) return;
            try {
                if (root != null) wm.removeView(root);
            } catch (Throwable ignored) {
            }
            shown = false;
            root = null;
        });
    }

    public boolean isShown() {
        return shown;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
