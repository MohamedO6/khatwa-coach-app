package khatwa;

/** Counts one kind of repetition: a signal that goes up and comes back. The same rules as submission/counter.py. */
final class Counter {
    static final double LOOK_BACK = 4.5;      // seconds that the model needs to name an exercise

    final String activity;
    final int movements;                    // movements in one repetition
    private final double swing, level, shortest, smoothing;
    private double value = Double.NaN, previous, turn, last = Double.NEGATIVE_INFINITY;
    private boolean rising;

    private Counter(String activity, double swing, double level, double shortest, double smoothing, int movements) {
        this.movements = movements;
        this.activity = activity;
        this.swing = swing;
        this.level = level;
        this.shortest = shortest;
        this.smoothing = smoothing;
    }

    static Counter[] all() {
        return new Counter[] {
            new Counter("sqt", 30, 45, 0.6, 0.15, 1),
            new Counter("psh", 5, 50, 0.5, 0.25, 1),
            new Counter("jmp", 0.7, 0.75, 0.3, 0.1, 1),
            new Counter("jck", 0.7, 0.75, 0.3, 0.1, 2),
        };
    }

    /** True when a repetition is complete. alongPhone: gravity along the phone (-1 to 1). vertical: acceleration along gravity in g. */
    boolean add(double time, double alongPhone, double vertical) {
        if (activity.startsWith("j")) return add(time, -vertical);     // near 1 g while both feet are in the air
        double part = Math.max(-1, Math.min(1, alongPhone));
        return add(time, Math.toDegrees(Math.acos(activity.equals("sqt") ? Math.abs(part) : part)));
    }

    private boolean add(double time, double signal) {
        if (Double.isNaN(value)) value = turn = signal;
        else value += (1 - Math.exp(-(time - previous) / smoothing)) * (signal - value);
        previous = time;
        if (!rising) {
            turn = Math.min(turn, value);
            if (value - turn >= swing) { rising = true; turn = value; }
            return false;
        }
        turn = Math.max(turn, value);
        if (turn - value < swing) return false;
        boolean complete = turn >= level && time - last >= shortest;
        rising = false;
        turn = value;
        if (complete) last = time;
        return complete;
    }
}
