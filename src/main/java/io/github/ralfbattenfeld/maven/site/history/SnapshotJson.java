package io.github.ralfbattenfeld.maven.site.history;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Serializes and deserializes the findings history — a JSON array of
 * {@link Snapshot} objects — in the format stored in the history file:
 *
 * <pre>
 * [
 *   {"timestamp":"2026-12-20T11:00:00Z","version":"1.2.0","release":true,"modules":3,
 *    "project":"org.apache:commons-compress","reported":["PMD","SPOTBUGS","CPD"],
 *    "tools":{"SPOTBUGS":{"total":583,"severities":{"HIGH":1,"MEDIUM":582}}}}
 * ]
 * </pre>
 *
 * <p>Tools without findings are omitted, and missing tools are read back as
 * zero, which keeps the file small. The optional {@code project} and
 * {@code reported} fields are written only when known — history files of
 * older versions omit them and keep working (their snapshots simply claim no
 * project and every tool).</p>
 *
 * <p>Each snapshot is written on a single line so that diffs of the committed
 * history file stay readable.</p>
 */
public final class SnapshotJson {

    private SnapshotJson() {
        // utility class
    }

    /**
     * Serializes the snapshots into the JSON array format of the history file.
     */
    public static String write(List<Snapshot> snapshots) {
        if (snapshots == null || snapshots.isEmpty()) {
            return "[]";
        }
        StringBuilder json = new StringBuilder(64 * snapshots.size());
        json.append("[\n");
        for (int i = 0; i < snapshots.size(); i++) {
            json.append("  ").append(snapshotJson(snapshots.get(i)));
            if (i < snapshots.size() - 1) {
                json.append(',');
            }
            json.append('\n');
        }
        json.append(']');
        return json.toString();
    }

    /**
     * Deserializes the JSON array format of the history file.
     *
     * @throws IllegalArgumentException if the text is not a valid history document
     */
    public static List<Snapshot> read(String json) {
        Object root = Json.parse(json);
        if (!(root instanceof List<?> array)) {
            throw new IllegalArgumentException("The findings history must be a JSON array of snapshots");
        }
        List<Snapshot> snapshots = new ArrayList<>(array.size());
        for (Object item : array) {
            if (!(item instanceof Map<?, ?> object)) {
                throw new IllegalArgumentException("Every history entry must be a JSON object");
            }
            snapshots.add(toSnapshot(object));
        }
        return snapshots;
    }

    private static String snapshotJson(Snapshot snapshot) {
        StringBuilder json = new StringBuilder(128);
        json.append("{\"timestamp\":").append(quote(snapshot.getTimestamp().toString()));
        json.append(",\"version\":").append(quote(snapshot.getVersion()));
        json.append(",\"release\":").append(snapshot.isRelease());
        json.append(",\"modules\":").append(snapshot.getModulesScanned());
        if (snapshot.getProject() != null) {
            json.append(",\"project\":").append(quote(snapshot.getProject()));
        }
        if (snapshot.getReportedTools() != null) {
            json.append(",\"reported\":[");
            boolean first = true;
            for (Tool tool : snapshot.getReportedTools()) {
                if (!first) {
                    json.append(',');
                }
                first = false;
                json.append(quote(tool.name()));
            }
            json.append(']');
        }
        json.append(",\"tools\":{");
        boolean first = true;
        for (Map.Entry<Tool, Snapshot.ToolStats> entry : snapshot.getTools().entrySet()) {
            if (entry.getValue().getTotal() <= 0) {
                continue;
            }
            if (!first) {
                json.append(',');
            }
            first = false;
            json.append(quote(entry.getKey().name())).append(':').append(toolStatsJson(entry.getValue()));
        }
        json.append("}}");
        return json.toString();
    }

