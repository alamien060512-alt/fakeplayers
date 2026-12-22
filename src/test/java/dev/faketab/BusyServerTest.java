package dev.faketab;

import dev.faketab.ai.AiService;
import dev.faketab.ai.ChatRequest;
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

/** A full history and a long online list must still fit the context window. */
@EnabledIfSystemProperty(named = "faketab.aiDataDir", matches = ".+")
class BusyServerTest {
    @Test
    void modelStillAnswersWithFullHistory() throws Exception {
        try (AiService service = new AiService(Path.of(System.getProperty("faketab.aiDataDir")), Logger.getLogger("test"))) {
            service.configure(Settings.from(resource("config.yml")).ai(),
                    new Messages(resource("messages.yml")).contextualEngine());
            for (int i = 0; i < 120 && !service.local().ready(); i++) Thread.sleep(500);
            List<String> names = List.of("xXDarkSlayer99Xx", "ItzVortex_2011", "qSoren_PvP_77", "MiloCraft_x9",
                    "Vexel_04", "TobyBuilds", "zKryo_1337", "AidenPlayz_YT");
            List<String> history = names.stream()
                    .map(n -> n + ": yo did anyone see the new base by spawn, its huge ngl 1234 5678").toList();
            int fromModel = 0;
            for (int i = 0; i < 4; i++) {
                var reply = service.generate(new ChatRequest("KairoMC", Persona.MINER, Mood.CHILL, names.get(0),
                        "what do you think about it, wanna go check it out with me later?", history, names,
                        "our server", "survival smp", false)).get(60, TimeUnit.SECONDS);
                System.out.println("busy -> [" + reply.backend() + "] " + reply.text());
                if (reply.backend().name().equals("LOCAL")) fromModel++;
            }
            assertTrue(fromModel > 0, "prompt did not fit: every reply fell back to canned lines");
        }
    }

    private static YamlConfiguration resource(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(BusyServerTest.class.getResourceAsStream("/" + name)), StandardCharsets.UTF_8));
    }
}
