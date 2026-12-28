package khatwa.app;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import khatwa.Session;

/** Counts aloud, because the phone is in the pocket and nobody sees its screen. */
final class Coach {
    private static final String[][] EXERCISES = {{"sqt", "Squats"}, {"psh", "Push-ups"}, {"jmp", "Jumping"}, {"jck", "Jumping jacks"}, {"plk", "Plank"}, 
        {"wlk", "Walking"}, {"jog", "Jogging"}, {"ups", "Going up"}, {"dws", "Going down"}, {"sit", "Sitting"}, {"std", "Standing"}};
    private final TextToSpeech speech;
    private final Map<String, Integer> before = new HashMap<>();
    private volatile boolean ready;

    Coach(Context context) {
        speech = new TextToSpeech(context, status -> ready = status == TextToSpeech.SUCCESS);
    }

    void follow(Session session, Map<String, Integer> goals, boolean voice) {
        for (String[] exercise : EXERCISES) {
            String id = exercise[0];
            if (!session.chosen().isEmpty() && !session.chosen().equals(id)) continue;
            boolean plank = id.equals("plk"), daily = "wlk jog ups dws sit std".contains(id);
            int now = plank || daily ? (int) session.held(id) : session.repetitions(id);
            Integer last = before.put(id, now);
            if (last == null || now <= last) continue;
            int goal = goals.containsKey(id) ? goals.get(id) : Integer.MAX_VALUE;
            if (last < goal && now >= goal) say(exercise[1] + " done! Great job.", voice);
            else if (daily) continue;           // counting seconds aloud during a walk would be annoying
            else if (!plank) say(String.valueOf(now), voice);
            else if (now / 5 > last / 5) say(now / 5 * 5 + " seconds", voice);
        }
    }

    private void say(String words, boolean voice) {
        if (!voice || !ready) return;
        speech.setLanguage(Locale.US);
        speech.setSpeechRate(1.2f);
        speech.speak(words, TextToSpeech.QUEUE_FLUSH, null, "coach");
    }

    void close() { speech.shutdown(); }
}
