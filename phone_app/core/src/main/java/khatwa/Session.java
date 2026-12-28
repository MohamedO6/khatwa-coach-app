package khatwa;

import java.util.ArrayDeque;
import java.util.Locale;

/** One exercise session: the live activity, the time spent on each one, and progress towards the goals. */
public final class Session {
    private static final int SMOOTH = 1;                // windows to average; 1 reacts fastest
    private static final double SURE = 0.5;             // below this the screen says "Not sure"
    private static final double STEP_SECONDS = SensorWindow.STEP / SensorWindow.RATE;
    private static final int WAVE = 512;

    public final SensorWindow sensors = new SensorWindow();
    private final Model model;
    private final ArrayDeque<double[]> recent = new ArrayDeque<>();
    private final double[] seconds;
    private final StringBuilder timeline = new StringBuilder();
    private final float[] gravity = new float[3];
    private final short[] wave = new short[WAVE];       // vertical acceleration in hundredths of g
    private long samples;
    private double lastWaveTime = Double.NEGATIVE_INFINITY;
    private int certain = -1;                           // the activity of the last two windows, when they agree
    private int current = -1;                           // -1: not sure or not ready
    private double still, longestStill;
    private final Counter[] counters = Counter.all();
    private final int[] repetitions = new int[counters.length];
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final ArrayDeque<Double>[] uncounted = new ArrayDeque[] {new ArrayDeque<Double>(), new ArrayDeque<Double>(), new ArrayDeque<Double>(), new ArrayDeque<Double>()};
    private int walkGoal = 60, stairsGoal = 30;         // seconds
    private boolean ready;

    public Session(Model model) {
        this.model = model;
        seconds = new double[model.classes.length];
    }

    private String goals = "{}";                        // today's goals as JSON, for the page on the laptop

    public synchronized void setGoals(String json) { goals = json; }

    private int chosen = -1;                            // the exercise that the person picked, or -1: the model finds it

    /**
     * Pick mode: only this exercise counts. The six activities of the course can be picked too; they count time. The model still decides whether the person is exercising at all,
     * so walking to the mat adds nothing. An empty name goes back to finding the exercise.
     */
    public synchronized boolean choose(String exercise) {
        int found = -1;
        for (int i = 0; i < model.classes.length; i++) if (model.classes[i].equals(exercise)) found = i;
        if (found < 0 && !exercise.isEmpty()) return false;
        chosen = found;
        current = certain = -1;
        for (ArrayDeque<Double> waiting : uncounted) waiting.clear();
        return true;
    }

    public synchronized String chosen() { return chosen < 0 ? "" : model.classes[chosen]; }

    private boolean exercise(int i) {
        String name = model.classes[i];
        if (name.equals("plk")) return true;
        for (Counter counter : counters) if (counter.activity.equals(name)) return true;
        return false;
    }

    /** Starts a new workout with the same model. */
    public void reset() {
        sensors.restart();
        synchronized (this) {
            recent.clear();
            java.util.Arrays.fill(seconds, 0);
            java.util.Arrays.fill(repetitions, 0);
            for (int i = 0; i < counters.length; i++) counters[i] = Counter.all()[i];
            for (ArrayDeque<Double> waiting : uncounted) waiting.clear();
            timeline.setLength(0);
            lastWaveTime = Double.NEGATIVE_INFINITY;
            current = certain = -1;
            still = longestStill = 0;
            ready = false;
        }
    }

    public void setGoals(int walkSeconds, int stairsSeconds) {
        synchronized (this) {
            walkGoal = walkSeconds;
            stairsGoal = stairsSeconds;
        }
    }

