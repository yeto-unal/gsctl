package io.github.yetounal.gsctl.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.github.yetounal.gsctl.diff.ChangeType;
import io.github.yetounal.gsctl.diff.ExecutionPlan;
import io.github.yetounal.gsctl.diff.FieldChange;
import io.github.yetounal.gsctl.diff.ResourceChange;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PlanRenderer {

    private static final String RESET = "\u001B[0m";
    private static final String GREEN = "\u001B[32m";
    private static final String YELLOW = "\u001B[33m";
    private static final String RED = "\u001B[31m";
    private static final String DIM = "\u001B[2m";

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private PlanRenderer() {
    }

    public static void renderText(ExecutionPlan plan, PrintWriter out, boolean color) {
        if (plan.isEmpty()) {
            out.println("No changes. GeoServer matches the declared configuration.");
            return;
        }
        for (ResourceChange change : plan.changes()) {
            String symbol = switch (change.type()) {
                case CREATE -> color ? GREEN + "+" + RESET : "+";
                case UPDATE -> color ? YELLOW + "~" + RESET : "~";
                case DELETE -> color ? RED + "-" + RESET : "-";
            };
            String action = change.type().name().toLowerCase();
            out.printf("  %s %-6s %s%n", symbol, action, change.id().displayId());
            for (FieldChange fc : change.fieldChanges()) {
                if (change.type() == ChangeType.CREATE) {
                    out.printf("      %s = %s%n", fc.field(), formatVal(fc.after()));
                } else {
                    String arrow = color ? DIM + "->" + RESET : "->";
                    out.printf("      %s: %s %s %s%n", fc.field(), formatVal(fc.before()), arrow, formatVal(fc.after()));
                }
            }
        }
        out.println();
        out.printf("Plan: %d to create, %d to update, %d to delete.%n",
                plan.createCount(), plan.updateCount(), plan.deleteCount());
    }

    public static void renderJson(ExecutionPlan plan, PrintWriter out) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("inSync", plan.isEmpty());
        payload.put("summary", Map.of(
                "create", plan.createCount(),
                "update", plan.updateCount(),
                "delete", plan.deleteCount()
        ));
        List<Map<String, Object>> changes = plan.changes().stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", c.type().name());
            m.put("resource", c.id().displayId());
            m.put("kind", c.id().kind().label());
            m.put("workspace", c.id().workspace());
            m.put("name", c.id().name());
            m.put("changes", c.fieldChanges());
            return m;
        }).toList();
        payload.put("changes", changes);
        out.println(JSON.writeValueAsString(payload));
    }

    private static String formatVal(String val) {
        return val == null ? "<null>" : "\"" + val + "\"";
    }
}
