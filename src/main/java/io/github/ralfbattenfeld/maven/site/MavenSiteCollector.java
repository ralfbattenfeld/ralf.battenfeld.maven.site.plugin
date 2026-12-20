package io.github.ralfbattenfeld.maven.site;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.apache.maven.model.Reporting;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.history.FindingsHistory;
import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;
import io.github.ralfbattenfeld.maven.site.model.ToolFindings;
import io.github.ralfbattenfeld.maven.site.parser.CheckstyleReportParser;
import io.github.ralfbattenfeld.maven.site.parser.CpdReportParser;
import io.github.ralfbattenfeld.maven.site.parser.ErrorProneReportParser;
import io.github.ralfbattenfeld.maven.site.parser.JacocoReportParser;
import io.github.ralfbattenfeld.maven.site.parser.JapicmpReportParser;
import io.github.ralfbattenfeld.maven.site.parser.PmdReportParser;
import io.github.ralfbattenfeld.maven.site.parser.RatReportParser;
import io.github.ralfbattenfeld.maven.site.parser.ReportParseException;
import io.github.ralfbattenfeld.maven.site.parser.ReportParser;
import io.github.ralfbattenfeld.maven.site.parser.SpotBugsReportParser;
import io.github.ralfbattenfeld.maven.site.parser.SurefireReportParser;
import io.github.ralfbattenfeld.maven.site.parser.TaglistReportParser;
import io.github.ralfbattenfeld.maven.site.parser.VersionsReportParser;
import io.github.ralfbattenfeld.maven.site.render.ModernSiteRenderer;

/**
 * Collects the findings produced by the common project reports — PMD, SpotBugs,
 * Checkstyle, Error Prone, Surefire, CPD, japicmp, RAT, JaCoCo, Taglist and Versions — across every module of
 * the current reactor and renders them into a single, modern, self-contained HTML
 * dashboard. Every run also appends a snapshot of the counts to a persistent
 * history file (outside {@code target/}), which the dashboard uses to draw
 * trend charts.
 *
 * <p>The mojo walks the reactor, looks for the dedicated report file each tool writes
 * (for example {@code target/pmd.xml}, {@code target/spotbugsXml.xml} or
 * {@code target/checkstyle-result.xml}), parses it and aggregates the results per tool.
 * It deliberately does not use the classic Maven site machinery (no {@code site.xml},
 * no Doxia velets, no skin decoration); instead it emits one standalone HTML page with
 * all styling and behaviour inlined.</p>
 *
 * <p>Because it is an aggregator, it runs once for the whole reactor. Bind the analysis
 * plugins to an earlier phase (for example {@code verify}) so their report files exist
 * before this goal runs.</p>
 */
@Mojo(name = "collect", defaultPhase = LifecyclePhase.SITE, aggregator = true, threadSafe = true)
public class MavenSiteCollector extends AbstractMojo {

    /**
     * All projects of the current reactor.
     */
    @Parameter(defaultValue = "${reactorProjects}", readonly = true, required = true)
    private List<MavenProject> reactorProjects;

    /**
     * The project the build was started from; used to resolve the output directory and
     * the default page title.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    /**
     * Optional override for the directory the HTML dashboard is written to. Defaults to
     * the project's reporting output directory, or {@code target/site} when unset.
     */
    @Parameter
    private File outputDirectory;

    /**
     * Name of the generated HTML file without the {@code .html} extension.
     */
    @Parameter
    private String outputName = "index";

    /**
     * Optional page title. Defaults to the project name followed by "Findings".
     */
    @Parameter
    private String title;

    /** File name of the PMD report inside each module's build directory. */
    @Parameter
    private String pmdFileName = "pmd.xml";

    /** File name of the SpotBugs report inside each module's build directory. */
    @Parameter
    private String spotBugsFileName = "spotbugsXml.xml";

    /** File name of the Checkstyle report inside each module's build directory. */
    @Parameter
    private String checkstyleFileName = "checkstyle-result.xml";

    /**
     * File name of the Error Prone report inside each module's build directory. Error Prone
     * does not write a dedicated file by default, so this is only read when such a file has
     * been produced; otherwise Error Prone is skipped.
     */
    @Parameter
    private String errorProneFileName = "error-prone.xml";

    /**
     * Name of the Surefire reports directory inside each module's build directory.
     * Surefire writes one {@code TEST-*.xml} file per test class into it.
     */
    @Parameter
    private String surefireReportDirName = "surefire-reports";

    /** File name of the PMD Copy-Paste Detector report inside each module's build directory. */
    @Parameter
    private String cpdFileName = "cpd.xml";

    /**
     * File name of the japicmp API compatibility report inside each module's build
     * directory, relative to it (japicmp writes into a {@code japicmp} subdirectory).
     */
    @Parameter
    private String japicmpFileName = "japicmp/japicmp.xml";

