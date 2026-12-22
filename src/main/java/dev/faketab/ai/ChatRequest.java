package dev.faketab.ai;

import dev.faketab.model.Mood;
import dev.faketab.model.Persona;

import java.util.List;

/**
 * Everything a backend needs to write one chat line.
 *
 * @param speaker who the bot is answering, or null for unprompted chatter
 * @param message what they said, or null
 * @param history recent lines as "name: text", oldest first
 */
public record ChatRequest(
        String botName, Persona persona, Mood mood,
        String speaker, String message,
        List<String> history, List<String> onlineNames,
        String serverName, String gamemode,
        boolean direct) {
}
