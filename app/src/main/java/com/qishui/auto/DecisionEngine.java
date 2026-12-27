package com.qishui.auto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 规则引擎：完整移植自电脑版 qishui_auto.py 的匹配与优先级逻辑。
 */
public class DecisionEngine {

    public static final List<String> REWARD_TARGETS = Arrays.asList("领取奖励", "继续观看");
    public static final List<String> CLOSE_TARGETS = Arrays.asList("领取成功", "退出不看了");
    public static final List<String> SKIP_TARGETS = Arrays.asList("跳过广告", "跳过", "关闭广告");

    public static final List<String> TITLE_KEYWORDS = Arrays.asList("秒", "解锁", "后可领取", "第");
    public static final List<String> STUCK_AD_WORDS = Arrays.asList("广告", "直播", "领取", "观看", "奖励", "秒");
    public static final List<String> CENTER_TARGETS = Arrays.asList("领取奖励", "继续观看");

    private static final Map<String, float[]> ROI = new HashMap<>();
    static {
        ROI.put("领取奖励", new float[]{0.20f, 0.80f, 0.30f, 0.78f});
        ROI.put("继续观看", new float[]{0.20f, 0.80f, 0.30f, 0.78f});
        ROI.put("领取成功", new float[]{0.55f, 1.00f, 0.00f, 0.20f});
        ROI.put("退出不看了", new float[]{0.00f, 1.00f, 0.80f, 1.00f});
        ROI.put("跳过广告", new float[]{0.55f, 1.00f, 0.00f, 0.20f});
        ROI.put("跳过", new float[]{0.55f, 1.00f, 0.00f, 0.20f});
        ROI.put("关闭广告", new float[]{0.55f, 1.00f, 0.00f, 0.20f});
    }

    private static final Pattern TAIL_RE = Pattern.compile("[×xX✕✖·•|丨\\[\\]【】()（）\\d:：，,。.]+$");
    private static final Pattern HEAD_RE = Pattern.compile("^[×xX✕✖·•|丨]+");
    private static final Pattern LIVE_ENTER_RE = Pattern.compile("\\d+\\s*[秒sSｓＳ]\\s*后");

    public static class Hit {
        public final String target;
        public final String label;
        public final int x;
        public final int y;

        public Hit(String target, String label, int x, int y) {
            this.target = target;
            this.label = label;
            this.x = x;
            this.y = y;
        }
    }

    public static String normalizeText(String s) {
        if (s == null) return "";
        String out = s.trim().replace(" ", "").replace("\u3000", "");
        out = TAIL_RE.matcher(out).replaceAll("");
        out = HEAD_RE.matcher(out).replaceAll("");
        out = out.replace("领収", "领取").replace("领职", "领取").replace("领敢", "领取");
        out = out.replace("奨", "奖").replace("奬", "奖").replace("勵", "励");
        return out;
    }

    public static boolean textMatch(String recognized, String target) {
        String a = normalizeText(recognized);
        String b = normalizeText(target);
        if (a.isEmpty()) return false;
        for (String k : TITLE_KEYWORDS) {
            if (a.contains(k)) return false;
        }
        if (a.equals(b) || a.contains(b)) return true;
        if (a.length() >= 3 && b.contains(a)) return true;
        int hit = 0;
        for (int i = 0; i < b.length(); i++) {
            char ch = b.charAt(i);
            if (a.indexOf(ch) >= 0) hit++;
        }
        return hit >= Math.max(2, b.length() - 1);
    }

    public static boolean inRoi(int cx, int cy, int sw, int sh, String target) {
        float[] r = ROI.get(target);
        if (r == null) return cx >= 0 && cx <= sw && cy >= 0 && cy <= sh;
        return r[0] * sw <= cx && cx <= r[1] * sw && r[2] * sh <= cy && cy <= r[3] * sh;
    }

    private static boolean sameRow(NodeInfo a, NodeInfo b) {
        if (a.y1 <= b.y2 && b.y1 <= a.y2) return true;
        return Math.abs(a.cy - b.cy) <= 60;
    }