    /** File name of the Apache RAT license report inside each module's build directory. */
    @Parameter
    private String ratFileName = "rat.txt";

    /**
     * File name of the JaCoCo coverage report inside each module's build directory.
     * The {@code report} goal of {@code jacoco-maven-plugin} writes it into the
     * reporting output directory, hence the {@code site/jacoco} prefix.
     */
    @Parameter
    private String jacocoFileName = "site/jacoco/jacoco.xml";

    /**
     * File name of the taglist report inside each module's build directory.
     * The {@code taglist} goal of {@code taglist-maven-plugin} writes it into a
     * {@code taglist} subdirectory of the build directory.
     */
    @Parameter
    private String taglistFileName = "taglist/taglist.xml";

    /**
     * File name of the versions report inside each module's build directory.
     * The display goals of {@code versions-maven-plugin} only write a file when
     * {@code -Dversions.outputFile=...} is set, so this is only read when such a
     * file has been produced; otherwise Versions is skipped.
     */
    @Parameter
    private String versionsFileName = "versions.txt";

    /**
     * Location of the findings history file, which persists one snapshot per
     * build so the dashboard can draw trend charts. Defaults to
     * {@code <project root>/.mvn/findings-history.json} — deliberately outside
     * {@code target/} so it survives {@code mvn clean} and can be committed to
     * the repository, sharing the trend data across the whole team.
     */
    @Parameter
    private File historyFile;

    /**
     * Number of most recent snapshots kept in the history file; older ones are
     * dropped. Zero or a negative value keeps all snapshots.
     */
    @Parameter
    private int historyRetention = 200;

    @Override
    public void execute() throws MojoExecutionException {
        if (reactorProjects == null || reactorProjects.isEmpty()) {
            getLog().warn("No reactor projects available; nothing to collect.");
            return;
        }

        Map<Tool, ReportParser> parsers = createParsers();
        Map<Tool, ToolFindings> results = new EnumMap<>(Tool.class);
        for (Tool tool : Tool.values()) {
            results.put(tool, new ToolFindings(tool));
        }

        int modulesWithReports = 0;
        for (MavenProject module : reactorProjects) {
            File buildDirectory = buildDirectory(module);
            if (buildDirectory == null || !buildDirectory.isDirectory()) {
                continue;
            }
            boolean moduleContributed = false;
            for (Map.Entry<Tool, ReportParser> entry : parsers.entrySet()) {
                File reportFile = locateReportFile(buildDirectory, entry.getKey());
                if (reportFile == null) {
                    continue;
                }
                moduleContributed = true;
                try {
                    List<Finding> findings = entry.getValue().parse(reportFile, module);
                    results.get(entry.getKey()).addAll(findings);
                    getLog().debug("Collected " + findings.size() + " " + entry.getKey().getDisplayName()
                            + " finding(s) from " + reportFile);
                } catch (ReportParseException e) {
                    getLog().warn("Skipping unreadable " + entry.getKey().getDisplayName() + " report " + reportFile
                            + ": " + e.getMessage());
                }
            }
            if (moduleContributed) {
                modulesWithReports++;
            }
        }

        File targetDirectory = resolveOutputDirectory();
        String resolvedTitle = resolveTitle();
        List<ToolFindings> ordered = java.util.Arrays.stream(Tool.values()).map(results::get).toList();
        List<Snapshot> history = updateHistory(results, reactorProjects.size());

        try {
            File rendered = new ModernSiteRenderer().render(targetDirectory, outputName, resolvedTitle, ordered,
                    history);
            getLog().info("Wrote findings dashboard to " + rendered);
        } catch (IOException e) {
            throw new MojoExecutionException("Failed to render the findings dashboard", e);
        }

        int total = results.values().stream().mapToInt(ToolFindings::getTotal).sum();
        getLog().info("Scanned " + reactorProjects.size() + " module(s), " + modulesWithReports
                + " with report files, collected " + total + " finding(s).");
        for (Tool tool : Tool.values()) {
            getLog().info("  " + tool.getDisplayName() + ": " + results.get(tool).getTotal());
        }
    }

    /**
     * Loads the previous history, appends the snapshot of the current build,
     * trims it to the configured retention and saves it back. Returns the
     * snapshots to render as trend charts; a broken or unwritable history file
     * only produces a warning, never fails the build.
     */
    private List<Snapshot> updateHistory(Map<Tool, ToolFindings> results, int modulesScanned) {
        File historyFile = resolveHistoryFile();
        FindingsHistory history;
        try {
            history = FindingsHistory.load(historyFile);
        } catch (IOException | RuntimeException e) {
            getLog().warn("Could not read the findings history " + historyFile + ": " + e.getMessage()
                    + " — starting a new history, the file will be overwritten.");
            history = new FindingsHistory();
        }
        history.append(currentSnapshot(results, modulesScanned));
        history.trimTo(historyRetention);
        try {
            history.save(historyFile);
            getLog().info("Updated the findings history " + historyFile
                    + " (" + history.size() + " snapshot(s) stored).");
        } catch (IOException e) {
            getLog().warn("Could not write the findings history " + historyFile + ": " + e.getMessage());
        }
        return history.getSnapshots();
    }

