package khatwa.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.Locale;
import khatwa.Session;

/** The patient's screen: choose today's goals, start, and put the phone in the pocket. */
public final class MainActivity extends Activity {
    private static final int INK = Color.parseColor("#0d0a12");
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout page;
    private TextView title, message, walkText, stairsText, coach, address;
    private ProgressBar walkBar, stairsBar;
    private View setup;
    private Button start;
    private SharedPreferences saved;
    private boolean running;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        saved = getPreferences(Context.MODE_PRIVATE);
        MotionService.walkGoal = saved.getInt("walk", 60);
        MotionService.stairsGoal = saved.getInt("stairs", 30);

        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(32), dp(24), dp(32));
        title = text(44, true);
        message = text(18, false);
        walkText = text(20, true);
        walkBar = bar();
        stairsText = text(20, true);
        stairsBar = bar();
        coach = text(20, true);
        setup = goalButtons();
        address = text(18, false);
        address.setTextIsSelectable(true);
        start = button("Start");
        start.setTextSize(24);
        start.setOnClickListener(view -> toggle());
        for (View view : new View[] {title, message, walkText, walkBar, stairsText, stairsBar, coach, setup, start, address}) {
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, view instanceof ProgressBar ? dp(18) : ViewGroup.LayoutParams.WRAP_CONTENT);
            layout.topMargin = view instanceof ProgressBar ? dp(6) : dp(18);
            page.addView(view, layout);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    @Override protected void onResume() { super.onResume(); running = MotionService.session != null; refresh(); }
    @Override protected void onPause() { handler.removeCallbacksAndMessages(null); super.onPause(); }

    private void toggle() {
        Intent service = new Intent(this, MotionService.class);
        if (running) stopService(service);
        else { MotionService.error = ""; startForegroundService(service); }
        running = !running;
        refresh();
    }

    private void refresh() {
        handler.removeCallbacksAndMessages(null);
        if (!MotionService.error.isEmpty()) running = false;
        Session session = MotionService.session;
        String activity = !running ? "off" : session == null ? "waiting" : session.activity();
        String[] look = look(activity);
        int repetitions = session == null ? -1 : session.repetitions(activity);
        title.setText(repetitions >= 0 ? look[0] + "  " + repetitions : activity.equals("plk") && session != null ? look[0] + "  " + clock((int) session.held("plk")) : look[0]);
        message.setText(MotionService.error.isEmpty() ? look[1] : MotionService.error);
        int color = Color.parseColor(look[2]);
        page.setBackgroundColor(color);
        getWindow().setStatusBarColor(color);
        showGoal(walkText, walkBar, "Walking", session == null ? 0 : session.walked(), MotionService.walkGoal);
        showGoal(stairsText, stairsBar, "Stairs", session == null ? 0 : session.climbed(), MotionService.stairsGoal);
        setup.setVisibility(running ? View.GONE : View.VISIBLE);
        start.setText(running ? "Stop" : "Start");
        coach.setText(session == null ? "" : String.format(Locale.US, "Squats %d   Push-ups %d   Jumps %d   Jacks %d   Plank %s",
            session.repetitions("sqt"), session.repetitions("psh"), session.repetitions("jmp"), session.repetitions("jck"), clock((int) session.held("plk"))));
        coach.setVisibility(session == null ? View.GONE : View.VISIBLE);
        address.setText(running && session != null ? place() : "This is a student prototype, not a medical device. Your movement stays on this phone and on pages opened with its code.");
        if (running) handler.postDelayed(this::refresh, 400);
    }

    private static String[] look(String activity) {
        switch (activity) {
            case "wlk": return new String[] {"Walking", "Keep going", "#ffc21a"};
            case "jog": return new String[] {"Jogging", "This counts as walking time", "#ff6444"};
            case "ups": return new String[] {"Going up", "Stairs are counted", "#2cb8f5"};
            case "dws": return new String[] {"Going down", "Stairs are counted", "#9c74ff"};
            case "sit": return new String[] {"Sitting", "Resting", "#2fcf8b"};
            case "std": return new String[] {"Standing", "Resting", "#ff9cc2"};
            case "sqt": return new String[] {"Squats", "Down and up", "#c6e600"};
            case "psh": return new String[] {"Push-ups", "Keep your back straight", "#ff8a1f"};
            case "plk": return new String[] {"Plank", "Hold it", "#25d3cf"};
            case "jmp": return new String[] {"Jumping", "Land softly", "#ff7bea"};
            case "jck": return new String[] {"Jumping jacks", "Arms all the way up", "#ff5470"};
            case "unsure": return new String[] {"Not sure", "Move for a few seconds", "#eef1f5"};
            case "waiting": return new String[] {"Getting ready", "Put the phone in your front trouser pocket, top down, and move for six seconds", "#eef1f5"};
            default: return new String[] {"Khatwa", "Today's exercise, counted by the phone in your pocket", "#ffc21a"};
        }
    }

    private void showGoal(TextView text, ProgressBar bar, String name, double done, int goal) {
        boolean finished = done >= goal;
        text.setText(String.format(Locale.US, "%s  %s of %s%s", name, clock((int) done), clock(goal), finished ? "  Done" : ""));
        bar.setMax(goal);
        bar.setProgress((int) Math.min(done, goal));
    }

    private static String clock(int seconds) { return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60); }

    private static String place() {
        String host = wifiAddress();
        if (host == null) return "Connect to Wi-Fi or turn on the hotspot to show this session on a laptop.";
        return "To see this session on a laptop on the same Wi-Fi, open:\n\nhttp://" + host + ":" + MotionService.PORT + "\n\nCode: " + MotionService.code;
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

    // ---------- Views ----------
    private View goalButtons() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(goalRow("Walking goal", 30, change -> MotionService.walkGoal = limit(MotionService.walkGoal + change)));
        column.addView(goalRow("Stairs goal", 15, change -> MotionService.stairsGoal = limit(MotionService.stairsGoal + change)));
        return column;
    }

    private interface Change { void by(int seconds); }

    private static int limit(int seconds) { return Math.max(15, Math.min(3600, seconds)); }

    private View goalRow(String name, int step, Change change) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text(18, false);
        label.setText(name);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        for (int sign : new int[] {-1, 1}) {
            Button button = button(sign < 0 ? "Less" : "More");
            button.setContentDescription(name + (sign < 0 ? ", less" : ", more"));
            button.setOnClickListener(view -> {
                change.by(sign * step);
                saved.edit().putInt("walk", MotionService.walkGoal).putInt("stairs", MotionService.stairsGoal).apply();
                refresh();
            });
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(dp(88), dp(52));
            layout.leftMargin = layout.bottomMargin = dp(8);
            row.addView(button, layout);
        }
        return row;
    }

    private TextView text(int size, boolean bold) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setTextColor(INK);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private Button button(String label) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(17);
        view.setTextColor(Color.WHITE);
        view.setMinHeight(dp(52));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(INK);
        shape.setCornerRadius(dp(10));
        view.setBackground(shape);
        return view;
    }

    private ProgressBar bar() {
        ProgressBar view = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        view.setProgressTintList(ColorStateList.valueOf(INK));
        view.setProgressBackgroundTintList(ColorStateList.valueOf(INK));
        view.setScaleY(2.5f);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
