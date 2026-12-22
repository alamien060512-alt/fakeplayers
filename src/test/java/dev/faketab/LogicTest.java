package dev.faketab;

import dev.faketab.ai.BotQuestion;
import dev.faketab.ai.ContextualEngine;
import dev.faketab.ai.OutputSanitizer;
import dev.faketab.chat.Messages;
import dev.faketab.model.Persona;
import dev.faketab.model.Theme;
import dev.faketab.profile.NameGenerator;
import dev.faketab.schedule.DayPhase;
import dev.faketab.schedule.Population;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LogicTest {
    private static YamlConfiguration resource(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(LogicTest.class.getResourceAsStream("/" + name)), StandardCharsets.UTF_8));
    }

    @Test
    void generatesValidUniqueNamesForEveryTheme() {
        NameGenerator generator = new NameGenerator(new Random(1));
        Set<String> taken = new HashSet<>();
        for (Theme theme : Theme.values()) {
            for (int i = 0; i < 300; i++) {
                String name = generator.generate(theme, n -> taken.contains(n.toLowerCase())).orElseThrow();
                assertTrue(NameGenerator.isValid(name), name);
                assertTrue(taken.add(name.toLowerCase()), name);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"are you a bot?", "r u real", "KairoMC are you a bot", "is Luna_09 a bot?",
            "u a bot??", "are you actually human", "bot?", "are there any bots here", "is this a real person",
            "yo are u an ai"})
    void spotsHonestyQuestions(String message) {
        assertTrue(BotQuestion.matches(message), message);
    }

    @ParameterizedTest
    @ValueSource(strings = {"nice base", "are you coming to the nether", "i built a robot statue",
            "are you ready", "that fight was fake lag"})
    void ignoresOrdinaryChat(String message) {
        assertFalse(BotQuestion.matches(message), message);
    }

    @Test
    void sanitizerCleansModelOutput() {
        assertEquals("ngl that build is sick",
                OutputSanitizer.clean("Steve: \"Ngl that **build** is sick 😂.\"<|im_end|>", "Steve", List.of()).orElseThrow());
        assertEquals("yeah sure",
                OutputSanitizer.clean("<think>hmm</think>yeah sure\nAnother line", "Steve", List.of()).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"As an AI, I cannot do that.", "How can I assist you today?", "no im not a bot",
            "im a real person lol", "w, bro, idk, sec, ngl, tbh", "i am human", "check out www.example.com", "/op me", "", "😂😂",
            "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen"})
    void sanitizerRejects(String raw) {
        assertTrue(OutputSanitizer.clean(raw, "Steve", List.of()).isEmpty(), raw);
    }

    @Test
    void sanitizerHonoursBlockedWordsAndDelay() {
        assertTrue(OutputSanitizer.clean("you absolute noob", "Steve", List.of("noob")).isEmpty());
        assertEquals(2100, OutputSanitizer.typingDelayMillis("0123456789"));
        assertEquals(7000, OutputSanitizer.typingDelayMillis("x".repeat(200)));
    }

    @Test
    void phasesWrapAroundMidnight() {
        Map<DayPhase, DayPhase.Window> none = Map.of();
        assertEquals(DayPhase.NIGHT, DayPhase.at(2, none));
        assertEquals(DayPhase.NIGHT, DayPhase.at(23, none));
        assertEquals(DayPhase.MORNING, DayPhase.at(6, none));
        assertEquals(DayPhase.AFTERNOON, DayPhase.at(16, none));
        assertEquals(DayPhase.EVENING, DayPhase.at(17, none));
    }

    @Test
    void populationRespectsFloorScheduleAndSlots() {
        assertEquals(7, Population.desired(3, 0, -1, 10, 100));
        assertEquals(0, Population.desired(15, 7, -1, 10, 100));
        assertEquals(12, Population.desired(3, 0, 12, 10, 100));
        assertEquals(5, Population.desired(3, 5, -1, 0, 100));
        assertEquals(2, Population.desired(18, 0, 50, 0, 20));
    }

    @Test
    void contextualEngineAnswersByIntentAndAvoidsRepeats() {
        ContextualEngine engine = new Messages(resource("messages.yml")).contextualEngine();
        assertEquals(ContextualEngine.Intent.GREETING, ContextualEngine.classify("hey everyone"));
        assertEquals(ContextualEngine.Intent.HONEST_BOT, ContextualEngine.classify("are you a bot"));
        assertTrue(engine.reply(ContextualEngine.Intent.HONEST_BOT, Persona.MINER, "Alex").contains("bot"));
        String first = engine.reply(ContextualEngine.Intent.GG, Persona.MINER, "Alex");
        String second = engine.reply(ContextualEngine.Intent.GG, Persona.MINER, "Alex");
        assertNotEquals(first, second);
        for (int i = 0; i < 500; i++) {
            assertFalse(engine.reply(ContextualEngine.Intent.AMBIENT, Persona.FARMER, null).isBlank());
        }
    }

    @Test
    void bundledConfigParses() {
        Settings settings = Settings.from(resource("config.yml"));
        assertEquals(4, settings.phases().size());
        assertEquals(45, settings.phases().get(DayPhase.MORNING).minPercent());
        assertEquals(2, settings.ai().threads());
        assertTrue(settings.ai().wantsLocal());
        assertFalse(settings.payWithdraws());
    }
}
