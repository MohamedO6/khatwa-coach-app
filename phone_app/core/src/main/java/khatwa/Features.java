package khatwa;

import java.util.Arrays;

/** The same 323 features as submission/features.py. One window is [160 samples][12 signals]. */
public final class Features {
    public static final int COUNT = 323;
    private static final double RATE = 50;
    private static final int AR_ORDER = 4;
    private static final double AR_RIDGE = 0.001;

    private final double[] result = new double[COUNT];
    private int filled;

    private Features() { }

    public static float[] of(float[][] window) {
        Features features = new Features();
        double[][] phone = phoneSignals(window);
        double[][] body = bodySignals(window);
        features.addSizes(window);
        for (double[] signal : phone) features.addRhythm(signal, false);
        for (double[] signal : phone) features.addAr(signal);
        features.addShape(body, window);
        for (double[] signal : body) features.addRhythm(signal, true);
        for (double[] signal : body) features.addAr(signal);
        for (double[] signal : body) features.addAr(changes(signal));       // ARIMA(4,1,0)
        if (features.filled != COUNT) throw new IllegalStateException("Expected 323 features, got " + features.filled);
        float[] values = new float[COUNT];
        for (int i = 0; i < COUNT; i++) values[i] = Double.isFinite(features.result[i]) ? (float) features.result[i] : 0;
        return values;
    }

    private void add(double value) { result[filled++] = value; }

    // ---------- Signals ----------
    private static double[] column(float[][] window, int index) {
        double[] values = new double[window.length];
        for (int t = 0; t < values.length; t++) values[t] = window[t][index];
        return values;
    }

    private static double[] size(float[][] window, int first) {
        double[] values = new double[window.length];
        for (int t = 0; t < values.length; t++) {
            double x = window[t][first], y = window[t][first + 1], z = window[t][first + 2];
            values[t] = Math.sqrt(x * x + y * y + z * z);
        }
        return values;
    }

    private static double[][] phoneSignals(float[][] window) {
        return new double[][] {column(window, 9), column(window, 10), column(window, 11), size(window, 9),
            column(window, 6), column(window, 7), column(window, 8), size(window, 6)};
    }

    /** Vertical and horizontal movement, found with the mean direction of gravity. */
    static double[][] bodySignals(float[][] window) {
        double[] down = {mean(column(window, 3)), mean(column(window, 4)), mean(column(window, 5))};
        double length = Math.sqrt(down[0] * down[0] + down[1] * down[1] + down[2] * down[2]);
        for (int k = 0; k < 3; k++) down[k] = divide(down[k], length, 1e-8);
        double[][] signals = new double[6][window.length];
        int[] first = {9, 6};       // acceleration, rotation
        for (int m = 0; m < 2; m++) {
            for (int t = 0; t < window.length; t++) {
                double vertical = 0, rest = 0;
                for (int k = 0; k < 3; k++) vertical += window[t][first[m] + k] * down[k];
                for (int k = 0; k < 3; k++) rest += square(window[t][first[m] + k] - vertical * down[k]);
                signals[2 * m][t] = vertical;
                signals[2 * m + 1][t] = Math.sqrt(rest);
            }
            signals[4 + m] = size(window, first[m]);
        }
        return signals;
    }

    // ---------- Feature groups ----------
    private void addSizes(float[][] window) {
        double[][] signals = new double[13][];
        int next = 0;
        for (int i = 0; i < 12; i++) if (i != 2) signals[next++] = column(window, i);
        signals[11] = size(window, 9);
        signals[12] = size(window, 6);
        for (double[] signal : signals) add(mean(signal));
        for (double[] signal : signals) add(deviation(signal));
        for (double[] signal : signals) add(Arrays.stream(signal).min().getAsDouble());
        for (double[] signal : signals) add(Arrays.stream(signal).max().getAsDouble());
    }

    private void addRhythm(double[] signal, boolean detailed) {
        int n = signal.length;
        double average = mean(signal);
        double[] tapered = new double[n];
        for (int t = 0; t < n; t++) tapered[t] = (signal[t] - average) * (0.5 - 0.5 * Math.cos(2 * Math.PI * t / (n - 1)));
        int low = (int) Math.ceil(0.5 * n / RATE), high = (int) Math.floor(20.0 * n / RATE);
        double[] share = new double[high - low + 1], frequency = new double[share.length];
        double total = 0;
        for (int i = 0; i < share.length; i++) {
            int bin = low + i;
            double real = 0, imaginary = 0;
            for (int t = 0; t < n; t++) {
                double angle = 2 * Math.PI * ((long) bin * t % n) / n;
                real += tapered[t] * Math.cos(angle);
                imaginary -= tapered[t] * Math.sin(angle);
            }
            share[i] = real * real + imaginary * imaginary;
            frequency[i] = bin * RATE / n;
            total += share[i];
        }
        int strongest = 0;
        for (int i = 1; i < share.length; i++) if (share[i] > share[strongest]) strongest = i;
        double center = 0, entropy = 0, largest = 0;
        for (int i = 0; i < share.length; i++) {
            share[i] = divide(share[i], total, 1e-12);
            center += share[i] * frequency[i];
            entropy -= share[i] * Math.log(Math.max(share[i], 1e-15));
            largest = Math.max(largest, share[i]);
        }
        entropy /= Math.log(share.length);
        add(total > 1e-12 ? frequency[strongest] : 0);
        add(center);
        if (detailed) {
            double spread = 0;
            for (int i = 0; i < share.length; i++) spread += square(frequency[i] - center) * share[i];
            add(Math.sqrt(spread));
        }
        add(entropy);
        double[] edges = detailed ? new double[] {0, 1.5, 3, 8, 21} : new double[] {0, 3, 8};
        for (int band = 0; band + 1 < edges.length; band++) {
            double sum = 0;
            for (int i = 0; i < share.length; i++) if (frequency[i] >= edges[band] && frequency[i] < edges[band + 1]) sum += share[i];
            add(sum);
        }
        if (detailed) add(largest);
    }