    private static String toolStatsJson(Snapshot.ToolStats stats) {
        StringBuilder json = new StringBuilder();
        json.append("{\"total\":").append(stats.getTotal());
        if (!stats.getSeverities().isEmpty()) {
            json.append(",\"severities\":{");
            boolean first = true;
            for (Map.Entry<Severity, Integer> entry : stats.getSeverities().entrySet()) {
                if (!first) {
                    json.append(',');
                }
                first = false;
                json.append(quote(entry.getKey().name())).append(':').append(entry.getValue());
            }
            json.append('}');
        }
        json.append('}');
        return json.toString();
    }

    private static Snapshot toSnapshot(Map<?, ?> object) {
        Object timestamp = object.get("timestamp");
        if (!(timestamp instanceof String timestampText)) {
            throw new IllegalArgumentException("History entry is missing a \"timestamp\"");
        }
        Instant instant;
        try {
            instant = Instant.parse(timestampText);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid \"timestamp\" in history entry: " + timestampText, e);
        }
        Object version = object.get("version");
        Object release = object.get("release");
        Object modules = object.get("modules");
        Map<Tool, Snapshot.ToolStats> tools = toToolStats(object.get("tools"));
        Object project = object.get("project");
        Set<Tool> reported = toReportedTools(object.get("reported"));
        return new Snapshot(instant,
                version instanceof String versionText ? versionText : null,
                release instanceof Boolean releaseFlag && releaseFlag,
                modules instanceof Number modulesNumber ? modulesNumber.intValue() : 0,
                tools,
                project instanceof String projectText ? projectText : null,
                reported);
    }

    private static Set<Tool> toReportedTools(Object reportedValue) {
        if (!(reportedValue instanceof List<?> array)) {
            return null;
        }
        Set<Tool> tools = EnumSet.noneOf(Tool.class);
        for (Object item : array) {
            try {
                tools.add(Tool.valueOf(String.valueOf(item)));
            } catch (IllegalArgumentException e) {
                // Unknown tool names from older or newer versions are ignored.
            }
        }
        return tools;
    }

    private static Map<Tool, Snapshot.ToolStats> toToolStats(Object toolsValue) {
        Map<Tool, Snapshot.ToolStats> tools = new EnumMap<>(Tool.class);
        if (!(toolsValue instanceof Map<?, ?> toolsObject)) {
            return tools;
        }
        for (Map.Entry<?, ?> entry : toolsObject.entrySet()) {
            Tool tool;
            try {
                tool = Tool.valueOf(String.valueOf(entry.getKey()));
            } catch (IllegalArgumentException e) {
                // Unknown tool names from older or newer versions are ignored.
                continue;
            }
            if (entry.getValue() instanceof Map<?, ?> statsObject) {
                tools.put(tool, toToolStats(statsObject));
            }
        }
        return tools;
    }

    private static Snapshot.ToolStats toToolStats(Map<?, ?> statsObject) {
        int total = statsObject.get("total") instanceof Number totalNumber ? totalNumber.intValue() : 0;
        Map<Severity, Integer> severities = new EnumMap<>(Severity.class);
        if (statsObject.get("severities") instanceof Map<?, ?> severitiesObject) {
            for (Map.Entry<?, ?> entry : severitiesObject.entrySet()) {
                try {
                    Severity severity = Severity.valueOf(String.valueOf(entry.getKey()));
                    if (entry.getValue() instanceof Number count) {
                        severities.put(severity, count.intValue());
                    }
                } catch (IllegalArgumentException e) {
                    // Unknown severity names are ignored.
                }
            }
        }
        return new Snapshot.ToolStats(total, severities);
    }

    private static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder quoted = new StringBuilder(value.length() + 16);
        quoted.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\b' -> quoted.append("\\b");
                case '\f' -> quoted.append("\\f");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> {
                    if (c < 0x20) {
                        quoted.append(String.format("\\u%04x", (int) c));
                    } else {
                        quoted.append(c);
                    }
                }
            }
        }
        quoted.append('"');
        return quoted.toString();
    }
}