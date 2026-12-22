package dev.omatheusmesmo.ahem.docs;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import io.quarkus.qute.TemplateData;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

/**
 * The files of the Agent Skill shipped in the CLI, for the page that shows them. The site test fails
 * when a file listed here is missing.
 */
@Named("agentSkill")
@ApplicationScoped
public class AgentSkill {

    private static final List<String> FILES = List.of("SKILL.md", "references/cli.md", "references/mcp.md",
            "references/kit.md");

    public List<SkillFile> getFiles() {
        return FILES.stream().map(name -> new SkillFile(name, read(name))).toList();
    }

    private static String read(String name) {
        try (InputStream stream = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("agent-skill/ahem/" + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing skill file " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @TemplateData
    public record SkillFile(String name, String content) {
    }
}
