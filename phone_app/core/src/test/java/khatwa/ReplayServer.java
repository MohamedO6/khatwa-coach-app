package khatwa;

import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the phone code on a computer with saved raw sensor files: time,stream,x,y,z on each line.
 * Arguments: model.bin, web folder, port, code, speed, then the files. Speed 0 only prints the predictions.
 */
public final class ReplayServer {
    public static void main(String[] args) throws Exception {
        double speed = Double.parseDouble(args[4]);
        Model model = new Model(new FileInputStream(args[0]));
        Session live = new Session(model);
        if (speed > 0) new WebPage(live, name -> new FileInputStream(Path.of(args[1], name).toFile()), args[3], Integer.parseInt(args[2]));
        double offset = 0;
        do {
            for (int f = 5; f < args.length; f++) {
                Session session = speed > 0 ? live : new Session(model);
                List<String> lines = Files.readAllLines(Path.of(args[f]));
                List<String> answers = new ArrayList<>();
                double first = Double.parseDouble(lines.get(0).split(",")[0]), last = 0;
                long started = System.nanoTime();
                for (String line : lines) {
                    String[] part = line.split(",");
                    double time = Double.parseDouble(part[0]) - first;
                    if (speed > 0) while ((System.nanoTime() - started) / 1e9 * speed < time) Thread.sleep(2);
                    session.reading(Integer.parseInt(part[1]), offset + time, Float.parseFloat(part[2]), Float.parseFloat(part[3]), Float.parseFloat(part[4]));
                    if (session.update()) answers.add(session.activity());
                    last = time;
                }
                offset += last + 0.02;
                if (speed == 0) System.out.println(Path.of(args[f]).getFileName() + " " + String.join(" ", answers));
            }
        } while (speed > 0);
    }
}
