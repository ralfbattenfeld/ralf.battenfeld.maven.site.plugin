package io.github.ralfbattenfeld.maven.site.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class SnapshotJsonTest {

    @Test
    void roundTripsSnapshots() {
        Map<Tool, Snapshot.ToolStats> tools = new EnumMap<>(Tool.class);
        tools.put(Tool.SPOTBUGS, new Snapshot.ToolStats(583,
                Map.of(Severity.HIGH, 1, Severity.MEDIUM, 582)));
        tools.put(Tool.PMD, new Snapshot.ToolStats(0, Map.of()));
        Snapshot snapshot = new Snapshot(Instant.parse("2026-12-20T11:00:00Z"), "1.2.0", true, 3, tools);

        String json = SnapshotJson.write(List.of(snapshot));
        assertTrue(json.contains("\"SPOTBUGS\""));
        assertFalse(json.contains("\"PMD\""), "tools without findings should be omitted");

        List<Snapshot> parsed = SnapshotJson.read(json);
        assertEquals(1, parsed.size());
        Snapshot restored = parsed.get(0);
        assertEquals(Instant.parse("2026-12-20T11:00:00Z"), restored.getTimestamp());
        assertEquals("1.2.0", restored.getVersion());
        assertTrue(restored.isRelease());
        assertEquals(3, restored.getModulesScanned());
        assertEquals(583, restored.toolStats(Tool.SPOTBUGS).getTotal());
        assertEquals(1, restored.toolStats(Tool.SPOTBUGS).severityCount(Severity.HIGH));
        assertEquals(582, restored.toolStats(Tool.SPOTBUGS).severityCount(Severity.MEDIUM));
        assertEquals(0, restored.toolStats(Tool.PMD).getTotal());
    }

    @Test
    void roundTripsSpecialCharactersInVersion() {
        Snapshot snapshot = new Snapshot(Instant.parse("2026-12-20T11:00:00Z"), "1.0 \"beta\"\\rc", false, 1,
                Map.of());
        List<Snapshot> parsed = SnapshotJson.read(SnapshotJson.write(List.of(snapshot)));
        assertEquals("1.0 \"beta\"\\rc", parsed.get(0).getVersion());
        assertFalse(parsed.get(0).isRelease());
    }

    @Test
    void roundTripsProjectAndReportedTools() {
        Map<Tool, Snapshot.ToolStats> tools = new EnumMap<>(Tool.class);
        tools.put(Tool.SPOTBUGS, new Snapshot.ToolStats(3, Map.of(Severity.HIGH, 3)));
        // SpotBugs reported with findings, CPD reported clean, PMD not run.
        Snapshot snapshot = new Snapshot(Instant.parse("2026-12-20T11:00:00Z"), "1.0", false, 2, tools,
                "org.apache:commons-io", EnumSet.of(Tool.SPOTBUGS, Tool.CPD));

        String json = SnapshotJson.write(List.of(snapshot));
        assertTrue(json.contains("\"project\":\"org.apache:commons-io\""));
        assertTrue(json.contains("\"reported\":[\"SPOTBUGS\",\"CPD\"]"));

        Snapshot restored = SnapshotJson.read(json).get(0);
        assertEquals("org.apache:commons-io", restored.getProject());
        assertEquals(EnumSet.of(Tool.SPOTBUGS, Tool.CPD), restored.getReportedTools());
        assertTrue(restored.reported(Tool.SPOTBUGS));
        assertTrue(restored.reported(Tool.CPD), "a clean report file was produced");
        assertFalse(restored.reported(Tool.PMD), "PMD did not run in that build");
    }

    @Test
    void legacySnapshotsWithoutProjectAndReportedToolsKeepWorking() {
        String json = """
                [{"timestamp":"2026-12-20T11:00:00Z","version":"1.0","release":false,"modules":1,
                  "tools":{"SPOTBUGS":{"total":2}}}]
                """;
        Snapshot restored = SnapshotJson.read(json).get(0);
        assertNull(restored.getProject());
        assertNull(restored.getReportedTools());
        assertTrue(restored.reported(Tool.SPOTBUGS), "legacy snapshots claim every tool");
        assertTrue(restored.reported(Tool.RAT));
    }

    @Test
    void ignoresUnknownReportedToolNames() {
        String json = """
                [{"timestamp":"2026-12-20T11:00:00Z","version":"1.0","release":false,"modules":1,
                  "reported":["SPOTBUGS","FINDBUGS"],"tools":{}}]
                """;
        Snapshot restored = SnapshotJson.read(json).get(0);
        assertEquals(EnumSet.of(Tool.SPOTBUGS), restored.getReportedTools());
    }

    @Test
    void writesEmptyHistoryAsEmptyArray() {
        assertEquals("[]", SnapshotJson.write(List.of()));
        assertEquals(List.of(), SnapshotJson.read("[]"));
    }

    @Test
    void ignoresUnknownToolsAndSeverities() {
        String json = """
                [{"timestamp":"2026-12-20T11:00:00Z","version":"1.0","release":false,"modules":1,
                  "tools":{"FINDBUGS":{"total":9},"SPOTBUGS":{"total":2,"severities":{"WEIRD":1,"HIGH":1}}}}]
                """;
        List<Snapshot> parsed = SnapshotJson.read(json);
        assertEquals(1, parsed.size());
        assertEquals(0, parsed.get(0).toolStats(Tool.RAT).getTotal());
        assertEquals(2, parsed.get(0).toolStats(Tool.SPOTBUGS).getTotal());
        assertEquals(1, parsed.get(0).toolStats(Tool.SPOTBUGS).severityCount(Severity.HIGH));
    }

    @Test
    void rejectsMalformedHistory() {
        assertThrows(IllegalArgumentException.class, () -> SnapshotJson.read("{}"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotJson.read("[42]"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotJson.read("[{\"version\":\"1.0\"}]"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotJson.read("[{\"timestamp\":\"nope\"}]"));
    }
}