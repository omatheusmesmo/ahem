package dev.omatheusmesmo.ahem.cli;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import io.hyperfoil.tools.jjq.mapper.JqMapper;

public class CliOutput {

    private final JqMapper mapper;
    private final boolean table;

    public CliOutput(JqMapper mapper, boolean table, boolean pretty) {
        this.mapper = pretty ? mapper.toBuilder().prettyPrint(true).build() : mapper;
        this.table = table;
    }

    public void print(Map<String, Object> fields) {
        if (table) {
            System.out.println(render(fields));
        } else {
            System.out.println(mapper.toJson(fields));
        }
    }

    public void printList(List<Map<String, Object>> rows) {
        if (table) {
            if (rows.isEmpty()) {
                System.out.println("(none)");
                return;
            }
            List<String> keys = new ArrayList<>(rows.getFirst().keySet());
            System.out.println(String.join("  ", keys));
            for (Map<String, Object> row : rows) {
                System.out.println(keys.stream().map(key -> String.valueOf(row.get(key)))
                        .collect(Collectors.joining("  ")));
            }
        } else {
            System.out.println(mapper.toJson(rows));
        }
    }

    public void printRaw(Object value) {
        System.out.println(table ? String.valueOf(value) : mapper.toJson(value));
    }

    public String toJson(Object value) {
        return mapper.toJson(value);
    }

    public void error(CliException e) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("error", true);
        fields.put("status", e.status());
        fields.put("title", e.title());
        fields.put("detail", e.detail());
        fields.put("instance", e.instance());
        fields.put("errorId", e.errorId());
        if (e.retryAfterSeconds() != null) {
            fields.put("retryAfterSeconds", e.retryAfterSeconds());
        }
        System.err.println(mapper.toJson(fields));
    }

    private static String render(Map<String, Object> fields) {
        int width = fields.keySet().stream().mapToInt(String::length).max().orElse(0);
        StringBuilder out = new StringBuilder();
        fields.forEach((key, value) -> out.append(String.format("%-" + width + "s  %s%n", key, value)));
        return out.toString().stripTrailing();
    }
}