    /** Predict each sample from the previous four. */
    private void addAr(double[] signal) {
        int n = signal.length, rows = n - AR_ORDER;
        double average = mean(signal), scale = deviation(signal);
        double[] x = new double[n];
        for (int t = 0; t < n; t++) x[t] = divide(signal[t] - average, scale, 1e-8);
        double[][] system = new double[AR_ORDER][AR_ORDER + 1];
        for (int i = 0; i < AR_ORDER; i++) {
            for (int j = 0; j <= AR_ORDER; j++) {
                double sum = 0;
                for (int t = AR_ORDER; t < n; t++) sum += x[t - i - 1] * (j < AR_ORDER ? x[t - j - 1] : x[t]);
                system[i][j] = sum / rows + (i == j ? AR_RIDGE : 0);
            }
        }
        double[] weights = solve(system);
        double error = 0, power = 0;
        for (int t = AR_ORDER; t < n; t++) {
            double predicted = 0;
            for (int i = 0; i < AR_ORDER; i++) predicted += weights[i] * x[t - i - 1];
            error += square(x[t] - predicted);
            power += square(x[t]);
        }
        for (double weight : weights) add(weight);
        add(divide(error / rows, power / rows, 1e-12));
    }

    private void addShape(double[][] body, float[][] window) {
        for (double[] signal : body) {
            double average = mean(signal), spread = deviation(signal), skew = 0, tails = 0;
            for (double value : signal) {
                double z = (value - average) / (spread > 1e-8 ? spread : 1);
                skew += z * z * z;
                tails += z * z * z * z;
            }
            double[] sorted = signal.clone(), absolute = new double[signal.length];
            Arrays.sort(sorted);
            for (int t = 0; t < signal.length; t++) absolute[t] = Math.abs(signal[t]);
            Arrays.sort(absolute);
            add(average);
            add(spread);
            add(sorted[0]);
            add(sorted[sorted.length - 1]);
            add(percentile(sorted, 10));
            add(percentile(sorted, 50));
            add(percentile(sorted, 90));
            add(percentile(sorted, 75) - percentile(sorted, 25));
            add(spread > 1e-8 ? skew / signal.length : 0);
            add(spread > 1e-8 ? tails / signal.length - 3 : 0);
            add(divide(percentile(absolute, 95), rms(signal), 1e-8));
        }
        double[] vertical = body[0], swing = body[3];
        double[] upward = new double[vertical.length], downward = new double[vertical.length];
        double verticalMean = mean(vertical), swingMean = mean(swing), both = 0, first = 0, second = 0;
        for (int t = 0; t < vertical.length; t++) {
            upward[t] = Math.max(vertical[t], 0);
            downward[t] = Math.min(vertical[t], 0);
            double a = vertical[t] - verticalMean, b = swing[t] - swingMean;
            both += a * b;
            first += a * a;
            second += b * b;
        }
        add(divide(rms(vertical), rms(body[1]), 1e-8));
        add(divide(rms(body[2]), rms(swing), 1e-8));
        add(divide(rms(upward), rms(downward), 1e-8));
        add(divide(both, Math.sqrt(first * second), 1e-8));
        for (int i = 3; i < 6; i++) add(deviation(column(window, i)));
        for (int i = 0; i < 2; i++) add(deviation(column(window, i)));
        for (int i = 0; i < 2; i++) {
            double[] angle = column(window, i);
            add(Arrays.stream(angle).max().getAsDouble() - Arrays.stream(angle).min().getAsDouble());
        }
    }

    // ---------- Small calculations ----------
    private static double square(double value) { return value * value; }

    private static double divide(double top, double bottom, double smallest) { return bottom > smallest ? top / bottom : 0; }

    private static double mean(double[] values) {
        double sum = 0;
        for (double value : values) sum += value;
        return sum / values.length;
    }

    private static double deviation(double[] values) {
        double average = mean(values), sum = 0;
        for (double value : values) sum += square(value - average);
        return Math.sqrt(sum / values.length);
    }

    private static double rms(double[] values) {
        double sum = 0;
        for (double value : values) sum += value * value;
        return Math.sqrt(sum / values.length);
    }

    private static double percentile(double[] sorted, double percent) {
        double place = percent / 100 * (sorted.length - 1);
        int below = (int) Math.floor(place), above = Math.min(below + 1, sorted.length - 1);
        return sorted[below] + (sorted[above] - sorted[below]) * (place - below);
    }

    private static double[] changes(double[] signal) {
        double[] result = new double[signal.length - 1];
        for (int t = 0; t < result.length; t++) result[t] = signal[t + 1] - signal[t];
        return result;
    }

    /** Gaussian elimination. Each row holds the left side and then the right side. */
    private static double[] solve(double[][] rows) {
        int n = rows.length;
        for (int column = 0; column < n; column++) {
            int best = column;
            for (int row = column + 1; row < n; row++) if (Math.abs(rows[row][column]) > Math.abs(rows[best][column])) best = row;
            double[] swap = rows[column];
            rows[column] = rows[best];
            rows[best] = swap;
            for (int row = column + 1; row < n; row++) {
                double factor = rows[row][column] / rows[column][column];
                for (int k = column; k <= n; k++) rows[row][k] -= factor * rows[column][k];
            }
        }
        double[] result = new double[n];
        for (int row = n - 1; row >= 0; row--) {
            double sum = rows[row][n];
            for (int k = row + 1; k < n; k++) sum -= rows[row][k] * result[k];
            result[row] = sum / rows[row][row];
        }
        return result;
    }
}
