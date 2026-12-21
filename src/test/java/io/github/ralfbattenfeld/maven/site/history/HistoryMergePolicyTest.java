package io.github.ralfbattenfeld.maven.site.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class HistoryMergePolicyTest {

    private final HistoryMergePolicy policy = new HistoryMergePolicy();

    @Test
    void coordinatesJoinGroupAndArtifact() {
        assertEquals("org.apache:commons-io", HistoryMergePolicy.coordinates("org.apache", "commons-io"));
        assertNull(HistoryMergePolicy.coordinates(null, "commons-io"));
        assertNull(HistoryMergePolicy.coordinates("org.apache", null));
    }

    @Test
    void identicalSnapshotsAreDuplicates() {
        Snapshot first = snapshot("2026-12-01T00:00:00Z", "1.0", 5, null);
        assertTrue(policy.isDuplicate(snapshot("2026-12-01T00:00:00Z", "1.0", 5, null), first),
                "a repeated run with the same results is a duplicate");
        assertFalse(policy.isDuplicate(first, null), "an empty history has no duplicate");
    }

    @Test
    void changedTotalsOrVersionsAreNotDuplicates() {
        Snapshot newest = snapshot("2026-12-01T00:00:00Z", "1.0", 5, null);
        assertFalse(policy.isDuplicate(snapshot("2026-12-01T00:00:00Z", "1.0", 6, null), newest),
                "different totals are a new measurement");
        assertFalse(policy.isDuplicate(snapshot("2026-12-01T00:00:00Z", "1.1", 5, null), newest),
                "a different version is a new measurement");
        assertFalse(policy.isDuplicate(snapshot("2026-12-02T00:00:00Z", "1.0", 5, null), newest),
                "a later build is a new measurement");
    }

    @Test
    void differentToolSetsAreNotDuplicates() {
        Map<Tool, Snapshot.ToolStats> tools = new EnumMap<>(Tool.class);
        tools.put(Tool.SPOTBUGS, new Snapshot.ToolStats(3, Map.of(Severity.HIGH, 3)));
        Snapshot withSpotBugs = new Snapshot(Instant.parse("2026-12-01T00:00:00Z"), "1.0", false, 1, tools);
        Snapshot withoutSpotBugs = new Snapshot(Instant.parse("2026-12-01T00:00:00Z"), "1.0", false, 1,
                new EnumMap<>(Tool.class));
        assertFalse(policy.isDuplicate(withoutSpotBugs, withSpotBugs));
    }

    @Test
    void scopeCheckDetectsForeignProjects() {
        List<Snapshot> stored = List.of(
                snapshot("2026-12-01T00:00:00Z", "1.0", 1, "org.apache:commons-io"),
                snapshot("2026-12-02T00:00:00Z", "1.0", 2, "org.apache:commons-io"));
        assertNull(policy.scopeMismatch(stored, "org.apache:commons-io"));

        List<Snapshot> mixed = List.of(
                snapshot("2026-12-01T00:00:00Z", "1.0", 1, "org.apache:commons-io"),
                snapshot("2026-12-02T00:00:00Z", "1.0", 2, "org.other:elsewhere"));
        assertEquals("org.other:elsewhere", policy.scopeMismatch(mixed, "org.apache:commons-io"));
    }

    @Test
    void unknownProjectsNeverMismatch() {
        List<Snapshot> legacy = List.of(snapshot("2026-12-01T00:00:00Z", "1.0", 1, null));
        assertNull(policy.scopeMismatch(legacy, "org.apache:commons-io"),
                "snapshots without coordinates match any project");
        assertNull(policy.scopeMismatch(legacy, null));
    }

    @Test
    void consistentSnapshotHasNoViolations() {
        Map<Tool, Snapshot.ToolStats> tools = new EnumMap<>(Tool.class);
        tools.put(Tool.SPOTBUGS, new Snapshot.ToolStats(3, Map.of(Severity.HIGH, 1, Severity.MEDIUM, 2)));
        tools.put(Tool.PMD, new Snapshot.ToolStats(0, Map.of()));
        assertTrue(policy.violations(new Snapshot(Instant.parse("2026-12-01T00:00:00Z"), "1.0", false, 1, tools))
                .isEmpty());
    }

    @Test
    void inconsistentSeveritiesAreViolations() {
        Map<Tool, Snapshot.ToolStats> tools = new EnumMap<>(Tool.class);
        tools.put(Tool.SPOTBUGS, new Snapshot.ToolStats(9, Map.of(Severity.HIGH, 1)));
        tools.put(Tool.RAT, new Snapshot.ToolStats(-1, Map.of()));
        List<String> violations = policy.violations(
                new Snapshot(Instant.parse("2026-12-01T00:00:00Z"), "1.0", false, 1, tools));
        assertEquals(2, violations.size());
        assertTrue(violations.stream().anyMatch(v -> v.contains("SPOTBUGS")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("RAT")));
    }

    @Test
    void newestReturnsTheLastStoredSnapshot() {
        assertNull(HistoryMergePolicy.newest(List.of()));
        Snapshot newest = snapshot("2026-12-02T00:00:00Z", "1.0", 2, "org.apache:x");
        assertEquals(newest, HistoryMergePolicy.newest(List.of(
                snapshot("2026-12-01T00:00:00Z", "1.0", 1, "org.apache:x"), newest)));
    }

    private static Snapshot snapshot(String timestamp, String version, int spotBugsTotal, String project) {
        Map<Tool, Snapshot.ToolStats> tools = new EnumMap<>(Tool.class);
        tools.put(Tool.SPOTBUGS, new Snapshot.ToolStats(spotBugsTotal, Map.of()));
        return new Snapshot(Instant.parse(timestamp), version, false, 1, tools, project, Set.of(Tool.SPOTBUGS));
    }
}