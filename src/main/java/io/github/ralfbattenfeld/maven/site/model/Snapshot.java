package io.github.ralfbattenfeld.maven.site.model;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * A single persisted measurement of the collected findings — one point of the
 * trend history. A snapshot records, for one build, the total number of
 * findings (and their severity breakdown) that every tool reported.
 *
 * <p>Snapshots are stored in a JSON history file (see the {@code history}
 * package) and are drawn as trend charts on the generated dashboard. A
 * snapshot is marked as a {@linkplain #isRelease() release} when its project
 * version is not a {@code -SNAPSHOT}, which covers release builds and builds
 * of tagged commits.</p>
 */
public class Snapshot {

    private final Instant timestamp;
    private final String version;
    private final boolean release;
    private final int modulesScanned;
    private final Map<Tool, ToolStats> tools;

    public Snapshot(Instant timestamp, String version, boolean release, int modulesScanned,
            Map<Tool, ToolStats> tools) {
        this.timestamp = timestamp;
        this.version = version;
        this.release = release;
        this.modulesScanned = modulesScanned;
        this.tools = new EnumMap<>(Tool.class);
        if (tools != null) {
            this.tools.putAll(tools);
        }
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public String getVersion() {
        return version;
    }

    /**
     * Whether this snapshot was recorded by a release build (a project version
     * that is not a {@code -SNAPSHOT}).
     */
    public boolean isRelease() {
        return release;
    }

    public int getModulesScanned() {
        return modulesScanned;
    }

    public Map<Tool, ToolStats> getTools() {
        return Collections.unmodifiableMap(tools);
    }

    /**
     * The recorded stats for the given tool, or {@link ToolStats#empty()} when
     * the snapshot does not contain them.
     */
    public ToolStats toolStats(Tool tool) {
        return tools.getOrDefault(tool, ToolStats.empty());
    }

    /**
     * The per-tool portion of a snapshot: the total number of findings and the
     * counts grouped by {@link Severity}.
     */
    public static final class ToolStats {

        private static final ToolStats EMPTY = new ToolStats(0, Map.of());

        private final int total;
        private final Map<Severity, Integer> severities;

        public ToolStats(int total, Map<Severity, Integer> severities) {
            this.total = total;
            Map<Severity, Integer> copy = new EnumMap<>(Severity.class);
            if (severities != null) {
                copy.putAll(severities);
            }
            this.severities = Collections.unmodifiableMap(copy);
        }

        /**
         * Summarizes the given findings into per-severity stats.
         */
        public static ToolStats of(ToolFindings findings) {
            return new ToolStats(findings.getTotal(), findings.countBySeverity());
        }

        public static ToolStats empty() {
            return EMPTY;
        }

        public int getTotal() {
            return total;
        }

        public Map<Severity, Integer> getSeverities() {
            return severities;
        }

        public int severityCount(Severity severity) {
            return severities.getOrDefault(severity, 0);
        }
    }
}