package io.github.ralfbattenfeld.maven.site.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class FindingsHistoryTest {

    @TempDir
    Path tempDir;

    @Test
    void missingFileLoadsEmptyHistory() throws IOException {
        FindingsHistory history = FindingsHistory.load(tempDir.resolve("absent").toFile());
        assertEquals(0, history.size());
    }

    @Test
    void appendsSnapshotsInOrder() throws IOException {
        FindingsHistory history = new FindingsHistory();
        history.append(snapshot("2026-12-01T00:00:00Z", 1));
        history.append(snapshot("2026-12-02T00:00:00Z", 2));
        assertEquals(List.of(1, 2), history.getSnapshots().stream()
                .map(s -> s.toolStats(Tool.SPOTBUGS).getTotal()).toList());
    }

    @Test
    void trimKeepsMostRecentSnapshots() {
        FindingsHistory history = new FindingsHistory();
        for (int i = 1; i <= 5; i++) {
            history.append(snapshot("2026-12-0" + i + "T00:00:00Z", i));
        }
        history.trimTo(3);
        assertEquals(List.of(3, 4, 5), history.getSnapshots().stream()
                .map(s -> s.toolStats(Tool.SPOTBUGS).getTotal()).toList());

        history.trimTo(0);
        assertEquals(3, history.size(), "a retention of zero keeps everything");
    }

    @Test
    void savesAndReloadsThroughTheFile() throws IOException {
        File file = tempDir.resolve(".mvn").resolve("findings-history.json").toFile();
        FindingsHistory history = new FindingsHistory();
        history.append(snapshot("2026-12-01T00:00:00Z", 7));
        history.append(snapshot("2026-12-02T00:00:00Z", 9));
        history.save(file);

        assertTrue(file.isFile());
        FindingsHistory reloaded = FindingsHistory.load(file);
        assertEquals(2, reloaded.size());
        assertEquals(7, reloaded.getSnapshots().get(0).toolStats(Tool.SPOTBUGS).getTotal());
        assertEquals(9, reloaded.getSnapshots().get(1).toolStats(Tool.SPOTBUGS).getTotal());
        assertEquals("2026-12-02T00:00:00Z", reloaded.getSnapshots().get(1).getTimestamp().toString());
    }

    private static Snapshot snapshot(String timestamp, int spotBugsTotal) {
        return new Snapshot(Instant.parse(timestamp), "1.0.0-SNAPSHOT", false, 1,
                Map.of(Tool.SPOTBUGS, new Snapshot.ToolStats(spotBugsTotal, Map.of())));
    }
}