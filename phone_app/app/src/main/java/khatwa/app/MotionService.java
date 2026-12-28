package khatwa.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import khatwa.Model;
import khatwa.SensorWindow;
import khatwa.Session;
import khatwa.WebPage;

/** Reads the sensors and runs the model, also while the screen is off and the phone is in a pocket. */
public final class MotionService extends Service implements SensorEventListener {
    static final int PORT = 8080;
    static volatile Session session;        // read by the screen
    static volatile String code = "", error = "";
    static volatile long began;             // when this workout started, in milliseconds
    static volatile boolean voice = true;
    static volatile String chosen = "";     // the picked exercise; empty: the model finds it
    static volatile Map<String, Integer> goals = new HashMap<>();

    private HandlerThread sensorThread, modelThread;
    private Handler modelHandler;
    private PowerManager.WakeLock awake;
    private WebPage page;
    private Coach coach;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        showNotification();
        if (modelThread == null) begin();
        return START_NOT_STICKY;
    }

    private void showNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("session", "Exercise session", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, "session").setSmallIcon(R.drawable.icon_front)
            .setContentTitle("Session is running").setContentText("Khatwa is following your movement").setContentIntent(open).setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH);
        else startForeground(1, notification);
    }

    private void begin() {
        error = "";
        began = System.currentTimeMillis();
        coach = new Coach(this);
        code = String.format(Locale.US, "%06d", new SecureRandom().nextInt(1000000));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "khatwa:session");
        awake.acquire(2 * 60 * 60 * 1000L);
        sensorThread = new HandlerThread("sensors");
        sensorThread.start();
        modelThread = new HandlerThread("model");
        modelThread.start();
        modelHandler = new Handler(modelThread.getLooper());
        modelHandler.post(this::load);
    }

    /** Runs on the model thread, because reading the model takes a moment. */
    private void load() {
        try {
            Session created = new Session(new Model(getAssets().open("model.bin")));
            created.choose(chosen);
            created.setGoals(new org.json.JSONObject(goals).toString());
            page = new WebPage(created, name -> getAssets().open("web/" + name), code, PORT);
            session = created;
            listen(Sensor.TYPE_GRAVITY);
            listen(Sensor.TYPE_GYROSCOPE);
            listen(Sensor.TYPE_LINEAR_ACCELERATION);
            modelHandler.post(this::classify);
        } catch (IOException problem) {
            error = "Could not start: " + problem.getMessage();
            stopSelf();
        }
    }

    private void listen(int type) {
        SensorManager manager = getSystemService(SensorManager.class);
        Sensor sensor = manager.getDefaultSensor(type);
        if (sensor == null || !manager.registerListener(this, sensor, 20000, new Handler(sensorThread.getLooper()))) {
            error = "This phone does not have a sensor that the model needs.";
            stopSelf();
        }
    }

    private void classify() {
        Session running = session;
        if (running == null) return;
        running.update();
        coach.follow(running, goals, voice);
        modelHandler.postDelayed(this::classify, 200);
    }

    @Override public void onSensorChanged(SensorEvent event) {
        Session running = session;
        if (running == null) return;
        int type = event.sensor.getType();
        int stream = type == Sensor.TYPE_GRAVITY ? SensorWindow.GRAVITY : type == Sensor.TYPE_GYROSCOPE ? SensorWindow.ROTATION : SensorWindow.ACCELERATION;
        running.reading(stream, event.timestamp / 1e9, event.values[0], event.values[1], event.values[2]);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    @Override public void onDestroy() {
        getSystemService(SensorManager.class).unregisterListener(this);
        session = null;
        if (coach != null) coach.close();
        if (modelThread != null) {
            modelHandler.removeCallbacksAndMessages(null);
            modelHandler.post(() -> { if (page != null) page.close(); });
            modelThread.quitSafely();
            sensorThread.quitSafely();
        }
        if (awake != null && awake.isHeld()) awake.release();
        super.onDestroy();
    }
}
