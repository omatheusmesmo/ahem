package dev.omatheusmesmo.ahem.cli;

import java.util.LinkedHashMap;
import java.util.Map;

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

    public void error(CliException e) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("error", true);
        fields.put("status", e.status());
        fields.put("title", e.title());
        fields.put("detail", e.detail());
        System.err.println(mapper.toJson(fields));
    }

    private static String render(Map<String, Object> fields) {
        int width = fields.keySet().stream().mapToInt(String::length).max().orElse(0);
        StringBuilder out = new StringBuilder();
        fields.forEach((key, value) -> out.append(String.format("%-" + width + "s  %s%n", key, value)));
        return out.toString().stripTrailing();
    }
}