    private Snapshot currentSnapshot(Map<Tool, ToolFindings> results, int modulesScanned) {
        Map<Tool, Snapshot.ToolStats> stats = new EnumMap<>(Tool.class);
        results.forEach((tool, findings) -> stats.put(tool, Snapshot.ToolStats.of(findings)));
        String version = project.getVersion();
        boolean release = version != null && !version.toLowerCase(java.util.Locale.ROOT).endsWith("-snapshot");
        return new Snapshot(Instant.now().truncatedTo(ChronoUnit.SECONDS), version, release, modulesScanned, stats);
    }

    private File resolveHistoryFile() {
        if (historyFile != null) {
            return historyFile;
        }
        File basedir = project.getBasedir();
        if (basedir == null) {
            basedir = new File(System.getProperty("user.dir"));
        }
        return new File(basedir, ".mvn" + File.separator + "findings-history.json");
    }

    private Map<Tool, ReportParser> createParsers() {
        Map<Tool, ReportParser> parsers = new EnumMap<>(Tool.class);
        parsers.put(Tool.PMD, new PmdReportParser());
        parsers.put(Tool.SPOTBUGS, new SpotBugsReportParser());
        parsers.put(Tool.CHECKSTYLE, new CheckstyleReportParser());
        parsers.put(Tool.ERROR_PRONE, new ErrorProneReportParser());
        parsers.put(Tool.SUREFIRE, new SurefireReportParser());
        parsers.put(Tool.CPD, new CpdReportParser());
        parsers.put(Tool.JAPICMP, new JapicmpReportParser());
        parsers.put(Tool.RAT, new RatReportParser());
        parsers.put(Tool.JACOCO, new JacocoReportParser());
        parsers.put(Tool.TAGLIST, new TaglistReportParser());
        parsers.put(Tool.VERSIONS, new VersionsReportParser());
        return parsers;
    }

    /**
     * Returns the first existing report location for the given tool inside the module's
     * build directory, or {@code null} when the tool produced no report. For tools that
     * write a directory of reports (Surefire) the directory itself is returned.
     */
    private File locateReportFile(File buildDirectory, Tool tool) {
        return switch (tool) {
            case PMD -> firstExisting(buildDirectory, pmdFileName);
            case SPOTBUGS -> firstExisting(buildDirectory, spotBugsFileName, "findbugsXml.xml");
            case CHECKSTYLE -> firstExisting(buildDirectory, checkstyleFileName);
            case ERROR_PRONE -> firstExisting(buildDirectory, errorProneFileName);
            case SUREFIRE -> firstExistingDirectory(buildDirectory, surefireReportDirName);
            case CPD -> firstExisting(buildDirectory, cpdFileName);
            case JAPICMP -> firstExisting(buildDirectory, japicmpFileName);
            case RAT -> firstExisting(buildDirectory, ratFileName);
            case JACOCO -> firstExisting(buildDirectory, jacocoFileName);
            case TAGLIST -> firstExisting(buildDirectory, taglistFileName);
            case VERSIONS -> firstExisting(buildDirectory, versionsFileName);
        };
    }

    private static File firstExisting(File directory, String... fileNames) {
        for (String fileName : fileNames) {
            if (fileName == null || fileName.isBlank()) {
                continue;
            }
            File candidate = new File(directory, fileName);
            if (candidate.isFile()) {
                return candidate;
            }
        }
        return null;
    }

    private static File firstExistingDirectory(File directory, String... dirNames) {
        for (String dirName : dirNames) {
            if (dirName == null || dirName.isBlank()) {
                continue;
            }
            File candidate = new File(directory, dirName);
            if (candidate.isDirectory()) {
                return candidate;
            }
        }
        return null;
    }

    private static File buildDirectory(MavenProject module) {
        return module.getBuild() != null ? new File(module.getBuild().getDirectory()) : null;
    }

    private File resolveOutputDirectory() {
        if (outputDirectory != null) {
            return outputDirectory;
        }
        Reporting reporting = project.getReporting();
        if (reporting != null && reporting.getOutputDirectory() != null) {
            return new File(reporting.getOutputDirectory());
        }
        return new File(project.getBuild().getDirectory(), "site");
    }

    private String resolveTitle() {
        if (title != null && !title.isBlank()) {
            return title;
        }
        String projectName = project.getName();
        if (projectName == null || projectName.isBlank()) {
            projectName = project.getArtifactId();
        }
        return projectName + " \u2013 Findings";
    }
}