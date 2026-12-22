package dev.faketab.ai;

import dev.faketab.model.Persona;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

/** Intent matching plus canned lines with anti-repeat history. Always available, thread-safe. */
public final class ContextualEngine {
    public enum Intent {
        HONEST_BOT("honest-bot"), GREETING("greeting"), HOW_ARE_YOU("how-are-you"), WHERE("where"), TRADE("trade"),
        HELP("help"), THANKS("thanks"), BYE("bye"), LAG("lag"), GG("gg"), WELCOME("welcome"), HYPE("hype"),
        F("f"), GENERAL("general"), AMBIENT("ambient");

        private final String key;

        Intent(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    private static final Map<Intent, Pattern> PATTERNS = new java.util.LinkedHashMap<>();

    static {
        PATTERNS.put(Intent.HOW_ARE_YOU, Pattern.compile("\\bhow (are|r) (you|u|ya|yall)\\b|\\bhbu\\b|\\bhru\\b"));
        PATTERNS.put(Intent.GREETING, Pattern.compile("^(hi+|hey+|hello+|yo+|sup|wsg|wassup)\\b"));
        PATTERNS.put(Intent.THANKS, Pattern.compile("\\b(ty|thx|thanks|thank you|tysm)\\b"));
        PATTERNS.put(Intent.BYE, Pattern.compile("\\b(bye|cya|gn|goodnight|gtg|see ya)\\b"));
        PATTERNS.put(Intent.GG, Pattern.compile("\\bgg(s|wp)?\\b"));
        PATTERNS.put(Intent.LAG, Pattern.compile("\\blag(gy|ging)?\\b|\\btps\\b"));
        PATTERNS.put(Intent.TRADE, Pattern.compile("\\b(trade|trading|buy|buying|sell|selling|price)\\b"));
        PATTERNS.put(Intent.WHERE, Pattern.compile("\\bwhere\\b|\\bcoords\\b"));
        PATTERNS.put(Intent.HELP, Pattern.compile("\\bhelp\\b|\\bcan (someone|anyone|you|u)\\b|\\bdoes anyone\\b"));
    }

    private static final int MEMORY = 40;

    private final Map<String, List<String>> lines;
    private final Map<String, List<String>> personaLines;
    private final MarkovChain markov;
    private final Deque<String> recent = new ArrayDeque<>();
    private final Random random;

    public ContextualEngine(Map<String, List<String>> lines, Map<String, List<String>> personaLines, Random random) {
        this.lines = lines;
        this.personaLines = personaLines;
        this.random = random;
        List<String> corpus = new ArrayList<>();
        corpus.addAll(lines.getOrDefault("ambient", List.of()));
        personaLines.values().forEach(corpus::addAll);
        this.markov = new MarkovChain(corpus);
    }

    public static Intent classify(String message) {
        if (message == null) return Intent.AMBIENT;
        if (BotQuestion.matches(message)) return Intent.HONEST_BOT;
        String lower = message.toLowerCase(Locale.ROOT).strip();
        return PATTERNS.entrySet().stream()
                .filter(e -> e.getValue().matcher(lower).find())
                .map(Map.Entry::getKey)
                .findFirst().orElse(Intent.GENERAL);
    }

    public String reply(Intent intent, Persona persona, String speaker) {
        List<String> pool = new ArrayList<>(lines.getOrDefault(intent.key(), List.of()));
        if (intent == Intent.HONEST_BOT && pool.isEmpty()) pool.add("yeah im a bot");
        if (intent == Intent.AMBIENT) {
            List<String> own = personaLines.getOrDefault(persona.key(), List.of());
            if (!own.isEmpty() && random.nextInt(3) != 0) pool = new ArrayList<>(own);
        }
        synchronized (this) {
            if (intent == Intent.AMBIENT && random.nextInt(8) == 0) {
                var generated = markov.generate(random);
                if (generated.isPresent() && !recent.contains(generated.get())) {
                    remember(generated.get());
                    return generated.get();
                }
            }
            if (pool.isEmpty()) pool.add("lol");
            List<String> fresh = pool.stream().filter(l -> !recent.contains(l)).toList();
            List<String> from = fresh.isEmpty() ? pool : fresh;
            String line = from.get(random.nextInt(from.size()));
            remember(line);
            return line.replace("<speaker>", speaker == null ? "" : speaker).strip();
        }
    }

    private void remember(String line) {
        recent.remove(line);
        recent.addLast(line);
        while (recent.size() > MEMORY) recent.removeFirst();
    }
}
