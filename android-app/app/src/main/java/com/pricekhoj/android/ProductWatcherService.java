package com.pricekhoj.android;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ProductWatcherService extends AccessibilityService {
    private static final Set<String> SHOPPING_APPS = new HashSet<>(Arrays.asList(
        "com.grofers.customerapp", "com.application.zomato", "in.swiggy.android",
        "com.jio.jiomart", "com.flipkart.android", "com.bigbasket.mobileapp"
    ));
    private static final String[] SENSITIVE_TERMS = {
        "payment", "pay now", "upi", "otp", "password", "credit card",
        "debit card", "cvv", "bank account", "phone number", "address"
    };
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WindowManager windowManager;
    private TextView popup;
    private long lastRequest = 0;
    private String lastQuery = "";

    @Override public void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        if (!SHOPPING_APPS.contains(pkg)) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.getEventType() != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        StringBuilder text = new StringBuilder();
        collectProductText(root, text, 0);
        String visibleText = text.toString();
        String lowerScreen = visibleText.toLowerCase();
        for (String term : SENSITIVE_TERMS) {
            if (lowerScreen.contains(term)) return;
        }

        String candidate = chooseProductText(visibleText);
        if (candidate.length() < 4 || candidate.equalsIgnoreCase(lastQuery)) return;
        long now = System.currentTimeMillis();
        if (now - lastRequest < 12000) return;
        lastRequest = now;
        lastQuery = candidate;
        compare(candidate);
    }

    // Read only visible, non-editable text. Never read password or user-input fields.
    private void collectProductText(AccessibilityNodeInfo node, StringBuilder out, int depth) {
        if (node == null || depth > 18 || out.length() > 4000) return;
        if (!node.isVisibleToUser() || node.isPassword() || node.isEditable()) return;
        CharSequence t = node.getText();
        if (t != null && t.length() > 1) out.append(t).append("\n");
        for (int i = 0; i < node.getChildCount(); i++) {
            collectProductText(node.getChild(i), out, depth + 1);
        }
    }

    private String chooseProductText(String raw) {
        String[] lines = raw.split("\\R");
        for (String line : lines) {
            String s = line.trim().replaceAll("\\s+", " ");
            String lower = s.toLowerCase();
            if (s.length() < 5 || s.length() > 90) continue;
            if (lower.matches(".*(₹|rs\\.?|add|cart|checkout|deliver|mins?|minutes|offers?|search|home|account|quantity|total|rating|reviews?|sort|filter|category|login|sign in).*")) continue;
            if (lower.matches(".*\\d+\\s*(g|kg|ml|l|pack|pcs|piece).*") || s.split(" ").length >= 2) return s;
        }
        return "";
    }

    private void compare(String query) {
        android.content.SharedPreferences p = getSharedPreferences("pricekhoj", MODE_PRIVATE);
        String base = p.getString("server", "https://pricekhoj.onrender.com");
        String lat = p.getString("lat", "");
        String lon = p.getString("lon", "");
        String pin = p.getString("pincode", "");
        if (base.isEmpty() || lat.isEmpty() || lon.isEmpty()) {
            showPopup("PriceKhoj: Open the app and save your location first.");
            return;
        }
        worker.execute(() -> {
            try {
                JSONObject availBody = new JSONObject();
                availBody.put("lat", Double.parseDouble(lat));
                availBody.put("lon", Double.parseDouble(lon));
                availBody.put("pincode", pin);
                JSONObject availability = post(base + "/api/availability", availBody);
                JSONArray available = availability.optJSONArray("available");
                JSONArray platforms = new JSONArray();
                if (available != null) for (int i = 0; i < available.length(); i++) {
                    String apiName = available.getJSONObject(i).optString("apiName", "");
                    if (!apiName.isEmpty()) platforms.put(apiName);
                }
                if (platforms.length() == 0) {
                    showPopup("PriceKhoj: No supported platforms available at this location.");
                    return;
                }

                JSONObject searchBody = new JSONObject();
                searchBody.put("q", query);
                searchBody.put("lat", Double.parseDouble(lat));
                searchBody.put("lon", Double.parseDouble(lon));
                searchBody.put("pincode", pin);
                searchBody.put("platforms", platforms);
                JSONObject result = post(base + "/api/search", searchBody);
                JSONArray products = result.optJSONArray("products");
                StringBuilder message = new StringBuilder("PriceKhoj • ").append(query).append("\n");
                if (products == null || products.length() == 0) message.append("No matching products found.");
                else {
                    int count = Math.min(products.length(), 4);
                    for (int i = 0; i < count; i++) {
                        JSONObject item = products.getJSONObject(i);
                        message.append(item.optString("platform", "Platform"))
                            .append("  ₹").append(item.optDouble("price", 0))
                            .append("\n").append(item.optString("name", "Product"))
                            .append(" ").append(item.optString("quantity", "")).append("\n");
                    }
                    message.append("\nVerify brand and pack size before buying.");
                }
                showPopup(message.toString());
            } catch (Exception e) {
                showPopup("PriceKhoj comparison failed. Check server URL, location and connection.");
            }
        });
    }

    private JSONObject post(String address, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        java.io.InputStream stream = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        if (stream == null) {
            c.disconnect();
            throw new Exception("Empty server response");
        }
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = stream.read(chunk)) != -1) buffer.write(chunk, 0, n);
        byte[] bytes = buffer.toByteArray();
        stream.close();
        c.disconnect();
        if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }

    private void showPopup(String message) {
        new android.os.Handler(getMainLooper()).post(() -> {
            if (windowManager == null || !SettingsCanDraw()) return;
            if (popup == null) {
                popup = new TextView(this);
                popup.setTextColor(0xFFFFFFFF);
                popup.setTextSize(14);
                popup.setPadding(28, 22, 28, 22);
                popup.setBackgroundColor(0xFF123B5D);
                popup.setOnClickListener(v -> {
                    try { windowManager.removeView(popup); } catch (Exception ignored) {}
                    popup = null;
                });
                int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
                WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
                params.gravity = Gravity.TOP;
                params.y = 100;
                try { windowManager.addView(popup, params); } catch (Exception ignored) { popup = null; return; }
            }
            popup.setText(message + "\n\nTap to dismiss");
        });
    }

    private boolean SettingsCanDraw() {
        return Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(this);
    }

    @Override public void onInterrupt() {}
    @Override public void onDestroy() {
        if (popup != null && windowManager != null) try { windowManager.removeView(popup); } catch (Exception ignored) {}
        worker.shutdownNow();
        super.onDestroy();
    }
}