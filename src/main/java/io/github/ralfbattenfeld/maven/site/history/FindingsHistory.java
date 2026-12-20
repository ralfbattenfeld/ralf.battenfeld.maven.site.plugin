package io.github.ralfbattenfeld.maven.site.history;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.ralfbattenfeld.maven.site.model.Snapshot;

/**
 * The persisted findings history: an ordered list of {@link Snapshot}s, one
 * per build, stored as a JSON array in a single file that survives
 * {@code mvn clean} (by default {@code <project root>/.mvn/findings-history.json}).
 *
 * <p>Typical use: {@link #load(File)} the previous history, append the snapshot
 * of the current build, {@link #trimTo(int)} to the configured retention and
 * {@link #save(File)} it back. The file is meant to be committed to the
 * repository so the whole team shares the same trend data.</p>
 */
public class FindingsHistory {

    private final List<Snapshot> snapshots;

    public FindingsHistory() {
        this.snapshots = new ArrayList<>();
    }

    private FindingsHistory(List<Snapshot> snapshots) {
        this.snapshots = new ArrayList<>(snapshots);
    }

    /**
     * Loads the history from the given file. A missing file results in an
     * empty history; a malformed file raises an {@link IOException}.
     */
    public static FindingsHistory load(File file) throws IOException {
        if (file == null || !file.isFile()) {
            return new FindingsHistory();
        }
        String json = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        return new FindingsHistory(SnapshotJson.read(json));
    }

    /**
     * Appends a snapshot to the end of the history (the most recent build
     * comes last).
     */
    public void append(Snapshot snapshot) {
        snapshots.add(snapshot);
    }

    /**
     * Keeps at most the {@code retention} most recent snapshots by dropping
     * the oldest ones. A retention of zero or less keeps everything.
     */
    public void trimTo(int retention) {
        if (retention > 0 && snapshots.size() > retention) {
            subListRemove(0, snapshots.size() - retention);
        }
    }

    private void subListRemove(int from, int to) {
        snapshots.subList(from, to).clear();
    }

    public List<Snapshot> getSnapshots() {
        return Collections.unmodifiableList(snapshots);
    }

    public int size() {
        return snapshots.size();
    }

    /**
     * Serializes the history into the JSON format of the history file.
     */
    public String toJson() {
        return SnapshotJson.write(snapshots);
    }

    /**
     * Writes the history to the given file, creating parent directories when
     * needed.
     */
    public void save(File file) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create directory " + parent);
        }
        Files.writeString(file.toPath(), toJson() + System.lineSeparator(), StandardCharsets.UTF_8);
    }
}