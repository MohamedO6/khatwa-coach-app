package khatwa;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FileInputStream;
import java.util.stream.IntStream;

/** Checks that the phone code and the Python code agree on every local window. */
public final class CompareWithPython {
    public static void main(String[] args) throws Exception {
        Model model = new Model(new FileInputStream(args[0]));
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(args[1]), 1 << 20))) {
            int count = in.readInt();
            float[][][] windows = new float[count][SensorWindow.SAMPLES][12];
            for (float[][] window : windows) for (float[] sample : window) for (int i = 0; i < 12; i++) sample[i] = in.readFloat();
            float[][] expected = new float[count][Features.COUNT];
            for (float[] row : expected) for (int i = 0; i < row.length; i++) row[i] = in.readFloat();
            int[][] labels = new int[4][count];
            for (int[] row : labels) for (int i = 0; i < count; i++) row[i] = in.readInt();

            int[][] found = new int[4][count];
            double[] worst = new double[Features.COUNT];
            IntStream.range(0, count).parallel().forEach(w -> {
                float[] features = Features.of(windows[w]);
                synchronized (worst) {
                    for (int i = 0; i < worst.length; i++) worst[i] = Math.max(worst[i], Math.abs(features[i] - expected[w][i]) / (1 + Math.abs(expected[w][i])));
                }
                int[] choices = model.choices(features);
                for (int m = 0; m < 3; m++) found[m][w] = choices[m];
                found[3][w] = Model.best(model.votes(features));
            });
            double largest = 0;
            for (int i = 0; i < worst.length; i++) {
                if (worst[i] > 1e-3) System.out.println("feature " + i + " differs by " + worst[i]);
                largest = Math.max(largest, worst[i]);
            }
            System.out.println("largest feature difference " + largest);
            String[] names = {"svm", "trees", "logistic", "vote"};
            for (int m = 0; m < 4; m++) {
                int same = 0;
                for (int w = 0; w < count; w++) if (found[m][w] == labels[m][w]) same++;
                System.out.println(names[m] + ": same answer in " + same + " of " + count);
            }
            long start = System.nanoTime();
            for (int w = 0; w < 100; w++) model.votes(Features.of(windows[w]));
            System.out.println("one window takes " + (System.nanoTime() - start) / 100 / 1000000.0 + " ms on this computer");
        }
    }
}