    /** 「X秒后进入直播间 [取消]」优先拦截 */
    public static Hit findLiveEnterCancel(List<NodeInfo> nodes) {
        if (nodes == null || nodes.isEmpty()) return null;
        List<NodeInfo> countdowns = new ArrayList<>();
        List<NodeInfo> enters = new ArrayList<>();
        for (NodeInfo n : nodes) {
            if (LIVE_ENTER_RE.matcher(n.text).find()) countdowns.add(n);
            if (n.text.contains("进入直播间")) enters.add(n);
        }
        if (countdowns.isEmpty() || enters.isEmpty()) return null;

        boolean ok = false;
        for (NodeInfo c : countdowns) {
            if (c.text.contains("进入直播间")) {
                ok = true;
                break;
            }
        }
        if (!ok) {
            outer:
            for (NodeInfo c : countdowns) {
                for (NodeInfo e : enters) {
                    if (sameRow(c, e)) {
                        ok = true;
                        break outer;
                    }
                }
            }
        }
        if (!ok) return null;

        for (NodeInfo n : nodes) {
            if ("取消".equals(normalizeText(n.text))) {
                return new Hit("取消", n.text, n.cx, n.cy);
            }
        }
        for (NodeInfo n : nodes) {
            String lbl = normalizeText(n.text);
            if (lbl.contains("取消") && lbl.length() <= 12) {
                int tx = Math.round(n.x2 - (n.x2 - n.x1) * 0.12f);
                return new Hit("取消", n.text, tx, n.cy);
            }
        }
        return null;
    }

    /** 优惠券弹窗判定 */
    public static boolean isCouponDialog(List<NodeInfo> nodes, String[] shownOut) {
        if (nodes == null || nodes.isEmpty()) return false;
        boolean hasBtn = false, hasJq = false, hasGong = false;
        String shown = null;
        for (NodeInfo n : nodes) {
            String t = n.text;
            if (t.contains("开心收下")) {
                hasBtn = true;
                if (shown == null) shown = t;
            }
            if (t.contains("惊喜券")) {
                hasJq = true;
                if (shown == null) shown = t;
            }
            if (t.contains("恭喜")) {
                hasGong = true;
                if (shown == null) shown = t;
            }
        }
        boolean hit = hasBtn || (hasJq && hasGong);
        if (hit && shownOut != null) shownOut[0] = shown == null ? "优惠券" : shown;
        return hit;
    }

    /** 按优先级找最佳可点目标：领奖 > 领取成功/退出不看了 > 跳过 */
    public static Hit findBestTarget(List<NodeInfo> nodes, int sw, int sh, boolean enableSkip) {
        if (nodes == null || nodes.isEmpty()) return null;
        List<String> targets = new ArrayList<>();
        targets.addAll(REWARD_TARGETS);
        targets.addAll(CLOSE_TARGETS);
        if (enableSkip) targets.addAll(SKIP_TARGETS);

        for (final String target : targets) {
            List<NodeInfo> cands = new ArrayList<>();
            for (NodeInfo node : nodes) {
                if (textMatch(node.text, target) && inRoi(node.cx, node.cy, sw, sh, target)) {
                    cands.add(node);
                }
            }
            if (cands.isEmpty()) continue;

            if (CENTER_TARGETS.contains(target)) {
                final float midx = sw * 0.5f, midy = sh * 0.5f;
                cands.sort((a, b) -> {
                    double da = (a.cx - midx) * (a.cx - midx) + (a.cy - midy) * (a.cy - midy);
                    double db = (b.cx - midx) * (b.cx - midx) + (b.cy - midy) * (b.cy - midy);
                    return Double.compare(da, db);
                });
            } else {
                cands.sort((a, b) -> {
                    if (a.cx != b.cx) return Integer.compare(b.cx, a.cx);
                    return Integer.compare(a.cy, b.cy);
                });
            }
            NodeInfo best = cands.get(0);
            return new Hit(target, best.text, best.cx, best.cy);
        }
        return null;
    }

    /** 已在直播间（顶栏「关注」「更多直播」）-> 返回键退出 */
    public static NodeInfo findLiveRoomMarker(List<NodeInfo> nodes, int sh) {
        if (nodes == null) return null;
        for (NodeInfo n : nodes) {
            String lbl = normalizeText(n.text);
            if (("关注".equals(lbl) || "更多直播".equals(lbl)) && n.cy <= sh * 0.25f) {
                return n;
            }
        }
        return null;
    }

    public static String joinTexts(List<NodeInfo> nodes) {
        StringBuilder sb = new StringBuilder();
        if (nodes != null) {
            for (NodeInfo n : nodes) sb.append(n.text).append('\u0001');
        }
        return sb.toString();
    }
}
