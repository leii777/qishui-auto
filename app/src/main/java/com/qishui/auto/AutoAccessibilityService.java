package com.qishui.auto;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class AutoAccessibilityService extends AccessibilityService {

    public static volatile AutoAccessibilityService instance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> pendingFuture;
    private Executor captureExecutor;
    private OcrHelper ocr;

    private volatile boolean running = false;
    private boolean navMode = false;
    private long navStartTs = 0L;
    private long navDeadline = 0L;
    private long lastNavFallbackTs = 0L;
    private int navFallbackStep = 0;
    private long lastSplashSkipTs = 0L;

    private int clickSeq = 0;
    private int idle = 0;
    private String lastClickTarget = null;
    private int lastClickX = -1, lastClickY = -1;
    private long lastClickTs = 0L;
    private long lastBackTs = 0L;

    private String stuckSig = null;
    private int stuckRounds = 0;
    private long lastStuckBackTs = 0L;
    private long lastTopFallbackTs = 0L;

    private boolean mutedByMe = false;
    private int savedVol = -1;

    private PowerManager.WakeLock wakeLock;
    private final FloatingBubble bubble = new FloatingBubble();
    private String lastStatusText = "待机";

    private static final String[] NAV_TEXT_TARGETS = {
            "继续领VIP", "领VIP", "领免费听", "看广告领", "VIP免费领", "免费领VIP", "领听歌时长", "免费领会员"
    };

    public static boolean isServiceEnabled(Context ctx) {
        String s = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        String full = ctx.getPackageName() + "/" + AutoAccessibilityService.class.getName();
        String shortName = ctx.getPackageName() + "/.AutoAccessibilityService";
        for (String part : s.split(":")) {
            if (part.equalsIgnoreCase(full) || part.equalsIgnoreCase(shortName)) return true;
        }
        return false;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Prefs.load(this);
        scheduler = Executors.newSingleThreadScheduledExecutor();
        captureExecutor = Executors.newSingleThreadExecutor();
        ocr = new OcrHelper();
        recoverStaleVolume();
        LogBus.add("无障碍服务已就绪（离线OCR：" + (Prefs.useOcr && Build.VERSION.SDK_INT >= 30 ? "开" : "关") + "）");
        refreshBubble();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 主动轮询屏幕，不依赖事件推送
    }

    @Override
    public void onInterrupt() {
        LogBus.add("无障碍服务被中断");
    }

    @Override
    public void onDestroy() {
        stopAuto();
        hideBubble();
        if (ocr != null) ocr.close();
        if (scheduler != null) scheduler.shutdownNow();
        instance = null;
        super.onDestroy();
    }

    // ---------------- 对外控制接口 ----------------

    public synchronized boolean isRunning() {
        return running;
    }

    public void startAuto() {
        if (scheduler == null || scheduler.isShutdown()) {
            LogBus.add("服务未就绪，请重新开关一次无障碍服务");
            return;
        }
        synchronized (this) {
            navMode = false;
            if (!running) {
                running = true;
                resetRunState();
                muteOnStart();
                acquireWake();
            }
            lastStatusText = "运行中";
        }
        ensureBubbleShown();
        refreshBubble();
        LogBus.add("开始自动领取：领奖优先，其次领取成功，跳过按钮=" + (Prefs.enableSkip ? "开" : "关"));
        scheduleNext(150L);
    }

    public void startNavigation() {
        if (scheduler == null || scheduler.isShutdown()) {
            LogBus.add("服务未就绪，请先开启无障碍服务");
            return;
        }
        Intent it = getPackageManager().getLaunchIntentForPackage("com.luna.music");
        if (it == null) {
            LogBus.add("未找到汽水音乐（包名 com.luna.music），请确认已安装");
            return;
        }
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(it);
        } catch (Throwable t) {
            LogBus.add("打开汽水音乐失败: " + t.getMessage());
        }
        synchronized (this) {
            long now = System.currentTimeMillis();
            navMode = true;
            navStartTs = now;
            navDeadline = now + 90000L;
            lastNavFallbackTs = 0L;
            navFallbackStep = 0;
            if (!running) {
                running = true;
                resetRunState();
                muteOnStart();
                acquireWake();
            }
            lastStatusText = "跳转中";
        }
        ensureBubbleShown();
        refreshBubble();
        LogBus.add("正在打开汽水音乐并前往领VIP广告页（最长尝试90秒）…");
        scheduleNext(1500L);
    }

    public void stopAuto() {
        boolean wasRunning;
        synchronized (this) {
            wasRunning = running;
            running = false;
            navMode = false;
            if (pendingFuture != null) {
                pendingFuture.cancel(false);
                pendingFuture = null;
            }
        }
        releaseWake();
        unmute();
        lastStatusText = "已停止";
        refreshBubble();
        if (wasRunning) LogBus.add("已停止运行，音量已恢复");
    }

    public void toggleBubble() {
        if (bubble.isShown()) hideBubble();
        else {
            bubble.show(this, () -> {
                if (isRunning()) stopAuto();
                else startAuto();
            }, this::hideBubble);
            refreshBubble();
        }
    }

    private void ensureBubbleShown() {
        if (!bubble.isShown()) {
            try {
                if (Settings.canDrawOverlays(this)) {
                    bubble.show(this, () -> {
                        if (isRunning()) stopAuto();
                        else startAuto();
                    }, this::hideBubble);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public void hideBubble() {
        bubble.hide();
    }

    // ---------------- 主循环 ----------------

    private void resetRunState() {
        idle = 0;
        lastClickTarget = null;
        lastClickTs = 0L;
        resetStuck();
        lastTopFallbackTs = 0L;
    }

    private synchronized void scheduleNext(long delayMs) {
        if (!running || scheduler == null || scheduler.isShutdown()) return;
        try {
            if (pendingFuture != null && !pendingFuture.isDone()) {
                pendingFuture.cancel(false);
            }
            pendingFuture = scheduler.schedule(this::safeTick, delayMs, TimeUnit.MILLISECONDS);
        } catch (Throwable t) {
            LogBus.add("调度异常: " + t.toString());
        }
    }

    private void safeTick() {
        long nextDelay = 1000L;
        try {
            if (!isRunning()) return;
            updateWake();
            int[] wh = screenSize();
            int sw = wh[0], sh = wh[1];

            List<NodeInfo> a11yNodes = null;

            if (navMode) {
                long now = System.currentTimeMillis();
                if (now > navDeadline) {
                    navMode = false;
                    LogBus.add("自动跳转超时，切换到当前屏自动识别");
                } else {
                    a11yNodes = collectAccessibilityNodes();
                    String navRes = runNavigationStep(a11yNodes, sw, sh, now);
                    if ("IN_AD".equals(navRes)) {
                        navMode = false;
                        lastStatusText = "运行中";
                        LogBus.add("已进入广告页，开始循环点击");
                    } else {
                        nextDelay = 1500L;
                        return;
                    }
                }
            }

            List<NodeInfo> nodes = null;
            String src = "a11y";
            Bitmap shot = null;

            if (Prefs.useOcr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                shot = ScreenCapture.captureSync(this, captureExecutor);
                if (shot != null) {
                    ScreenCapture.ScaledImage si = ScreenCapture.downscale(shot, 900);
                    List<NodeInfo> ocrNodes = ocr.recognize(si.bmp, si.scale, 0, 0, "ocr");
                    if (si.bmp != shot) ScreenCapture.recycleQuietly(si.bmp);
                    if (!ocrNodes.isEmpty()) {
                        nodes = ocrNodes;
                        src = "ocr";
                    }
                }
            }

            if (nodes == null) {
                if (a11yNodes == null) a11yNodes = collectAccessibilityNodes();
                nodes = a11yNodes;
                src = "a11y";
            }

            String hit = matchAndClick(nodes, sw, sh, src, shot);
            if (hit != null) {
                idle = 0;
                resetStuck();
                nextDelay = "领取成功".equals(hit) ? 200L : 1050L;
            } else {
                if (checkStuckBack(nodes)) {
                    idle = 0;
                    nextDelay = 1050L;
                } else {
                    if (Prefs.useOcr && idle >= 20 && (System.currentTimeMillis() - lastTopFallbackTs) >= 12000L) {
                        if (DecisionEngine.joinTexts(nodes).contains("广告")) {
                            lastTopFallbackTs = System.currentTimeMillis();
                            Bitmap s2 = shot != null ? shot : ScreenCapture.captureSync(this, captureExecutor);
                            String fb = tryTopPillEnhanced(s2, sw, sh);
                            if (shot == null && s2 != null) ScreenCapture.recycleQuietly(s2);
                            if (fb != null) {
                                idle = 0;
                                resetStuck();
                                nextDelay = 200L;
                                return;
                            }
                        }
                    }
                    idle++;
                    if (idle % 15 == 0) {
                        LogBus.add("等待中…（" + idle + " 轮，广告倒计时中或未出现目标按钮）");
                        lastStatusText = "等待中";
                        refreshBubble();
                    }
                    nextDelay = 900L;
                }
            }
            ScreenCapture.recycleQuietly(shot);
        } catch (Throwable t) {
            LogBus.add("循环异常: " + t.toString());
            nextDelay = 1500L;
        } finally {
            if (isRunning()) scheduleNext(nextDelay);
        }
    }

    // ---------------- 跳转广告页 ----------------

    private String runNavigationStep(List<NodeInfo> nodes, int sw, int sh, long now) {
        String joined = DecisionEngine.joinTexts(nodes);
        if (joined.contains("后可领取") || joined.contains("领取成功") || joined.contains("继续观看")
                || (joined.contains("广告") && joined.contains("领取"))) {
            return "IN_AD";
        }

        // 开屏广告「跳过」按钮（优先文字，其次开屏期右上角坐标兜底）
        for (NodeInfo n : nodes) {
            String t = DecisionEngine.normalizeText(n.text);
            if (t.startsWith("跳过") && t.length() <= 6 && n.cx > sw * 0.5f && n.cy < sh * 0.25f) {
                doTap(n.cx, n.cy, "nav:跳过", n.text);
                lastSplashSkipTs = now;
                return "跳过开屏";
            }
        }
        if (now - navStartTs < 12000L && now - lastSplashSkipTs > 4000L && joined.contains("广告")) {
            doTap((int) (sw * 0.87f), (int) (sh * 0.09f), "nav:开屏坐标", "开屏右上角跳过坐标");
            lastSplashSkipTs = now;
            return "跳过开屏坐标";
        }

        // 会员页按钮文字匹配
        for (String key : NAV_TEXT_TARGETS) {
            for (NodeInfo n : nodes) {
                if (n.text.contains(key) && n.cy > sh * 0.12f && n.cy < sh * 0.88f) {
                    if (doTap(n.cx, n.cy, "nav:" + key, n.text)) {
                        lastStatusText = "点" + key;
                        refreshBubble();
                        return "点击" + key;
                    }
                    return "等待跳转";
                }
            }
        }

        // 底部「会员」tab（y > 85% 的精确文字「会员」）
        for (NodeInfo n : nodes) {
            if ("会员".equals(DecisionEngine.normalizeText(n.text)) && n.cy > sh * 0.85f) {
                if (doTap(n.cx, n.cy, "nav:会员tab", n.text)) {
                    lastStatusText = "点会员tab";
                    refreshBubble();
                    return "点会员tab";
                }
                return "等待会员页";
            }
        }

        // 文字抓不到（例如会员页是自绘渲染）时，按实测比例坐标交替兜底：会员tab → 继续领VIP
        String curPkg = activePackage();
        boolean inQishui = "com.luna.music".equals(curPkg) || curPkg.isEmpty();
        if (inQishui && now - navStartTs > 6000L && now - lastNavFallbackTs > 4500L) {
            lastNavFallbackTs = now;
            if (navFallbackStep % 2 == 0) {
                doTap((int) (sw * 0.70f), (int) (sh * 0.933f), "nav:兜底会员", "会员tab兜底坐标");
            } else {
                doTap((int) (sw * 0.86f), (int) (sh * 0.277f), "nav:兜底VIP", "继续领VIP兜底坐标");
            }
            navFallbackStep++;
        }
        lastStatusText = "跳转中";
        refreshBubble();
        return null;
    }

    // ---------------- 点击决策 ----------------

    private String matchAndClick(List<NodeInfo> nodes, int sw, int sh, String src, Bitmap shot) {
        DecisionEngine.Hit cancel = DecisionEngine.findLiveEnterCancel(nodes);
        if (cancel != null) {
            LogBus.add("  >>> 拦截「进入直播间」，点取消 <- 「" + cancel.label + "」 @(" + cancel.x + "," + cancel.y + ")");
            if (doTap(cancel.x, cancel.y, "取消", cancel.label, shot)) return "取消";
            return null;
        }

        String[] couponShown = new String[1];
        if (DecisionEngine.isCouponDialog(nodes, couponShown)) {
            if (sendBack("优惠券弹窗", couponShown[0])) return "关闭优惠券";
        }

        DecisionEngine.Hit h = DecisionEngine.findBestTarget(nodes, sw, sh, Prefs.enableSkip);
        if (h != null) {
            if (doTap(h.x, h.y, h.target, h.label, shot)) return h.target;
            return null;
        }

        NodeInfo live = DecisionEngine.findLiveRoomMarker(nodes, sh);
        if (live != null) {
            if (sendBack("直播间顶栏", live.text)) return "退出直播间";
        }
        return null;
    }

    private boolean doTap(int x, int y, String targetKey, String label) {
        return doTap(x, y, targetKey, label, null);
    }

    private boolean doTap(int x, int y, String targetKey, String label, Bitmap shot) {
        long now = System.currentTimeMillis();
        if (targetKey.equals(lastClickTarget)
                && Math.abs(x - lastClickX) < 20
                && Math.abs(y - lastClickY) < 20
                && now - lastClickTs < 5000L) {
            return false;
        }
        lastClickTarget = targetKey;
        lastClickX = x;
        lastClickY = y;
        lastClickTs = now;

        clickSeq++;
        lastStatusText = targetKey;
        LogBus.add(">>> 点击 #" + clickSeq + " " + targetKey + " <- 「" + label + "」 @(" + x + "," + y + ")");
        refreshBubble();

        saveDebugShot(shot, clickSeq, targetKey);

        final Path path = new Path();
        path.moveTo(x, y);
        mainHandler.post(() -> {
            try {
                GestureDescription gd = new GestureDescription.Builder()
                        .addStroke(new GestureDescription.StrokeDescription(path, 0L, 90L))
                        .build();
                dispatchGesture(gd, null, null);
            } catch (Throwable t) {
                LogBus.add("手势点击失败: " + t.getMessage());
            }
        });
        return true;
    }

    private void saveDebugShot(Bitmap shot, int seq, String target) {
        if (shot == null) return;
        // 仅保留文件供排查，不频繁写盘：每 10 次或含「成功」时保存？默认不存，保持轻量。
    }

    private boolean sendBack(String reason, String label) {
        long now = System.currentTimeMillis();
        if (now - lastBackTs < 2000L) return false;
        lastBackTs = now;
        LogBus.add(">>> " + reason + "，按返回键 <- 「" + label + "」");
        mainHandler.post(() -> {
            try { performGlobalAction(GLOBAL_ACTION_BACK); } catch (Throwable ignored) {}
        });
        return true;
    }

    private String tryTopPillEnhanced(Bitmap shot, int sw, int sh) {
        if (shot == null) return null;
        int w = shot.getWidth(), h = shot.getHeight();
        int x0 = (int) (w * 0.50f);
        int cw = w - x0;
        int ch = (int) (h * 0.22f);
        if (cw <= 0 || ch <= 0) return null;

        Bitmap crop = null, up = null, enh = null;
        try {
            crop = Bitmap.createBitmap(shot, x0, 0, cw, ch);
            up = Bitmap.createScaledBitmap(crop, cw * 2, ch * 2, true);
            enh = ScreenCapture.enhanceContrast(up);
            Bitmap[] variants = new Bitmap[]{up, enh};
            for (Bitmap v : variants) {
                List<NodeInfo> items = ocr.recognize(v, 0.5f, x0, 0, "ocr-enh");
                for (String target : DecisionEngine.CLOSE_TARGETS) {
                    for (NodeInfo n : items) {
                        if (DecisionEngine.textMatch(n.text, target) && DecisionEngine.inRoi(n.cx, n.cy, sw, sh, target)) {
                            LogBus.add("  >>> 二次增强OCR命中「" + n.text + "」 @(" + n.cx + "," + n.cy + ")");
                            if (doTap(n.cx, n.cy, target, n.text)) return target;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            LogBus.add("增强OCR异常: " + t.getMessage());
        } finally {
            ScreenCapture.recycleQuietly(crop);
            ScreenCapture.recycleQuietly(up);
            ScreenCapture.recycleQuietly(enh);
        }
        return null;
    }

    private void resetStuck() {
        stuckSig = null;
        stuckRounds = 0;
    }

    private boolean checkStuckBack(List<NodeInfo> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            resetStuck();
            return false;
        }
        StringBuilder sb = new StringBuilder();
        for (NodeInfo n : nodes) {
            sb.append(n.text).append('\u0001');
            for (String w : DecisionEngine.STUCK_AD_WORDS) {
                if (n.text.contains(w)) {
                    resetStuck();
                    return false;
                }
            }
        }
        String sig = sb.toString();
        if (sig.equals(stuckSig)) stuckRounds++;
        else {
            stuckSig = sig;
            stuckRounds = 1;
        }
        long now = System.currentTimeMillis();
        if (stuckRounds >= 20 && now - lastStuckBackTs >= 15000L) {
            String first = nodes.get(0).text;
            if (sendBack("防卡死：连续 " + stuckRounds + " 轮画面不变", first)) {
                lastStuckBackTs = now;
                resetStuck();
                return true;
            }
        }
        return false;
    }

    // ---------------- 无障碍节点采集（OCR 失败时的备用通道） ----------------

    private List<NodeInfo> collectAccessibilityNodes() {
        List<NodeInfo> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null || w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
                    AccessibilityNodeInfo root = null;
                    try {
                        root = w.getRoot();
                        if (root == null) continue;
                        CharSequence pkg = root.getPackageName();
                        if (pkg != null && getPackageName().contentEquals(pkg)) continue;
                        walkNode(root, out, seen, 0);
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (out.isEmpty()) {
                AccessibilityNodeInfo active = getRootInActiveWindow();
                if (active != null) {
                    CharSequence pkg = active.getPackageName();
                    if (pkg == null || !getPackageName().contentEquals(pkg)) walkNode(active, out, seen, 0);
                }
            }
        } catch (Throwable t) {
            LogBus.add("读取控件树异常: " + t.getMessage());
        }
        return out;
    }

    private void walkNode(AccessibilityNodeInfo node, List<NodeInfo> out, Set<String> seen, int depth) {
        if (node == null || depth > 30 || out.size() > 1500) return;
        try {
            String t = node.getText() != null ? node.getText().toString().trim() : "";
            if (t.isEmpty() && node.getContentDescription() != null) {
                t = node.getContentDescription().toString().trim();
            }
            if (!t.isEmpty()) {
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                if (r.width() > 0 && r.height() > 0 && node.isVisibleToUser()) {
                    int cx = (r.left + r.right) / 2, cy = (r.top + r.bottom) / 2;
                    String key = t + "@" + (cx / 10) + "," + (cy / 10);
                    if (seen.add(key)) {
                        out.add(new NodeInfo(t, cx, cy, r.left, r.top, r.right, r.bottom, "a11y"));
                    }
                }
            }
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                AccessibilityNodeInfo child = null;
                try {
                    child = node.getChild(i);
                    if (child != null) walkNode(child, out, seen, depth + 1);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private String activePackage() {
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null && r.getPackageName() != null) return r.getPackageName().toString();
        } catch (Throwable ignored) {
        }
        return "";
    }

    @SuppressWarnings("deprecation")
    private int[] screenSize() {
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
            if (dm.widthPixels > 0 && dm.heightPixels > 0) return new int[]{dm.widthPixels, dm.heightPixels};
        } catch (Throwable ignored) {
        }
        return new int[]{1080, 2340};
    }

    private void refreshBubble() {
        int c = clickSeq;
        boolean r = isRunning();
        String s = lastStatusText;
        mainHandler.post(() -> {
            if (bubble.isShown()) bubble.update(r, c, s, r);
        });
    }

    // ---------------- 音量与唤醒锁 ----------------

    private void muteOnStart() {
        if (!Prefs.muteOnStart) return;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (cur == 0) return;
            savedVol = cur;
            Prefs.saveVolume(this, cur);
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
            Thread.sleep(250);
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) != 0) {
                try { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0); } catch (Throwable ignored) {}
            }
            mutedByMe = am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
            if (mutedByMe) LogBus.add("已静音（原音量 " + cur + "，停止时自动恢复）");
            else LogBus.add("自动静音未生效（不影响点击）");
        } catch (Throwable t) {
            LogBus.add("静音失败: " + t.getMessage());
        }
    }

    private void unmute() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int target = savedVol > 0 ? savedVol : Prefs.getSavedVolume(this);
            if (target > 0 && cur == 0) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
                Thread.sleep(150);
                if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                    try { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0); } catch (Throwable ignored) {}
                }
                LogBus.add("已恢复媒体音量");
            }
        } catch (Throwable ignored) {
        }
        mutedByMe = false;
        savedVol = -1;
        Prefs.clearSavedVolume(this);
    }

    private void recoverStaleVolume() {
        try {
            int target = Prefs.getSavedVolume(this);
            if (target <= 0) return;
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                LogBus.add("检测到上次异常退出处于静音，正在恢复音量…");
                unmute();
            } else {
                Prefs.clearSavedVolume(this);
            }
        } catch (Throwable ignored) {
        }
    }

    private void acquireWake() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (wakeLock == null) wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "qishui:auto");
            if (!wakeLock.isHeld()) wakeLock.acquire(10 * 60 * 1000L);
        } catch (Throwable ignored) {
        }
    }

    private void updateWake() {
        try {
            if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire(10 * 60 * 1000L);
        } catch (Throwable ignored) {
        }
    }

    private void releaseWake() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Throwable ignored) {
        }
    }
}
