package dev.faketab.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/** First-order word chain trained only on the bundled chat lines, never on real players' messages. */
public final class MarkovChain {
    private static final String END = "";
    private final Map<String, List<String>> next = new HashMap<>();
    private final List<String> starts = new ArrayList<>();

    public MarkovChain(Collection<String> corpus) {
        for (String line : corpus) {
            if (line.contains("<")) continue;
            String[] words = line.strip().split("\\s+");
            if (words.length < 2) continue;
            starts.add(words[0]);
            for (int i = 0; i < words.length; i++) {
                next.computeIfAbsent(words[i], k -> new ArrayList<>()).add(i + 1 < words.length ? words[i + 1] : END);
            }
        }
    }

    public Optional<String> generate(Random random) {
        if (starts.isEmpty()) return Optional.empty();
        List<String> words = new ArrayList<>();
        String word = starts.get(random.nextInt(starts.size()));
        while (!word.equals(END) && words.size() < 12) {
            words.add(word);
            List<String> options = next.get(word);
            word = options.get(random.nextInt(options.size()));
        }
        return words.size() >= 3 && word.equals(END) ? Optional.of(String.join(" ", words)) : Optional.empty();
    }
}
