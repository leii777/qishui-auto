package com.qishui.auto;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView statusTv;
    private TextView logTv;
    private TextView runStateTv;
    private final Runnable logUpdater = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            ui.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.load(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#F4F6F8"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(40));
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText("汽水自动领奖");
        title.setTextSize(22);
        title.setTextColor(Color.parseColor("#14833D"));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("手机独立运行 · 无需电脑/USB · 离线中文识别 · 只点击真实按钮");
        sub.setTextSize(12);
        sub.setTextColor(Color.GRAY);
        sub.setPadding(0, dp(4), 0, dp(12));
        root.addView(sub);

        statusTv = new TextView(this);
        statusTv.setTextSize(14);
        statusTv.setPadding(dp(12), dp(10), dp(12), dp(10));
        statusTv.setBackground(roundBg("#E8F5E9", 10));
        root.addView(statusTv);

        runStateTv = new TextView(this);
        runStateTv.setTextSize(13);
        runStateTv.setPadding(0, dp(8), 0, dp(4));
        root.addView(runStateTv);

        addSectionLabel(root, "第一步：开启两项系统权限（只需设置一次）");
        Button bA11y = makeButton("① 开启无障碍服务（开启「汽水自动领奖」）", true);
        bA11y.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                Toast.makeText(this, "在列表里找到「汽水自动领奖」并打开开关", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "跳转失败，请到系统设置→无障碍手动开启", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(bA11y);

        Button bOverlay = makeButton("② 开启悬浮窗权限（用于屏幕悬浮球）", true);
        bOverlay.setOnClickListener(v -> {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Intent it = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                    startActivity(it);
                }
            } catch (Exception e) {
                Toast.makeText(this, "请到 设置→应用管理→汽水自动领奖→悬浮窗 开启", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(bOverlay);

        addSectionLabel(root, "第二步：开始 / 停止");
        Button bNav = makeButton("③ 一键去领VIP并自动运行（推荐）", true);
        bNav.setOnClickListener(v -> {
            AutoAccessibilityService svc = AutoAccessibilityService.instance;
            if (svc == null) {
                Toast.makeText(this, "无障碍服务还没连上：请点①开启「汽水自动领奖」", Toast.LENGTH_LONG).show();
                return;
            }
            svc.startNavigation();
        });
        root.addView(bNav);

        Button bStart = makeButton("人已经在广告页了：直接开始自动", false);
        bStart.setOnClickListener(v -> {
            AutoAccessibilityService svc = AutoAccessibilityService.instance;
            if (svc == null) {
                Toast.makeText(this, "无障碍服务还没连上：请点①开启「汽水自动领奖」", Toast.LENGTH_LONG).show();
                return;
            }
            svc.startAuto();
            moveTaskToBack(true);
        });
        root.addView(bStart);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMargins(0, 0, dp(4), 0);
        lp2.setMargins(dp(4), 0, 0, 0);

        Button bBubble = makeButton("悬浮球开关", false);
        bBubble.setLayoutParams(lp1);
        bBubble.setOnClickListener(v -> {
            AutoAccessibilityService svc = AutoAccessibilityService.instance;
            if (svc == null) {
                Toast.makeText(this, "请先开启无障碍服务", Toast.LENGTH_SHORT).show();
                return;
            }
            svc.toggleBubble();
        });
        row.addView(bBubble);

        Button bStop = makeButton("停止运行", false);
        bStop.setLayoutParams(lp2);
        bStop.setOnClickListener(v -> {
            AutoAccessibilityService svc = AutoAccessibilityService.instance;
            if (svc != null) svc.stopAuto();
            else Toast.makeText(this, "当前未在运行", Toast.LENGTH_SHORT).show();
        });
        row.addView(bStop);
        root.addView(row);

        addSectionLabel(root, "选项设置");
        Switch swOcr = new Switch(this);
        swOcr.setText("使用截屏 + 离线 OCR 识别（推荐，同电脑版，不怕弹窗抓不到）");
        swOcr.setTextSize(13);
        swOcr.setChecked(Prefs.useOcr && Build.VERSION.SDK_INT >= 30);
        if (Build.VERSION.SDK_INT < 30) {
            swOcr.setEnabled(false);
            Prefs.useOcr = false;
        }
        swOcr.setOnCheckedChangeListener((b, checked) -> {
            Prefs.useOcr = checked;
            Prefs.save(this);
        });
        root.addView(swOcr);

        Switch swSkip = new Switch(this);
        swSkip.setText("自动点「跳过」按钮（注意：提前跳过可能拿不到奖励，建议关）");
        swSkip.setTextSize(13);
        swSkip.setChecked(Prefs.enableSkip);
        swSkip.setOnCheckedChangeListener((b, checked) -> {
            Prefs.enableSkip = checked;
            Prefs.save(this);
        });
        root.addView(swSkip);

        Switch swMute = new Switch(this);
        swMute.setText("开始时自动静音（停止后自动恢复原音量）");
        swMute.setTextSize(13);
        swMute.setChecked(Prefs.muteOnStart);
        swMute.setOnCheckedChangeListener((b, checked) -> {
            Prefs.muteOnStart = checked;
            Prefs.save(this);
        });
        root.addView(swMute);

        addSectionLabel(root, "使用提示");
        TextView tips = new TextView(this);
        tips.setTextSize(12.5f);
        tips.setTextColor(Color.parseColor("#444444"));
        tips.setLineSpacing(dp(3), 1f);
        tips.setText(
                "· 悬浮球默认在屏幕左侧，不会挡住右上角「领取成功」或中间「领取奖励」。单击开始/停止，拖动可移位，长按收起。\n"
                + "· 运行期间不要锁屏、不要切到别的 App（悬浮球在屏幕上会帮你保持亮屏）。脚本不会自己判断领满，领够后点悬浮球停止。\n"
                + "· 如果「会员页→继续领VIP」页面改版导致自动跳转失败，手动点进广告页，再点悬浮球开始即可。\n"
                + "· 小米/红米若提示「受限设置」无法开无障碍：长按本 App 图标 → 应用信息 → 右上角 ⋮ → 允许受限设置。"
        );
        tips.setPadding(dp(10), dp(8), dp(10), dp(8));
        tips.setBackground(roundBg("#FFFFFF", 10));
        root.addView(tips);

        addSectionLabel(root, "运行日志");
        logTv = new TextView(this);
        logTv.setTextSize(11);
        logTv.setTextColor(Color.parseColor("#C8FFC8"));
        logTv.setPadding(dp(10), dp(10), dp(10), dp(10));
        logTv.setBackground(roundBg("#1E1E1E", 10));
        root.addView(logTv);

        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Prefs.load(this);
        refreshStatus();
        ui.removeCallbacks(logUpdater);
        ui.post(logUpdater);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(logUpdater);
    }

    private void refreshStatus() {
        boolean a11y = AutoAccessibilityService.isServiceEnabled(this) || AutoAccessibilityService.instance != null;
        boolean overlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        statusTv.setText("无障碍服务：" + (a11y ? "已开启 ✔" : "未开启 ✘（点下面①）")
                + "     悬浮窗：" + (overlay ? "已开启 ✔" : "未开启（点下面②）"));

        AutoAccessibilityService svc = AutoAccessibilityService.instance;
        if (svc != null && svc.isRunning()) {
            runStateTv.setText("当前状态：正在自动运行中");
            runStateTv.setTextColor(Color.parseColor("#14833D"));
        } else {
            runStateTv.setText("当前状态：未运行（待机）");
            runStateTv.setTextColor(Color.GRAY);
        }
        if (logTv != null) logTv.setText(LogBus.snapshot());
    }

    private void addSectionLabel(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTextColor(Color.parseColor("#222222"));
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setPadding(0, dp(16), 0, dp(6));
        parent.addView(tv);
    }

    private Button makeButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTextColor(primary ? Color.WHITE : Color.parseColor("#1E1E1E"));
        b.setBackground(roundBg(primary ? "#1DB954" : "#FFFFFF", 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        b.setLayoutParams(lp);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        return b;
    }

    private GradientDrawable roundBg(String colorHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(colorHex));
        gd.setCornerRadius(dp(radiusDp));
        return gd;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
