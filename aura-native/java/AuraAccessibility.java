package com.builder.htmlapp;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

public class AuraAccessibility extends AccessibilityService {
    static volatile AuraAccessibility inst;

    @Override
    protected void onServiceConnected() { inst = this; }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(Intent intent) { inst = null; return super.onUnbind(intent); }

    private static void walk(AccessibilityNodeInfo n, StringBuilder sb, int depth) {
        if (n == null || depth > 40 || sb.length() > 6000) { return; }
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) { t = n.getContentDescription(); }
        if (t != null && t.length() > 0) { sb.append(t).append('\n'); }
        for (int i = 0; i < n.getChildCount(); i++) { walk(n.getChild(i), sb, depth + 1); }
    }

    static String screenText() {
        AuraAccessibility s = inst;
        if (s == null) { return "ERR:service_off"; }
        AccessibilityNodeInfo r = s.getRootInActiveWindow();
        if (r == null) { return "ERR:no_window"; }
        StringBuilder sb = new StringBuilder();
        walk(r, sb, 0);
        return sb.toString();
    }

    static String click(String text) {
        AuraAccessibility s = inst;
        if (s == null) { return "ERR:service_off"; }
        AccessibilityNodeInfo r = s.getRootInActiveWindow();
        if (r == null) { return "ERR:no_window"; }
        List<AccessibilityNodeInfo> found = r.findAccessibilityNodeInfosByText(text);
        if (found == null || found.isEmpty()) { return "ERR:not_found"; }
        for (AccessibilityNodeInfo n : found) {
            AccessibilityNodeInfo p = n;
            int guard = 0;
            while (p != null && !p.isClickable() && guard++ < 8) { p = p.getParent(); }
            if (p != null && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { return "OK"; }
        }
        return "ERR:not_clickable";
    }

    static String type(String text) {
        AuraAccessibility s = inst;
        if (s == null) { return "ERR:service_off"; }
        AccessibilityNodeInfo r = s.getRootInActiveWindow();
        if (r == null) { return "ERR:no_window"; }
        AccessibilityNodeInfo f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null) { return "ERR:no_focus"; }
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b) ? "OK" : "ERR:set_text_failed";
    }

    static String global(String name) {
        AuraAccessibility s = inst;
        if (s == null) { return "ERR:service_off"; }
        int a;
        if ("back".equals(name)) { a = GLOBAL_ACTION_BACK; }
        else if ("home".equals(name)) { a = GLOBAL_ACTION_HOME; }
        else if ("recents".equals(name)) { a = GLOBAL_ACTION_RECENTS; }
        else if ("notifications".equals(name)) { a = GLOBAL_ACTION_NOTIFICATIONS; }
        else { return "ERR:unknown_action"; }
        return s.performGlobalAction(a) ? "OK" : "ERR:failed";
    }
}
