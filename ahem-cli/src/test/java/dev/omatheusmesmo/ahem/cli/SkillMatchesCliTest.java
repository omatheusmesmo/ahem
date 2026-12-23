package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.cli.command.AhemRootCommand;

/**
 * Checks every command, option and role that the skill and the CLI documentation name against the real
 * command tree and the server's roles. MCP tool names are checked in {@code ahem-mcp}.
 */
class SkillMatchesCliTest {

    private static final Path SKILL = Path.of("src/main/resources/skill/ahem");
    private static final Path CLI_PAGE = Path.of("../docs/content/docs/cli/index.md");
    private static final Path ROLES = Path.of("../ahem-server/src/main/java/dev/omatheusmesmo/ahem/domain/Role.java");
    private static final Path PROBLEMS = Path
            .of("../ahem-server/src/main/java/dev/omatheusmesmo/ahem/adapter/in/problem/ProblemType.java");

    private static final Pattern FENCE = Pattern.compile("(?ms)^```[^\n]*\n(.*?)^```");
    private static final Pattern SPAN = Pattern.compile("`([^`\n]+)`");

    record Node(Set<String> options, Map<String, Node> children) {
    }

    private final Node root = rootNode();

    @Test
    void skillNamesOnlyCommandsAndOptionsThatExist() throws IOException {
        assertDocumentMatches(skillText(), 40);
    }

    @Test
    void cliPageNamesOnlyCommandsAndOptionsThatExist() throws IOException {
        assertDocumentMatches(Files.readString(CLI_PAGE), 40);
    }

    @Test
    void cliPageListsEveryCommand() throws IOException {
        String page = Files.readString(CLI_PAGE);
        List<String> missing = new ArrayList<>();
        leaves("ahem", root).forEach(command -> {
            if (!Pattern.compile(Pattern.quote(command) + "(?![a-z-])").matcher(page).find()) {
                missing.add(command);
            }
        });
        assertEquals(List.of(), missing);
    }

