package dev.faketab;

import dev.faketab.ai.AiService;
import dev.faketab.ai.AiSettings;
import dev.faketab.ai.ChatRequest;
import dev.faketab.ai.LocalBackend;
import dev.faketab.chat.Messages;
import dev.faketab.model.Mood;
import dev.faketab.model.Persona;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Downloads (once) and runs the real model. */
@EnabledIfSystemProperty(named = "faketab.aiDataDir", matches = ".+")
class LocalAiTest {
    @Test
    void downloadsLoadsGeneratesAndCloses() throws Exception {
        AiSettings ai = Settings.from(resource("config.yml")).ai();
        Path data = Path.of(System.getProperty("faketab.aiDataDir"));
        try (AiService service = new AiService(data, Logger.getLogger("test"))) {
            service.configure(ai, new Messages(resource("messages.yml")).contextualEngine());
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(10);
            while (!service.local().ready() && System.nanoTime() < deadline) {
                LocalBackend.State state = service.local().state();
                assertFalse(state == LocalBackend.State.FAILED || state == LocalBackend.State.LOW_MEMORY,
                        service.local().detail());
                Thread.sleep(500);
            }
            assertTrue(service.local().ready(), service.local().detail());

            int fromModel = 0;
            for (String message : List.of("what are you building?", "anyone wanna trade", "just found diamonds",
                    "hey how are you", "where is your base", "gg that was close")) {
                long start = System.currentTimeMillis();
                AiService.Reply reply = service.generate(new ChatRequest("KairoMC", Persona.BUILDER, Mood.CHILL,
                                "Alex", message, List.of("Alex: hi", "KairoMC: yo"), List.of("Alex", "KairoMC"),
                                "our server", "survival smp", false))
                        .get(60, TimeUnit.SECONDS);
                System.out.println(message + " -> [" + reply.backend() + " " + (System.currentTimeMillis() - start)
                        + " ms] " + reply.text());
                if (reply.backend() == AiSettings.Backend.LOCAL) fromModel++;
            }
            assertTrue(fromModel > 0, "the model never produced a usable line");
        }
    }

    private static YamlConfiguration resource(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(LocalAiTest.class.getResourceAsStream("/" + name)), StandardCharsets.UTF_8));
    }
}
