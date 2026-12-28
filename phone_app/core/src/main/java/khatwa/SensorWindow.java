package khatwa;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Collects Android sensor readings and cuts them into windows of 3.2 seconds, one every 0.64 seconds.
 * It uses the same units, signs and 50 Hz time grid as the recordings the model learned from.
 */
public final class SensorWindow {
    public static final int GRAVITY = 0, ROTATION = 1, ACCELERATION = 2;
    public static final int SAMPLES = 160, STEP = 32;
    static final double RATE = 50, G = 9.80665, PADDING = 1.0, LARGEST_GAP = 0.5;

    private static final class Reading {
        final double time;
        final float x, y, z;
        Reading(double time, float x, float y, float z) { this.time = time; this.x = x; this.y = y; this.z = z; }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private final ArrayDeque<Reading>[] streams = new ArrayDeque[] {new ArrayDeque<Reading>(), new ArrayDeque<Reading>(), new ArrayDeque<Reading>()};
    private double nextStart = Double.NaN;
    private boolean broken;
    private double end;

    /** Time in seconds, values as Android gives them (m/s2 and rad/s). Readings with an old time are ignored. */
    public synchronized void add(int stream, double time, float x, float y, float z) {
        ArrayDeque<Reading> readings = streams[stream];
        if (!readings.isEmpty() && time <= readings.getLast().time) return;
        readings.add(new Reading(time, x, y, z));
    }

    public synchronized void restart() {
        for (ArrayDeque<Reading> stream : streams) stream.clear();
        nextStart = Double.NaN;
        broken = false;
    }

    /** True once after a gap in the sensors made a window unusable. */
    public synchronized boolean takeBroken() {
        boolean value = broken;
        broken = false;
        return value;
    }

    /** The time of the last reading in the newest window. */
    public synchronized double end() { return end; }

    /** The next complete window, or null when more readings are needed. */
    public synchronized float[][] next() {
        for (ArrayDeque<Reading> stream : streams) if (stream.size() < 2) return null;
        double latest = Double.MAX_VALUE;
        for (ArrayDeque<Reading> stream : streams) latest = Math.min(latest, stream.getLast().time);
        if (Double.isNaN(nextStart)) {
            nextStart = 0;
            for (ArrayDeque<Reading> stream : streams) nextStart = Math.max(nextStart, stream.getFirst().time);
        }
        while (nextStart + (SAMPLES - 1) / RATE <= latest) {
            float[][] window = build(nextStart);
            nextStart += STEP / RATE;
            for (ArrayDeque<Reading> stream : streams) {
                while (stream.size() > 2 && stream.getFirst().time < nextStart - PADDING) stream.removeFirst();
            }
            if (window != null) { end = nextStart - STEP / RATE + (SAMPLES - 1) / RATE; return window; }
            broken = true;
        }
        return null;
    }

    private float[][] build(double start) {
        double[][] gravity = onGrid(streams[GRAVITY], start);
        double[][] rotation = onGrid(streams[ROTATION], start);
        double[][] acceleration = onGrid(streams[ACCELERATION], start);
        if (gravity == null || rotation == null || acceleration == null) return null;
        float[][] window = new float[SAMPLES][12];
        for (int t = 0; t < SAMPLES; t++) {
            double[] down = new double[3];
            for (int k = 0; k < 3; k++) {
                down[k] = -gravity[k][t] / G;       // Android and the training data use opposite signs
                window[t][3 + k] = (float) down[k];
                window[t][6 + k] = (float) rotation[k][t];
                window[t][9 + k] = (float) (-acceleration[k][t] / G);
            }
            double size = Math.max(Math.sqrt(down[0] * down[0] + down[1] * down[1] + down[2] * down[2]), 1e-8);
            window[t][0] = (float) Math.atan2(down[0], -down[2]);                                       // roll
            window[t][1] = (float) Math.asin(Math.max(-1, Math.min(1, -down[1] / size)));               // pitch
            // The model does not use yaw, which is only a compass heading.
        }
        return window;
    }

    private static double[][] onGrid(ArrayDeque<Reading> stream, double start) {
        double end = start + (SAMPLES - 1) / RATE;
        Reading[] near = stream.stream().filter(r -> r.time >= start - PADDING && r.time <= end + PADDING).toArray(Reading[]::new);
        if (near.length < 2) return null;
        double previous = start;
        double[] time = new double[near.length], gaps = new double[near.length - 1];
        double[][] values = new double[3][near.length];
        for (int i = 0; i < near.length; i++) {
            time[i] = near[i].time;
            values[0][i] = near[i].x;
            values[1][i] = near[i].y;
            values[2][i] = near[i].z;
            if (i > 0) gaps[i - 1] = time[i] - time[i - 1];
            if (time[i] > start && time[i] < end) {
                if (time[i] - previous > LARGEST_GAP) return null;
                previous = time[i];
            }
        }
        if (end - previous > LARGEST_GAP) return null;
        Arrays.sort(gaps);
        int middle = gaps.length / 2;
        double rate = 1 / (gaps.length % 2 == 1 ? gaps[middle] : (gaps[middle - 1] + gaps[middle]) / 2);
        double[][] result = new double[3][];
        for (int k = 0; k < 3; k++) {
            if (rate > 55) {        // remove fast changes before lowering the rate to 50 Hz
                int count = (int) Math.ceil((time[time.length - 1] - time[0]) * rate);
                double[] even = interpolate(time, values[k], time[0], 1 / rate, count);
                double[] evenTime = new double[count];
                for (int i = 0; i < count; i++) evenTime[i] = time[0] + i / rate;
                result[k] = interpolate(evenTime, LowPass.bothWays(even, 20, rate), start, 1 / RATE, SAMPLES);
            } else {
                result[k] = interpolate(time, values[k], start, 1 / RATE, SAMPLES);
            }
        }
        return result;
    }

    private static double[] interpolate(double[] time, double[] values, double start, double step, int count) {
        double[] result = new double[count];
        int i = 0;
        for (int n = 0; n < count; n++) {
            double t = start + n * step;
            while (i < time.length - 2 && time[i + 1] < t) i++;
            double share = Math.max(0, Math.min(1, (t - time[i]) / (time[i + 1] - time[i])));
            result[n] = values[i] + share * (values[i + 1] - values[i]);
        }
        return result;
    }
}
