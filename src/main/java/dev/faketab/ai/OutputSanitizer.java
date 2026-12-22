package dev.faketab.ai;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Turns raw model output into a plausible chat line, or rejects it. */
public final class OutputSanitizer {
    private static final int MAX_WORDS = 14;
    private static final int MAX_CHARS = 90;

    private static final Pattern THINK = Pattern.compile("(?s)<think>.*?(</think>|$)");
    private static final Pattern SPECIAL = Pattern.compile("<\\|[^>]*\\|?>|</?s>|<[^>\\s]{1,20}>");
    private static final Pattern NON_CHAT = Pattern.compile("[^\\x20-\\x7E\\p{L}]");
    private static final Pattern MARKDOWN = Pattern.compile("[*_~`#>]{2,}|[*`#]");
    private static final Pattern LINK = Pattern.compile("https?://|www\\.|\\b[\\w-]+\\.(com|net|org|gg|io)\\b");
    private static final Pattern ASSISTANT = Pattern.compile(
            "as an ai|language model|assist you|how can i (help|assist)|i'?m here to|certainly|i apologi[sz]e"
                    + "|feel free to|is there anything|i cannot|i can't (assist|provide)|hope this helps"
                    + "|here'?s (a|an|the|my) |of course[,!]? (i|here)");
    /** A bot must never claim to be a person. */
    private static final Pattern CLAIMS_HUMAN = Pattern.compile(
            "\\b(not|no)\\s+(a\\s+|an\\s+)?(bot|ai|npc)\\b"
                    + "|\\b(i'?m|i am)\\s+(totally\\s+|actually\\s+|definitely\\s+)?(a\\s+)?(real|human|person|irl)\\b");

    private static final Pattern SLANG = Pattern.compile("\\b(ngl|tbh|bro|w|gg|idk|sec)\\b");

    private OutputSanitizer() {}

    public static Optional<String> clean(String raw, String botName, List<String> blockedWords) {
        if (raw == null) return Optional.empty();
        String text = THINK.matcher(raw).replaceAll("");
        text = SPECIAL.matcher(text).replaceAll(" ").strip();
        int newline = text.indexOf('\n');
        if (newline >= 0) text = text.substring(0, newline);
        text = text.replaceFirst("(?i)^\\s*[\"'\\[<]?" + Pattern.quote(botName) + "[\"'\\]>]?\\s*(says)?\\s*:\\s*", "");
        text = MARKDOWN.matcher(text).replaceAll("");
        text = NON_CHAT.matcher(text).replaceAll("");
        text = text.replace("\"", "").replaceAll("\\s+", " ").strip();
        text = text.replaceAll("^'+|'+$", "").strip().toLowerCase(Locale.ROOT);
        if (text.startsWith("/")) return Optional.empty();
        if (ASSISTANT.matcher(text).find() || CLAIMS_HUMAN.matcher(text).find() || LINK.matcher(text).find()) {
            return Optional.empty();
        }
        // Keep the first sentence when the model rambles.
        if (text.split(" ").length > MAX_WORDS || text.length() > MAX_CHARS) {
            text = text.split("(?<=[.!?])\\s", 2)[0];
        }
        String[] words = text.split(" ");
        if (words.length > MAX_WORDS || text.length() > MAX_CHARS) return Optional.empty();
        text = String.join(" ", Arrays.asList(words)).replaceAll("(?<![.])\\.$", "").strip();
        if (text.codePoints().noneMatch(Character::isLetterOrDigit)) return Optional.empty();
        // Small models sometimes just recite the slang from their instructions.
        if (SLANG.matcher(text).results().count() >= 4) return Optional.empty();
        for (String blocked : blockedWords) {
            if (!blocked.isBlank() && text.contains(blocked.toLowerCase(Locale.ROOT))) return Optional.empty();
        }
        return Optional.of(text);
    }

    /** 1.5 s plus 60 ms per character, capped at 7 s. */
    public static long typingDelayMillis(String text) {
        return Math.min(7000L, 1500L + 60L * text.length());
    }
}
