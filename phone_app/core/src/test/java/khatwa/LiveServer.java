package khatwa;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.file.Path;

/**
 * Runs the phone code on a laptop with readings that arrive now: time,stream,x,y,z on each input line.
 * A line with the word "new" starts a new workout, and "choose sqt" counts only squats. Arguments: model.bin, web folder, port, code.
 */
public final class LiveServer {
    public static void main(String[] args) throws Exception {
        Session session = new Session(new Model(new FileInputStream(args[0])));
        new WebPage(session, name -> new FileInputStream(Path.of(args[1], name).toFile()), args[3], Integer.parseInt(args[2]));
        System.out.println("ready");
        String shown = "";
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        for (String line = in.readLine(); line != null; line = in.readLine()) {
            if (line.equals("new")) { session.reset(); continue; }
            if (line.startsWith("choose ")) { session.choose(line.substring(7)); continue; }
            String[] part = line.split(",");
            session.reading(Integer.parseInt(part[1]), Double.parseDouble(part[0]), Float.parseFloat(part[2]), Float.parseFloat(part[3]), Float.parseFloat(part[4]));
            if (!session.update()) continue;
            StringBuilder state = new StringBuilder(session.activity());
            for (String activity : new String[] {"sqt", "psh", "jmp", "jck"}) state.append(' ').append(activity).append('=').append(session.repetitions(activity));
            if (!shown.equals(state.toString())) System.out.println(shown = state.toString());
        }
    }
}