    @Test
    void skillNamesExactlyTheRolesOfTheServer() throws IOException {
        Set<String> roles = matches(Pattern.compile("(?m)^ {4}([A-Z]+)[,;]$"), Files.readString(ROLES)).stream()
                .map(role -> role.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        assertEquals(4, roles.size(), roles::toString);
        String skill = skillText();

        Set<String> table = matches(Pattern.compile("(?m)^\\| `([a-z]+)` \\|"),
                section(Files.readString(SKILL.resolve("SKILL.md")), "## Roles"));
        Set<String> mentioned = matches(Pattern.compile("`([a-z]+)` (?:role|key)\\b"), skill);

        assertEquals(roles, table);
        assertTrue(roles.containsAll(mentioned), mentioned::toString);
    }

    @Test
    void skillNamesOnlyProblemTypesTheServerSends() throws IOException {
        Set<String> sent = matches(Pattern.compile("(?m)^ {4}[A-Z_]+\\(\"([a-z-]+)\", \\d{3}, "), Files.readString(PROBLEMS));
        Set<String> named = matches(Pattern.compile("urn:ahem:problem:([a-z-]+)"), skillText());

        assertFalse(named.isEmpty());
        assertTrue(sent.containsAll(named), named::toString);
    }

    @Test
    void skillFrontMatterFollowsTheAgentSkillsFormat() throws IOException {
        String skill = Files.readString(SKILL.resolve("SKILL.md"));
        assertTrue(skill.startsWith("---\nname: ahem\ndescription: "));
        String description = matches(Pattern.compile("(?m)^description: (.+)$"), skill).iterator().next();
        assertTrue(description.length() <= 1024, () -> String.valueOf(description.length()));
        assertTrue(!description.contains(": "), "a colon followed by a space breaks the YAML value");
        for (String link : matches(Pattern.compile("\\]\\((references/[^)]+)\\)"), skill)) {
            assertTrue(Files.isRegularFile(SKILL.resolve(link)), link);
        }
    }

    private void assertDocumentMatches(String text, int minimumCommands) {
        List<String> problems = new ArrayList<>();
        Set<String> allOptions = new HashSet<>();
        collectOptions(root, allOptions);
        int commands = 0;

        List<String> candidates = new ArrayList<>();
        Matcher fence = FENCE.matcher(text);
        while (fence.find()) {
            fence.group(1).lines().forEach(line -> candidates.add(line.strip()));
        }
        Matcher span = SPAN.matcher(FENCE.matcher(text).replaceAll(""));
        while (span.find()) {
            candidates.add(span.group(1));
        }

        for (String candidate : candidates) {
            if (candidate.startsWith("ahem ")) {
                commands++;
                check(candidate, problems);
            } else if (candidate.startsWith("--")) {
                String option = candidate.split("[ =]")[0].substring(2);
                if (!allOptions.contains(option)) {
                    problems.add("unknown option --" + option);
                }
            }
        }
        assertEquals(List.of(), problems);
        int found = commands;
        assertTrue(found >= minimumCommands, () -> "only " + found + " commands found");
    }

    private void check(String line, List<String> problems) {
        String[] words = line.replaceAll("\"[^\"]*\"", "value").split("\\s+");
        Node node = root;
        int index = 1;
        while (index < words.length && node.children().containsKey(words[index])) {
            node = node.children().get(words[index]);
            index++;
        }
        if (!node.children().isEmpty() && index < words.length && !words[index].startsWith("-")) {
            problems.add("unknown command in: " + line);
            return;
        }
        for (; index < words.length; index++) {
            if (words[index].startsWith("--") && !node.options().contains(words[index].substring(2))) {
                problems.add("unknown option " + words[index] + " in: " + line);
            }
        }
    }

    private static Node rootNode() {
        Node node = node(AhemRootCommand.class);
        node.options().add("version");
        return node;
    }

    private static Node node(Class<?> command) {
        CommandDefinition definition = command.getAnnotation(CommandDefinition.class);
        Set<String> options = new HashSet<>();
        options.add("help");
        collectFields(command, options);
        Map<String, Node> children = new LinkedHashMap<>();
        for (Class<?> child : definition.groupCommands()) {
            children.put(child.getAnnotation(CommandDefinition.class).name(), node(child));
        }
        return new Node(options, children);
    }

    private static void collectFields(Class<?> type, Set<String> options) {
        for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                Option option = field.getAnnotation(Option.class);
                OptionList list = field.getAnnotation(OptionList.class);
                if (option != null) {
                    options.add(option.name().isEmpty() ? field.getName() : option.name());
                }
                if (list != null) {
                    options.add(list.name().isEmpty() ? field.getName() : list.name());
                }
                if (field.isAnnotationPresent(Mixin.class)) {
                    collectFields(field.getType(), options);
                }
            }
        }
    }

    private static void collectOptions(Node node, Set<String> options) {
        options.addAll(node.options());
        node.children().values().forEach(child -> collectOptions(child, options));
    }

    private static List<String> leaves(String path, Node node) {
        if (node.children().isEmpty()) {
            return List.of(path);
        }
        return node.children().entrySet().stream()
                .flatMap(entry -> leaves(path + " " + entry.getKey(), entry.getValue()).stream()).toList();
    }

    private static String skillText() throws IOException {
        StringBuilder text = new StringBuilder();
        try (Stream<Path> files = Files.walk(SKILL)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                text.append(Files.readString(file)).append('\n');
            }
        }
        return text.toString();
    }

    private static String section(String text, String heading) {
        int start = text.indexOf(heading);
        assertTrue(start >= 0, heading);
        int end = text.indexOf("\n## ", start + heading.length());
        return end < 0 ? text.substring(start) : text.substring(start, end);
    }

    private static Set<String> matches(Pattern pattern, String text) {
        Set<String> found = new HashSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }
}
