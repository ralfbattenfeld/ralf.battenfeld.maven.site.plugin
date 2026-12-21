package io.github.ralfbattenfeld.maven.site.history;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * The merge rules controlling how a build's snapshot joins the persisted
 * findings history. The policy is a pure, testable set of checks applied
 * before {@link FindingsHistory#insert(Snapshot)}:
 *
 * <ul>
 *   <li><b>Dedup:</b> repeated {@code collect} runs in the same build must
 *   not add the same measurement twice — a candidate identical to the newest
 *   stored snapshot (same timestamp, version and per-tool results) is a
 *   duplicate.</li>
 *   <li><b>Scope:</b> a history file belongs to one project — snapshots from
 *   different coordinates must not be merged into the same trend (a feature
 *   branch must not pollute another version line).</li>
 *   <li><b>Invariants:</b> a snapshot whose severity breakdown does not sum
 *   up to its total, or with negative counts, is invalid and must never be
 *   written to the file.</li>
 * </ul>
 *
 * <p>Snapshots without a {@linkplain Snapshot#getProject() project} (files of
 * older plugin versions) are treated as matching any project, and the scope
 * check only kicks in once both sides know their coordinates.</p>
 */
public class HistoryMergePolicy {

    /**
     * The {@code groupId:artifactId} coordinates used for the scope check.
     */
    public static String coordinates(String groupId, String artifactId) {
        if (groupId == null || artifactId == null) {
            return null;
        }
        return groupId + ":" + artifactId;
    }

    /**
     * The newest stored snapshot, or {@code null} when the history is empty.
     */
    public static Snapshot newest(List<Snapshot> stored) {
        return stored == null || stored.isEmpty() ? null : stored.get(stored.size() - 1);
    }

    /**
     * Whether the candidate repeats the newest stored snapshot: same timestamp,
     * version and per-tool totals with severity breakdown. This protects the
     * history against repeated {@code collect} runs in one build.
     */
    public boolean isDuplicate(Snapshot candidate, Snapshot newest) {
        if (candidate == null || newest == null) {
            return false;
        }
        return candidate.getTimestamp().equals(newest.getTimestamp())
                && Objects.equals(candidate.getVersion(), newest.getVersion())
                && sameToolResults(candidate.getTools(), newest.getTools());
    }

    private static boolean sameToolResults(Map<Tool, Snapshot.ToolStats> left,
            Map<Tool, Snapshot.ToolStats> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (Map.Entry<Tool, Snapshot.ToolStats> entry : left.entrySet()) {
            Snapshot.ToolStats other = right.get(entry.getKey());
            Snapshot.ToolStats stats = entry.getValue();
            if (other == null || stats.getTotal() != other.getTotal()
                    || !stats.getSeverities().equals(other.getSeverities())) {
                return false;
            }
        }
        return true;
    }

    /**
     * The coordinates of the first stored snapshot that belongs to a
     * different project than the current build, or {@code null} when every
     * stored snapshot is compatible (or of unknown project).
     */
    public String scopeMismatch(List<Snapshot> stored, String currentProject) {
        if (currentProject == null) {
            return null;
        }
        for (Snapshot snapshot : stored) {
            if (snapshot.getProject() != null && !snapshot.getProject().equals(currentProject)) {
                return snapshot.getProject();
            }
        }
        return null;
    }

    /**
     * Validates the internal consistency of a snapshot: every tool total must
     * be non-negative, and a non-empty severity breakdown must sum up to the
     * tool's total. Returns one description per violation; an empty list
     * means the snapshot is valid and may be written.
     */
    public List<String> violations(Snapshot candidate) {
        List<String> violations = new ArrayList<>();
        if (candidate == null) {
            return violations;
        }
        for (Map.Entry<Tool, Snapshot.ToolStats> entry : candidate.getTools().entrySet()) {
            Snapshot.ToolStats stats = entry.getValue();
            if (stats.getTotal() < 0) {
                violations.add(entry.getKey() + " has a negative total: " + stats.getTotal());
            }
            if (!stats.getSeverities().isEmpty()) {
                int sum = stats.getSeverities().values().stream().mapToInt(Integer::intValue).sum();
                if (sum != stats.getTotal()) {
                    violations.add(entry.getKey() + " severity counts sum to " + sum
                            + " but the total is " + stats.getTotal());
                }
            }
        }
        return violations;
    }
}