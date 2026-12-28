package khatwa.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import khatwa.Session;
import org.json.JSONException;
import org.json.JSONObject;

/** Shows the workout screens. They are one local HTML file (presentation/phone.html) that talks to this class. */
public final class MainActivity extends Activity {
    private WebView screen;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        screen = new WebView(this);
        screen.setBackgroundColor(Color.parseColor("#08090d"));
        screen.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        screen.setFitsSystemWindows(true);
        screen.getSettings().setJavaScriptEnabled(true);
        screen.getSettings().setDomStorageEnabled(true);        // goals and past workouts stay on this phone
        screen.getSettings().setTextZoom(100);
        screen.addJavascriptInterface(new Phone(), "Phone");
        setContentView(screen);
        screen.loadUrl("file:///android_asset/app/index.html");
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    @Override protected void onResume() { super.onResume(); screen.onResume(); }
    @Override protected void onPause() { screen.onPause(); super.onPause(); }
    @Override protected void onDestroy() { screen.destroy(); super.onDestroy(); }

    /** What the screens can ask for. Only our own local page is ever loaded, so nobody else can call this. */
    private final class Phone {
        private volatile boolean on = MotionService.session != null;

        @JavascriptInterface public void start(String goals, String exercise) {
            Map<String, Integer> chosen = new HashMap<>();
            try {
                JSONObject all = new JSONObject(goals);
                for (Iterator<String> names = all.keys(); names.hasNext();) {
                    String name = names.next();
                    chosen.put(name, all.getInt(name));
                }
            } catch (JSONException broken) {
                chosen.clear();
            }
            MotionService.goals = chosen;
            MotionService.chosen = exercise;
            MotionService.error = "";
            on = true;
            runOnUiThread(() -> startForegroundService(new Intent(MainActivity.this, MotionService.class)));
        }

        @JavascriptInterface public void stop() {
            on = false;
            runOnUiThread(() -> stopService(new Intent(MainActivity.this, MotionService.class)));
        }

        @JavascriptInterface public void voice(boolean wanted) { MotionService.voice = wanted; }

        @JavascriptInterface public String state(double seen) {
            Session session = MotionService.session;
            String error = MotionService.error;
            if (!error.isEmpty()) { on = false; MotionService.error = ""; }
            return "{\"on\":" + on + ",\"error\":" + JSONObject.quote(error) + ",\"began\":" + MotionService.began
                + ",\"session\":" + (on && session != null ? session.json((long) seen) : "null") + "}";
        }

        @JavascriptInterface public String place() throws JSONException {
            String host = wifiAddress();
            return new JSONObject().put("place", host == null ? "" : "http://" + host + ":" + MotionService.PORT).put("code", MotionService.code).toString();
        }
    }

    /** The phone's address on its own Wi-Fi network or hotspot. */
    private static String wifiAddress() {
        String found = null;
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) continue;
                boolean wifi = network.getName().startsWith("wlan") || network.getName().startsWith("ap") || network.getName().startsWith("swlan");
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (wifi && address instanceof Inet4Address && address.isSiteLocalAddress()) found = address.getHostAddress();
                }
            }
        } catch (SocketException ignored) {
            return null;
        }
        return found;
    }
}
