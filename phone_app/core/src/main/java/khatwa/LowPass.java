package khatwa;

/** A fourth-order Butterworth low-pass filter, run forward and backward so it adds no delay. */
final class LowPass {
    private LowPass() { }

    static double[] bothWays(double[] signal, double cutoff, double rate) {
        int pad = Math.min(15, signal.length - 1), n = signal.length;
        double[] longer = new double[n + 2 * pad];
        for (int i = 0; i < pad; i++) {
            longer[i] = 2 * signal[0] - signal[pad - i];
            longer[n + pad + i] = 2 * signal[n - 1] - signal[n - 2 - i];
        }
        System.arraycopy(signal, 0, longer, pad, n);
        double[] result = reverse(run(reverse(run(longer, cutoff, rate)), cutoff, rate));
        double[] middle = new double[n];
        System.arraycopy(result, pad, middle, 0, n);
        return middle;
    }

    private static double[] run(double[] signal, double cutoff, double rate) {
        double[] values = signal.clone();
        double k = Math.tan(Math.PI * cutoff / rate);
        for (int section = 0; section < 2; section++) {
            double damping = 2 * Math.cos(Math.PI * (2 * section + 1) / 8);
            double scale = 1 / (1 + damping * k + k * k);
            double b = k * k * scale, a1 = 2 * (k * k - 1) * scale, a2 = (1 - damping * k + k * k) * scale;
            double x1 = values[0], x2 = values[0], y1 = values[0], y2 = values[0];      // start at rest
            for (int i = 0; i < values.length; i++) {
                double x = values[i], y = b * (x + 2 * x1 + x2) - a1 * y1 - a2 * y2;
                x2 = x1; x1 = x; y2 = y1; y1 = y;
                values[i] = y;
            }
        }
        return values;
    }

    private static double[] reverse(double[] values) {
        double[] result = new double[values.length];
        for (int i = 0; i < values.length; i++) result[i] = values[values.length - 1 - i];
        return result;
    }
}
