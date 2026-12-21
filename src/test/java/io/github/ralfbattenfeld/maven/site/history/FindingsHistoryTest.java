package io.github.ralfbattenfeld.maven.site.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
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

    @Test
    void insertPlacesSnapshotsInTimestampOrder() {
        FindingsHistory history = new FindingsHistory();
        history.append(snapshot("2026-12-01T00:00:00Z", 1));
        history.append(snapshot("2026-12-03T00:00:00Z", 3));
        // An older snapshot (clock skew, cherry-picked branch) lands in order.
        history.insert(snapshot("2026-12-02T00:00:00Z", 2));
        history.insert(snapshot("2026-12-04T00:00:00Z", 4));
        assertEquals(List.of(1, 2, 3, 4), history.getSnapshots().stream()
                .map(s -> s.toolStats(Tool.SPOTBUGS).getTotal()).toList());
    }

    @Test
    void trimKeepingReleasesProtectsReleaseSnapshots() {
        FindingsHistory history = new FindingsHistory();
        history.append(releaseSnapshot("2026-12-01T00:00:00Z", 10));
        for (int i = 1; i <= 5; i++) {
            history.append(snapshot("2026-12-1" + i + "T00:00:00Z", i));
        }
        history.trimKeepingReleases(3);
        assertEquals(List.of(10, 3, 4, 5), history.getSnapshots().stream()
                .map(s -> s.toolStats(Tool.SPOTBUGS).getTotal()).toList(),
                "the three most recent snapshots plus the old release are kept");

        history.trimKeepingReleases(0);
        assertEquals(4, history.size(), "a retention of zero keeps everything");
    }

    @Test
    void trimKeepingReleasesStillTrimsWhenEverythingFits() {
        FindingsHistory history = new FindingsHistory();
        history.append(releaseSnapshot("2026-12-01T00:00:00Z", 10));
        history.append(snapshot("2026-12-02T00:00:00Z", 1));
        history.trimKeepingReleases(5);
        assertEquals(2, history.size());
    }

    @Test
    void saveLeavesNoTemporaryFileBehind() throws IOException {
        File file = tempDir.resolve("findings-history.json").toFile();
        FindingsHistory history = new FindingsHistory();
        history.append(snapshot("2026-12-01T00:00:00Z", 1));
        history.save(file);
        assertTrue(file.isFile());
        assertFalse(new File(tempDir.toFile(), "findings-history.json.tmp").exists(),
                "the temporary file must be moved away, not left behind");
    }

    @Test
    void backupMovesTheCorruptFileAside() throws IOException {
        File file = tempDir.resolve("findings-history.json").toFile();
        Files.writeString(file.toPath(), "{not json");
        File backup = FindingsHistory.backup(file);
        assertEquals(new File(tempDir.toFile(), "findings-history.json.bak"), backup);
        assertTrue(backup.isFile());
        assertFalse(file.exists(), "the unreadable file is moved, not overwritten");
        assertEquals("{not json", Files.readString(backup.toPath()), "the data stays recoverable");
    }

    private static Snapshot snapshot(String timestamp, int spotBugsTotal) {
        return new Snapshot(Instant.parse(timestamp), "1.0.0-SNAPSHOT", false, 1,
                Map.of(Tool.SPOTBUGS, new Snapshot.ToolStats(spotBugsTotal, Map.of())));
    }

    private static Snapshot releaseSnapshot(String timestamp, int spotBugsTotal) {
        return new Snapshot(Instant.parse(timestamp), "1.0.0", true, 1,
                Map.of(Tool.SPOTBUGS, new Snapshot.ToolStats(spotBugsTotal, Map.of())));
    }
}