package dev.omatheusmesmo.ahem.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.Tool;

/**
 * Checks the tool and resource names that the CLI's skill and the MCP documentation use against the
 * tools this server declares. A name in backticks with an underscore is read as a tool name, and so is a
 * declared tool without one.
 */
class SkillMatchesToolsTest {

    private static final Path SKILL = Path.of("../ahem-cli/src/main/resources/skill/ahem");
    private static final Path MCP_PAGE = Path.of("../docs/content/docs/mcp/index.md");
    private static final Pattern TOOL_NAME = Pattern.compile("`([a-z]+(?:_[a-z]+)+)`");
    private static final Pattern RESOURCE = Pattern.compile("(ahem://[a-z/]+)");

    @Test
    void skillNamesOnlyToolsAndResourcesThatExist() throws IOException {
        StringBuilder text = new StringBuilder();
        try (Stream<Path> files = Files.walk(SKILL)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                text.append(Files.readString(file)).append('\n');
            }
        }
        assertNamesExist(text.toString());
    }

    @Test
    void skillListsEveryTool() throws IOException {
        assertEquals(tools(), toolsNamedIn(Files.readString(SKILL.resolve("references/mcp.md"))));
    }

    @Test
    void mcpPageListsEveryToolAndOnlyThose() throws IOException {
        String page = Files.readString(MCP_PAGE);
        assertNamesExist(page);
        assertEquals(tools(), toolsNamedIn(page));
    }

    private static void assertNamesExist(String text) {
        Set<String> unknown = new TreeSet<>(matches(TOOL_NAME, text));
        unknown.removeAll(tools());
        assertEquals(Set.of(), unknown);
        for (String resource : matches(RESOURCE, text)) {
            assertEquals(McpCalendarResource.CALENDAR_RULES_URI, resource);
        }
    }

    private static Set<String> toolsNamedIn(String text) {
        Set<String> names = matches(TOOL_NAME, text);
        tools().stream()
                .filter(tool -> !tool.contains("_") && text.contains("`" + tool + "`"))
                .forEach(names::add);
        return names;
    }

    private static Set<String> tools() {
        Set<String> names = new TreeSet<>();
        for (Class<?> type : List.of(McpReadTools.class, McpWriteTools.class, McpApprovalTools.class,
                McpCompositionTools.class)) {
            for (Method method : type.getDeclaredMethods()) {
                Tool tool = method.getAnnotation(Tool.class);
                if (tool != null) {
                    names.add(tool.name());
                }
            }
        }
        names.add(McpScheduleTool.SCHEDULE_TOOL_NAME);
        assertTrue(names.size() > 10, names::toString);
        return names;
    }

    private static Set<String> matches(Pattern pattern, String text) {
        Set<String> found = new TreeSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }
}
