package dev.faketab.ai;

import java.util.Locale;
import java.util.regex.Pattern;

/** Detects someone asking whether they are talking to a bot. Such questions get an honest answer. */
public final class BotQuestion {
    private static final String THING = "(bot|bots|ai|a\\.i\\.|npc|npcs|robot|chatgpt|gpt|human|real|fake|person|program|script)";
    private static final Pattern QUESTION = Pattern.compile(
            // "are you a bot", "r u real", "is this a bot", "is Steve fake"
            "\\b(are|r|is)\\s+(you|u|ya|this|that|he|she|they|it|everyone|anyone|any\\s?one|\\w{2,16})\\s+"
                    + "(all\\s+|guys\\s+|actually\\s+|even\\s+|really\\s+)?(a\\s+|an\\s+)?(real\\s+)?" + THING + "\\b"
                    // "you a bot?", "u real?"
                    + "|\\b(you|u|ur|youre|you're)\\s+(a\\s+|an\\s+)?(bot|ai|npc|robot|real|human|fake)\\b"
                    // "bot?", "are there bots here"
                    + "|^\\s*" + THING + "\\s*\\?+\\s*$|\\b(are|r)\\s+there\\s+(any\\s+)?(bots|fake)");

    private BotQuestion() {}

    public static boolean matches(String message) {
        return message != null && QUESTION.matcher(message.toLowerCase(Locale.ROOT)).find();
    }
}
