package io.github.ralfbattenfeld.maven.site.history;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.ralfbattenfeld.maven.site.model.Snapshot;

/**
 * The persisted findings history: an ordered list of {@link Snapshot}s, one
 * per build, stored as a JSON array in a single file that survives
 * {@code mvn clean} (by default {@code <project root>/.mvn/findings-history.json}).
 *
 * <p>Typical use: {@link #load(File)} the previous history, merge in the
 * snapshot of the current build (after checking the {@code HistoryMergePolicy}
 * rules), {@link #trimKeepingReleases(int)} to the configured retention and
 * {@link #save(File)} it back. The file is meant to be committed to the
 * repository so the whole team shares the same trend data.</p>
 *
 * <p>Persistence is hardened against corruption and races: {@link #save(File)}
 * writes atomically (a temporary file moved into place), so an interrupted
 * build cannot leave a half-written file, and {@link #backup(File)} moves an
 * unreadable history aside instead of destroying it.</p>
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
     * Moves an unreadable or corrupted history file aside to
     * {@code <name>.bak} (replacing a previous backup), so the data stays
     * recoverable instead of being overwritten by the next build. Returns the
     * backup file.
     */
    public static File backup(File corrupt) throws IOException {
        File target = new File(corrupt.getParentFile(), corrupt.getName() + ".bak");
        Files.deleteIfExists(target.toPath());
        Files.move(corrupt.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    /**
     * Appends a snapshot to the end of the history (the most recent build
     * comes last).
     */
    public void append(Snapshot snapshot) {
        snapshots.add(snapshot);
    }

    /**
     * Inserts a snapshot in timestamp order, so a snapshot that is older than
     * the newest stored one (clock skew, a cherry-picked branch) still lands
     * at its chronological position instead of extending the trend backwards.
     * Snapshots with an equal timestamp keep the insertion order.
     */
    public void insert(Snapshot snapshot) {
        int index = snapshots.size();
        for (int i = 0; i < snapshots.size(); i++) {
            if (snapshot.getTimestamp().isBefore(snapshots.get(i).getTimestamp())) {
                index = i;
                break;
            }
        }
        snapshots.add(index, snapshot);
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

    /**
     * Keeps the {@code retention} most recent snapshots <em>plus all release
     * snapshots</em> outside that window — release builds are the data points
     * that are expensive to recreate and define the trend over time, so they
     * are never trimmed away. A retention of zero or less keeps everything.
     */
    public void trimKeepingReleases(int retention) {
        if (retention <= 0 || snapshots.size() <= retention) {
            return;
        }
        int windowStart = snapshots.size() - retention;
        // Drop the non-release snapshots before the window, wherever they sit.
        for (int i = windowStart - 1; i >= 0; i--) {
            if (!snapshots.get(i).isRelease()) {
                snapshots.remove(i);
            }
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
     * needed. The write is atomic: the JSON is serialized to a temporary file
     * first and then moved into place, so an interrupted build cannot leave a
     * half-written history behind.
     */
    public void save(File file) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create directory " + parent);
        }
        File temporary = new File(parent, file.getName() + ".tmp");
        Files.writeString(temporary.toPath(), toJson() + System.lineSeparator(), StandardCharsets.UTF_8);
        try {
            Files.move(temporary.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            // Not all file systems support atomic moves; fall back to a
            // plain replace of the temporary file.
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}