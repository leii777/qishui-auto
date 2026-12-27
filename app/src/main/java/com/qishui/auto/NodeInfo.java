package com.qishui.auto;

public class NodeInfo {
    public final String text;
    public final int cx, cy, x1, y1, x2, y2;
    public final String source;

    public NodeInfo(String text, int cx, int cy, int x1, int y1, int x2, int y2, String source) {
        this.text = text == null ? "" : text;
        this.cx = cx;
        this.cy = cy;
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
        this.source = source == null ? "" : source;
    }
}
