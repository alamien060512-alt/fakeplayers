package dev.faketab.ai;

import java.util.ArrayList;
import java.util.List;

/** Builds a compact prompt that fits a small context window. */
public final class PromptBuilder {
    private PromptBuilder() {}

    public record Prompt(String system, String user) {}

    public static Prompt build(ChatRequest r, int historyChars) {
        String system = "You write one Minecraft chat line as " + r.botName() + ", a young player on "
                + r.serverName() + " (" + r.gamemode() + "). Interests: " + r.persona().interests()
                + ". Mood: " + r.mood().key() + ". Style: lowercase, casual slang (ngl, tbh, bro, w, gg, idk, sec),"
                + " one short sentence of 3 to 14 words, no emojis, no quotes. Never sound like an assistant."
                + " Do not bring up being an AI, but never claim to be human or real."
                + " Online: " + String.join(", ", r.onlineNames().stream().limit(8).toList()) + ".";

        List<String> recent = new ArrayList<>();
        int used = 0;
        for (int i = r.history().size() - 1; i >= 0; i--) {
            String line = r.history().get(i);
            if (line.length() > 120) line = line.substring(0, 120);
            used += line.length() + 1;
            if (used > historyChars) break;
            recent.add(0, line);
        }
        StringBuilder user = new StringBuilder();
        if (!recent.isEmpty()) {
            user.append(r.direct() ? "Private messages so far:\n" : "Recent chat:\n");
            recent.forEach(line -> user.append(line).append('\n'));
        }
        if (r.speaker() != null && r.message() != null) {
            String message = r.message().length() > 200 ? r.message().substring(0, 200) : r.message();
            user.append(r.speaker()).append(r.direct() ? " messages you: " : " says: ").append(message)
                    .append("\nReply with only your line.");
        } else {
            user.append("Say something new about what you are doing. Reply with only your line.");
        }
        return new Prompt(system, user.toString());
    }
}