    public void reading(int stream, double time, float x, float y, float z) {
        sensors.add(stream, time, x, y, z);
        synchronized (this) {
            if (stream == SensorWindow.GRAVITY) {
                gravity[0] = x; gravity[1] = y; gravity[2] = z;
            } else if (stream == SensorWindow.ACCELERATION && time - lastWaveTime >= 0.018) {
                double size = Math.sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2]);
                // Android's gravity and acceleration both change sign, so their product does not.
                double vertical = size > 1 ? (x * gravity[0] + y * gravity[1] + z * gravity[2]) / size / SensorWindow.G : 0;
                wave[(int) (samples++ % WAVE)] = (short) Math.round(vertical * 100);
                lastWaveTime = time;
                if (size > 1) count(time, -gravity[1] / size, vertical);
            }
        }
    }

    /** A repetition counts at once during its own exercise. Otherwise it waits, because the model may name the exercise later. */
    private void count(double time, double alongPhone, double vertical) {
        for (int i = 0; i < counters.length; i++) {
            if (!counters[i].add(time, alongPhone, vertical)) continue;
            if (chosen >= 0 && !exercise(chosen)) continue;
            if (certain >= 0 && model.classes[certain].equals(counters[i].activity)) repetitions[i]++;
            else uncounted[i].add(time);
        }
    }

    private void countEarlier(double windowEnd) {
        for (int i = 0; i < counters.length; i++) {
            while (!uncounted[i].isEmpty() && uncounted[i].getFirst() < windowEnd - Counter.LOOK_BACK) uncounted[i].removeFirst();
            if (certain < 0 || (chosen >= 0 && !exercise(chosen)) || !model.classes[certain].equals(counters[i].activity)) continue;
            repetitions[i] += uncounted[i].size();
            uncounted[i].clear();
        }
    }

    /** Repetitions of this exercise so far, or -1 when it is not a counted exercise. */
    public synchronized int repetitions(String activity) {
        for (int i = 0; i < counters.length; i++) if (counters[i].activity.equals(activity)) return repetitions[i] / counters[i].movements;
        return -1;
    }

    public synchronized double held(String activity) { return time(activity); }

    /** Classifies every window that is complete. Returns true when the prediction changed or was renewed. */
    public boolean update() {
        boolean changed = false;
        for (float[][] window = sensors.next(); window != null; window = sensors.next()) {
            double[] votes = model.votes(Features.of(window));
            boolean gap = sensors.takeBroken();
            double end = sensors.end();
            synchronized (this) { classify(votes, gap); countEarlier(end); }
            changed = true;
        }
        return changed;
    }

    private void classify(double[] votes, boolean gap) {
        if (gap) recent.clear();
        recent.add(votes);
        if (recent.size() > SMOOTH) recent.removeFirst();
        double[] average = new double[votes.length];
        for (double[] one : recent) for (int i = 0; i < one.length; i++) average[i] += one[i] / recent.size();
        int best = Model.best(average);
        int previous = current;
        current = average[best] >= SURE ? best : -1;
        if (chosen >= 0 && exercise(chosen) && current >= 0 && exercise(current)) current = chosen;     // any exercise is the picked one
        certain = current == previous || (chosen >= 0 && current == chosen) ? current : -1;
        ready = true;
        if (current >= 0) seconds[current] += STEP_SECONDS;
        boolean resting = current >= 0 && (is("sit") || is("std"));
        still = resting ? still + STEP_SECONDS : 0;
        longestStill = Math.max(longestStill, still);
        timeline.append(current < 0 ? "-" : Character.toString((char) ('a' + current)));
        if (timeline.length() > 3000) timeline.deleteCharAt(0);
    }

    private boolean is(String label) { return model.classes[current].equals(label); }

    private double time(String label) {
        for (int i = 0; i < seconds.length; i++) if (model.classes[i].equals(label)) return seconds[i];
        return 0;
    }

    public synchronized String activity() { return current < 0 ? (ready ? "unsure" : "waiting") : model.classes[current]; }
    public synchronized double walked() { return time("wlk") + time("jog"); }
    public synchronized double climbed() { return time("ups") + time("dws"); }
    public synchronized int walkGoal() { return walkGoal; }
    public synchronized int stairsGoal() { return stairsGoal; }

    /** The state for the web page, with the signal samples recorded after the given count. */
    public synchronized String json(long after) {
        long first = Math.max(after, Math.max(0, samples - WAVE));
        StringBuilder text = new StringBuilder("{\"activity\":\"").append(activity()).append("\",\"count\":").append(samples).append(",\"wave\":[");
        for (long i = first; i < samples; i++) text.append(i > first ? "," : "").append(wave[(int) (i % WAVE)]);
        text.append("],\"seconds\":{");
        for (int i = 0; i < seconds.length; i++) {
            text.append(i > 0 ? "," : "").append('"').append(model.classes[i]).append("\":").append(String.format(Locale.US, "%.1f", seconds[i]));
        }
        text.append("},\"repetitions\":{");
        for (int i = 0; i < counters.length; i++) text.append(i > 0 ? "," : "").append('"').append(counters[i].activity).append("\":").append(repetitions[i] / counters[i].movements);
        text.append("},\"chosen\":\"").append(chosen()).append("\",\"goals\":").append(goals).append(",\"classes\":\"").append(String.join(",", model.classes)).append("\",\"timeline\":\"").append(timeline.substring(Math.max(0, timeline.length() - 240)));
        return text.append(String.format(Locale.US, "\",\"walkGoal\":%d,\"stairsGoal\":%d,\"longestStill\":%.0f}", walkGoal, stairsGoal, longestStill)).toString();
    }
}
