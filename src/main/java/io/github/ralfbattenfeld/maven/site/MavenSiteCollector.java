package io.github.ralfbattenfeld.maven.site;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.maven.model.Model;
import org.apache.maven.model.Reporting;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.history.FindingsHistory;
import io.github.ralfbattenfeld.maven.site.history.HistoryMergePolicy;
import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.MenuLink;
import io.github.ralfbattenfeld.maven.site.model.ProjectDetails;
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
import io.github.ralfbattenfeld.maven.site.render.PageOptions;

/**
 * Collects the findings produced by the common project reports — PMD, SpotBugs,
 * Checkstyle, Error Prone, Surefire, CPD, japicmp, RAT, JaCoCo, Taglist and Versions — across every module of
 * the current reactor and renders them into a single, modern, self-contained HTML
 * dashboard. Every run also merges a snapshot of the counts into a persistent
 * history file (outside {@code target/}), which the dashboard uses to draw
 * trend charts — under the controlled merge rules of {@code HistoryMergePolicy}
 * and the {@code historyMode} parameter.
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

    /**
     * Optional short description shown under the page title. Defaults to the
     * root project's {@code <description>}; when neither is set the generic
     * default subtitle is used.
     */
    @Parameter
    private String description;

    /**
     * Additional links shown in the sidebar menu. Links sharing a {@code group}
     * (default "Links") are rendered together as one collapsible group; a
     * {@code position} of {@code start} places the group above the Overview
     * entry, the default {@code end} below the built-in menu groups. Only
     * {@code http(s)} URLs are rendered; anything else is skipped with a warning.
     */
    @Parameter
    private List<MenuLink> menuLinks;

    /**
     * Whether the sidebar gets a "Project links" group derived from the root
     * POM: the project website, source repository, issue tracker, CI system and
     * mailing lists — each shown only when the POM defines it.
     */
    @Parameter
    private boolean autoProjectLinks = true;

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
     * been produced; otherwise Error Prone is skipped. The repository ships
     * {@code scripts/error-prone-capture.sh} (and its Windows port
     * {@code scripts/error-prone-capture.ps1}), which run a build and write the
     * diagnostics into this file per module. The parser also accepts raw captured Maven
     * build logs, including Windows-style paths and CRLF line endings.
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
     * dropped — release snapshots (non-{@code -SNAPSHOT} versions) are always
     * kept on top of that window. Zero or a negative value keeps all snapshots.
     */
    @Parameter
    private int historyRetention = 200;

    /**
     * Controls whether and how the current build writes into the history file:
     * <ul>
     *   <li>{@code append} (default) — merge the snapshot into the history
     *   after the {@link HistoryMergePolicy} checks;</li>
     *   <li>{@code release-only} — only append snapshots of release builds
     *   (non-{@code -SNAPSHOT} versions), keeping a clean release timeline;</li>
     *   <li>{@code read-only} — render the trend charts from the stored
     *   snapshots but never modify the file (safe for exploratory runs);</li>
     *   <li>{@code off} — skip the history entirely.</li>
     * </ul>
     * An unknown value falls back to {@code append} with a warning.
     */
    @Parameter
    private String historyMode = "append";

    /**
     * Sanity guard on the merge result: when greater than zero, the collector
     * warns if the total number of findings changes by more than this percentage
     * compared to the newest stored snapshot — this catches a broken parser or a
     * partial build before the jump enters the committed trend. Zero or a
     * negative value disables the check.
     */
    @Parameter
    private int historyMaxDeltaPercent = 0;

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
        // Tools that actually produced a report file somewhere in the reactor.
        // A tool absent from this set did not run, so its zero count is not a
        // measurement — the snapshot records this to keep the trend honest.
        Set<Tool> reportedTools = EnumSet.noneOf(Tool.class);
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
                reportedTools.add(entry.getKey());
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
        List<Snapshot> history = updateHistory(results, reactorProjects.size(), reportedTools);
        ProjectDetails details = extractProjectDetails();
        PageOptions options = new PageOptions(resolveDescription(), project.getVersion(), resolveMenuLinks());

        try {
            File rendered = new ModernSiteRenderer().render(targetDirectory, outputName, resolvedTitle, ordered,
                    history, details, options);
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
     * Resolves the short page description: the configured {@code description}
     * parameter, else the root project's {@code <description>}, else {@code null}
     * so the renderer falls back to its default subtitle.
     */
    private String resolveDescription() {
        if (description != null && !description.isBlank()) {
            return description.trim();
        }
        String pomDescription = project.getDescription();
        return pomDescription == null || pomDescription.isBlank() ? null : pomDescription.trim();
    }

    /**
     * Builds the sidebar menu links: the auto-derived "Project links" (when
     * enabled) followed by the configured {@code menuLinks}. Entries without a
     * label or with a non-http(s) URL are skipped with a warning — they are
     * never rendered into the page.
     */
    private List<MenuLink> resolveMenuLinks() {
        List<MenuLink> links = new ArrayList<>();
        if (autoProjectLinks) {
            deriveProjectLinks(links);
        }
        if (menuLinks != null) {
            for (MenuLink link : menuLinks) {
                if (link == null) {
                    continue;
                }
                String url = link.getUrl() == null ? "" : link.getUrl().trim();
                if (link.getLabel() == null || link.getLabel().isBlank()) {
                    getLog().warn("Skipping a menu link without a label: " + url);
                    continue;
                }
                if (!isHttpUrl(url)) {
                    getLog().warn("Skipping menu link '" + link.getLabel().trim() + "': only http(s) URLs are "
                            + "allowed, but the URL is '" + url + "'.");
                    continue;
                }
                links.add(link);
            }
        }
        return List.copyOf(links);
    }

    /**
     * Derives the "Project links" menu group from the root POM: website, source
     * repository, issue tracker, CI system and the first mailing list with an
     * http(s) URL. Each link is added only when the POM actually defines it.
     */
    private void deriveProjectLinks(List<MenuLink> links) {
        Model model = project.getModel();
        if (model == null) {
            return;
        }
        addProjectLink(links, "Website", model.getUrl());
        if (model.getScm() != null) {
            addProjectLink(links, "Source repository", repositoryUrl(model.getScm().getDeveloperConnection(),
                    model.getScm().getConnection()));
        }
        if (model.getIssueManagement() != null) {
            addProjectLink(links, "Issue tracker", model.getIssueManagement().getUrl());
        }
        if (model.getCiManagement() != null) {
            addProjectLink(links, "CI", model.getCiManagement().getUrl());
        }
        for (org.apache.maven.model.MailingList list : safeList(model.getMailingLists())) {
            String url = firstHttpUrl(list.getArchive(), list.getSubscribe(), list.getUnsubscribe());
            if (url != null) {
                addProjectLink(links, "Mailing lists", url);
                break;
            }
        }
    }

    private void addProjectLink(List<MenuLink> links, String label, String url) {
        if (!isHttpUrl(url)) {
            return;
        }
        MenuLink link = new MenuLink();
        link.setLabel(label);
        link.setUrl(url);
        link.setGroup("Project links");
        links.add(link);
    }

    /**
     * Turns an SCM connection ({@code scm:git:https://...}, {@code git:https://...})
     * into the plain http(s) URL it points at; {@code null} when no connection
     * yields an http(s) URL.
     */
    private static String repositoryUrl(String... connections) {
        for (String connection : connections) {
            String url = connection == null ? "" : connection.trim();
            if (url.startsWith("scm:")) {
                url = url.substring(4);
            }
            // Strip the VCS scheme prefix (git:, svn:, svn+ssh:) — but keep
            // the http(s) scheme of a bare URL untouched.
            if (url.startsWith("git:") || url.startsWith("svn:") || url.startsWith("svn+ssh:")) {
                url = url.substring(url.indexOf(':') + 1);
            }
            if (isHttpUrl(url)) {
                return url;
            }
        }
        return null;
    }

    /** Returns the first of the given values that is an http(s) URL. */
    private static String firstHttpUrl(String... candidates) {
        for (String candidate : candidates) {
            if (isHttpUrl(candidate == null ? null : candidate.trim())) {
                return candidate.trim();
            }
        }
        return null;
    }

    private static boolean isHttpUrl(String value) {
        return value != null && (value.startsWith("http://") || value.startsWith("https://"));
    }

    /**
     * Extracts the root POM details (modules, team, licenses, SCM, issue
     * management, CI management, mailing lists, distribution management) from
     * the build-start project's model, so the dashboard can present them as a
     * menu of project detail views.
     */
    private ProjectDetails extractProjectDetails() {
        Model model = project.getModel();
        if (model == null) {
            return null;
        }
        return new ProjectDetails(
                safeList(model.getModules()),
                toDevelopers(model.getDevelopers()),
                toContributors(model.getContributors()),
                toLicenses(model.getLicenses()),
                model.getScm() == null ? null
                        : new ProjectDetails.Scm(model.getScm().getConnection(),
                                model.getScm().getDeveloperConnection(), model.getScm().getTag()),
                model.getIssueManagement() == null ? null
                        : new ProjectDetails.IssueManagement(model.getIssueManagement().getSystem(),
                                model.getIssueManagement().getUrl()),
                model.getCiManagement() == null ? null
                        : new ProjectDetails.CiManagement(model.getCiManagement().getSystem(),
                                model.getCiManagement().getUrl()),
                toMailingLists(model.getMailingLists()),
                toDistributionManagement(model.getDistributionManagement()));
    }

    private static <T> List<T> safeList(List<T> source) {
        return source == null ? List.of() : List.copyOf(source);
    }

    private static List<ProjectDetails.Developer> toDevelopers(List<org.apache.maven.model.Developer> source) {
        return safeList(source).stream()
                .map(developer -> new ProjectDetails.Developer(developer.getId(), developer.getName(),
                        developer.getEmail(), developer.getUrl(), developer.getOrganization(),
                        developer.getRoles() == null ? null : String.join(", ", developer.getRoles()),
                        developer.getTimezone()))
                .toList();
    }

    private static List<ProjectDetails.Developer> toContributors(List<org.apache.maven.model.Contributor> source) {
        return safeList(source).stream()
                .map(contributor -> new ProjectDetails.Developer(null, contributor.getName(),
                        contributor.getEmail(), contributor.getUrl(), contributor.getOrganization(), null, null))
                .toList();
    }

    private static List<ProjectDetails.License> toLicenses(List<org.apache.maven.model.License> source) {
        return safeList(source).stream()
                .map(license -> new ProjectDetails.License(license.getName(), license.getUrl(),
                        license.getDistribution(), license.getComments()))
                .toList();
    }

    private static List<ProjectDetails.MailingList> toMailingLists(List<org.apache.maven.model.MailingList> source) {
        return safeList(source).stream()
                .map(list -> new ProjectDetails.MailingList(list.getName(), list.getSubscribe(),
                        list.getUnsubscribe(), list.getPost(), list.getArchive()))
                .toList();
    }

    private static ProjectDetails.DistributionManagement toDistributionManagement(
            org.apache.maven.model.DistributionManagement source) {
        if (source == null) {
            return null;
        }
        return new ProjectDetails.DistributionManagement(
                toRepositories(source.getRepository()),
                toRepositories(source.getSnapshotRepository()),
                source.getSite() == null ? null : source.getSite().getUrl());
    }

    private static List<ProjectDetails.Repository> toRepositories(
            org.apache.maven.model.Repository source) {
        if (source == null) {
            return List.of();
        }
        return List.of(new ProjectDetails.Repository(source.getId(), source.getName(), source.getUrl()));
    }

    /**
     * Merges the snapshot of the current build into the persisted history
     * under the {@link HistoryMergePolicy} rules: dedup against repeated runs,
     * a scope check on the project coordinates, invariant validation and an
     * optional delta guard, then an in-order insert trimmed to the retention
     * (keeping release snapshots) and an atomic save. Depending on the
     * {@code historyMode} the file is appended to, only written for release
     * builds, never touched (read-only) or skipped (off). Returns the
     * snapshots to render as trend charts; a broken or unwritable history file
     * only produces a warning, never fails the build.
     */
    private List<Snapshot> updateHistory(Map<Tool, ToolFindings> results, int modulesScanned,
            Set<Tool> reportedTools) {
        String mode = resolveHistoryMode();
        if ("off".equals(mode)) {
            getLog().info("Findings history is disabled (historyMode=off).");
            return List.of();
        }

        File historyFile = resolveHistoryFile();
        FindingsHistory history;
        try {
            history = FindingsHistory.load(historyFile);
        } catch (IOException | RuntimeException e) {
            getLog().warn("Could not read the findings history " + historyFile + ": " + e.getMessage());
            if (historyFile.isFile()) {
                try {
                    File backup = FindingsHistory.backup(historyFile);
                    getLog().warn("The unreadable history was kept for recovery at " + backup);
                } catch (IOException backupFailure) {
                    getLog().warn("Could not back up the unreadable history: " + backupFailure.getMessage());
                }
            }
            getLog().warn("Starting a new history.");
            history = new FindingsHistory();
        }

        Snapshot snapshot = currentSnapshot(results, modulesScanned, reportedTools);
        if ("read-only".equals(mode)) {
            getLog().info("Findings history mode is read-only — " + history.size()
                    + " stored snapshot(s) rendered, the file was not modified.");
            return history.getSnapshots();
        }

        String currentProject = HistoryMergePolicy.coordinates(project.getGroupId(), project.getArtifactId());
        String mismatch = new HistoryMergePolicy().scopeMismatch(history.getSnapshots(), currentProject);
        if (mismatch != null) {
            getLog().warn("The findings history " + historyFile + " belongs to project " + mismatch
                    + ", not " + currentProject + " — leaving it untouched.");
            return history.getSnapshots();
        }

        if ("release-only".equals(mode) && !snapshot.isRelease()) {
            getLog().info("Version " + snapshot.getVersion() + " is not a release build — "
                    + "the findings history was left untouched (historyMode=release-only).");
            return history.getSnapshots();
        }

        HistoryMergePolicy policy = new HistoryMergePolicy();
        Snapshot newest = HistoryMergePolicy.newest(history.getSnapshots());
        if (policy.isDuplicate(snapshot, newest)) {
            getLog().info("The current build repeats the newest stored snapshot — "
                    + "the findings history was not changed.");
            return history.getSnapshots();
        }

        List<String> violations = policy.violations(snapshot);
        if (!violations.isEmpty()) {
            getLog().warn("The current snapshot violates the history invariants and was not stored: "
                    + String.join("; ", violations));
            return history.getSnapshots();
        }

        checkDelta(snapshot, newest);
        history.insert(snapshot);
        history.trimKeepingReleases(historyRetention);
        try {
            history.save(historyFile);
            getLog().info("Updated the findings history " + historyFile
                    + " (" + history.size() + " snapshot(s) stored).");
        } catch (IOException e) {
            getLog().warn("Could not write the findings history " + historyFile + ": " + e.getMessage());
        }
        return history.getSnapshots();
    }

    /**
     * Warns when the total number of findings jumps by more than
     * {@code historyMaxDeltaPercent} percent versus the newest stored snapshot
     * — the classic sign of a broken parser or a partial build.
     */
    private void checkDelta(Snapshot snapshot, Snapshot newest) {
        if (historyMaxDeltaPercent <= 0 || newest == null) {
            return;
        }
        int previous = newest.getTools().values().stream().mapToInt(Snapshot.ToolStats::getTotal).sum();
        int current = snapshot.getTools().values().stream().mapToInt(Snapshot.ToolStats::getTotal).sum();
        if (previous == 0) {
            if (current > 0) {
                getLog().warn("The findings total jumped from 0 to " + current
                        + " compared to the previous snapshot — please verify that all analysis tools ran.");
            }
            return;
        }
        int changePercent = Math.abs(current - previous) * 100 / previous;
        if (changePercent > historyMaxDeltaPercent) {
            getLog().warn("The findings total changed from " + previous + " to " + current + " (" + changePercent
                    + "%), more than the configured historyMaxDeltaPercent of " + historyMaxDeltaPercent
                    + "% — please verify that all analysis tools ran before committing the history.");
        }
    }

    private String resolveHistoryMode() {
        if (historyMode == null || historyMode.isBlank()) {
            return "append";
        }
        String mode = historyMode.trim().toLowerCase(java.util.Locale.ROOT);
        if (!List.of("append", "release-only", "read-only", "off").contains(mode)) {
            getLog().warn("Unknown historyMode '" + historyMode + "' — falling back to 'append'.");
            return "append";
        }
        return mode;
    }

    private Snapshot currentSnapshot(Map<Tool, ToolFindings> results, int modulesScanned, Set<Tool> reportedTools) {
        Map<Tool, Snapshot.ToolStats> stats = new EnumMap<>(Tool.class);
        results.forEach((tool, findings) -> stats.put(tool, Snapshot.ToolStats.of(findings)));
        String version = project.getVersion();
        boolean release = version != null && !version.toLowerCase(java.util.Locale.ROOT).endsWith("-snapshot");
        String coordinates = HistoryMergePolicy.coordinates(project.getGroupId(), project.getArtifactId());
        return new Snapshot(Instant.now().truncatedTo(ChronoUnit.SECONDS), version, release, modulesScanned, stats,
                coordinates, reportedTools);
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