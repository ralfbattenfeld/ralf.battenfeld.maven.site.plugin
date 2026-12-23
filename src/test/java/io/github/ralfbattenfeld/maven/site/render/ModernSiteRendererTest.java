package io.github.ralfbattenfeld.maven.site.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.MenuLink;
import io.github.ralfbattenfeld.maven.site.model.ProjectDetails;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;
import io.github.ralfbattenfeld.maven.site.model.ToolFindings;

class ModernSiteRendererTest {

    @TempDir
    Path tempDir;

    @Test
    void rendersSelfContainedDashboard() throws Exception {
        ToolFindings checkstyle = new ToolFindings(Tool.CHECKSTYLE);
        checkstyle.add(new Finding(Tool.CHECKSTYLE, "mod-a", "src/main/java/A.java", 10, 1, "UnusedImports",
                "Unused import <script>alert('x')</script>", Severity.HIGH));
        checkstyle.add(new Finding(Tool.CHECKSTYLE, "mod-a", "src/main/java/A.java", 20, 1, "LineLength",
                "Line is too long", Severity.MEDIUM));

        List<ToolFindings> tools = List.of(
                checkstyle,
                new ToolFindings(Tool.PMD),
                new ToolFindings(Tool.SPOTBUGS),
                new ToolFindings(Tool.ERROR_PRONE));

        File outputDir = tempDir.resolve("site").toFile();
        File rendered = new ModernSiteRenderer().render(outputDir, "index", "Test Build", tools);

        assertTrue(rendered.isFile(), "rendered HTML file should exist");
        assertEquals("index.html", rendered.getName());

        String html = Files.readString(rendered.toPath());
        assertTrue(html.startsWith("<!DOCTYPE html>"), "should be a full HTML document");
        assertTrue(html.contains("<title>Test Build</title>"));
        assertTrue(html.contains("<style>"), "styles should be inlined");
        assertTrue(html.contains("<script>"), "script should be inlined");
        assertTrue(html.contains("</head>"), "head must be closed");
        assertTrue(html.contains("</body>"), "body must be closed");

        // Each tool gets its own section, including the ones without findings.
        assertTrue(html.contains("Checkstyle"));
        assertTrue(html.contains("PMD"));
        assertTrue(html.contains("SpotBugs"));
        assertTrue(html.contains("Error Prone"));
        assertTrue(html.contains("No findings reported by PMD."));

        // Findings are rendered with their data.
        assertTrue(html.contains("mod-a"));
        assertTrue(html.contains("A.java"));
        assertTrue(html.contains("UnusedImports"));
        assertTrue(html.contains("data-severity=\"high\""));
        assertTrue(html.contains("data-severity=\"medium\""));

        // Special characters in messages must be escaped, not interpreted.
        assertTrue(html.contains("&lt;script&gt;"), "angle brackets must be escaped");
        assertFalse(html.contains("<script>alert"), "raw script injection must not appear");
    }

    @Test
    void embedsHistoryAndTrendControls() throws Exception {
        List<ToolFindings> tools = List.of(new ToolFindings(Tool.PMD));
        List<Snapshot> history = List.of(
                new Snapshot(Instant.parse("2026-12-01T10:00:00Z"), "1.0.0-SNAPSHOT", false, 1,
                        Map.of(Tool.PMD, new Snapshot.ToolStats(3, Map.of(Severity.HIGH, 1)))),
                new Snapshot(Instant.parse("2026-12-02T10:00:00Z"), "1.0.0", true, 1,
                        Map.of(Tool.PMD, new Snapshot.ToolStats(2, Map.of()))));

        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Trends", tools,
                history);
        String html = Files.readString(rendered.toPath());

        // The trend view with the snapshot scope selector is present.
        assertTrue(html.contains("id=\"view-trends\""));
        assertTrue(html.contains("data-scope=\"all\""));
        assertTrue(html.contains("data-scope=\"releases\""));
        assertTrue(html.contains("id=\"chart-tools\""));
        assertTrue(html.contains("id=\"chart-severity\""));

        // The trend is its own view, selected via the sidebar menu; only the
        // Overview view is active on load.
        assertTrue(html.contains("<section class=\"view\" id=\"view-trends\">"));
        assertTrue(html.contains("<section class=\"view active\" id=\"view-overview\">"));
        assertTrue(html.contains("href=\"#view-trends\""), "the sidebar must link to the trend view");

        // The snapshots are embedded as JSON for the inline SVG chart script.
        assertTrue(html.contains("id=\"findings-history\""));
        assertTrue(html.contains("\"timestamp\":\"2026-12-01T10:00:00Z\""));
        assertTrue(html.contains("\"release\":true"));
        assertTrue(html.contains("\"PMD\":{\"total\":3,\"severities\":{\"HIGH\":1}}"));

        // Sparkline slots are rendered on every tool card.
        assertTrue(html.contains("data-spark=\"PMD\""));

        // Tools a snapshot did not report chart as null (a gap in the line)
        // instead of dipping to zero — the fake "all findings fixed" dip.
        assertTrue(html.contains("function reported(s,tool)"));
        assertTrue(html.contains("function measured(v)"), "unmeasured points must be recognized");
        assertTrue(html.contains("return any?sum:null;"),
                "a severity total without any measured tool must stay unmeasured");
    }

    @Test
    void rendersTrendHintWithoutHistory() throws Exception {
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "First",
                List.of(new ToolFindings(Tool.PMD)));
        String html = Files.readString(rendered.toPath());
        assertTrue(html.contains("No history yet"));
        assertFalse(html.contains("data-scope="), "the scope selector only appears with history");
    }

    @Test
    void rendersSidebarNavigationAndViews() throws Exception {
        ToolFindings spotbugs = new ToolFindings(Tool.SPOTBUGS);
        spotbugs.add(new Finding(Tool.SPOTBUGS, "mod-a", "A.java", 42, 1, "EI_EXPOSE_REP",
                "May expose internal representation", Severity.HIGH));
        List<ToolFindings> tools = List.of(spotbugs, new ToolFindings(Tool.PMD));

        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Shell", tools);
        String html = Files.readString(rendered.toPath());

        // Each tool is one view in the main part, addressed by the sidebar.
        assertTrue(html.contains("<section class=\"view tool-view\" id=\"view-tool-spotbugs\">"));
        assertTrue(html.contains("<section class=\"view tool-view\" id=\"view-tool-pmd\">"));
        assertTrue(html.contains("href=\"#view-tool-spotbugs\" data-view=\"view-tool-spotbugs\""));
        assertTrue(html.contains("href=\"#view-tool-pmd\" data-view=\"view-tool-pmd\""));

        // Exactly one view (the Overview) is active on load.
        assertTrue(html.contains("<section class=\"view active\" id=\"view-overview\">"));
        assertEquals(1, countOccurrences(html, "view active"), "exactly one view must be active on load");

        // The legacy card anchors still route through the hash router.
        assertTrue(html.contains("href=\"#tool-spotbugs\""));
        assertTrue(html.contains("function showView(id,pushHash)"));
        assertTrue(html.contains("hashchange"), "deep links must switch views");

        // The accordion wrappers are gone: the sidebar menu replaces them.
        assertFalse(html.contains("<details"), "the sidebar menu replaces the accordions");
    }

    @Test
    void rendersCollapsibleSidebarGroups() throws Exception {
        ToolFindings spotbugs = new ToolFindings(Tool.SPOTBUGS);
        spotbugs.add(new Finding(Tool.SPOTBUGS, "mod-a", "A.java", 42, 1, "EI_EXPOSE_REP",
                "May expose internal representation", Severity.HIGH));

        ProjectDetails details = new ProjectDetails(List.of("mod-a"), List.of(), List.of(), List.of(), null, null,
                null, List.of(), null);
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Groups",
                List.of(spotbugs, new ToolFindings(Tool.PMD)), List.of(), details);
        String html = Files.readString(rendered.toPath());

        // Both groups exist as collapsible containers, collapsed by default.
        assertTrue(html.contains("<li class=\"nav-group collapsed\" id=\"nav-group-details\">"));
        assertTrue(html.contains("<li class=\"nav-group collapsed\" id=\"nav-group-tools\">"));
        assertEquals(2, countOccurrences(html, "nav-group collapsed"),
                "both groups must start collapsed");

        // Each group header is a toggle button referencing its child list.
        assertTrue(html.contains("class=\"nav-toggle\" aria-expanded=\"false\" aria-controls=\"nav-details-list\""));
        assertTrue(html.contains("class=\"nav-toggle\" aria-expanded=\"false\" aria-controls=\"nav-tools-list\""));
        assertTrue(html.contains("id=\"nav-details-list\""));
        assertTrue(html.contains("id=\"nav-tools-list\""));

        // The collapsed child list is hidden by CSS ...
        assertTrue(html.contains(".side-nav .nav-group.collapsed .nav-group-list{display:none}"));

        // ... and the router re-opens the group of the active view, so deep
        // links and search jumps always reveal the selected entry.
        assertTrue(html.contains("function openGroupOf(link)"));
        assertTrue(html.contains("openGroupOf(a)"), "showView must expand the group of the active link");

        // On phones the groups dissolve into the chip bar: every entry stays
        // visible regardless of the collapse state.
        assertTrue(html.contains(".side-nav .nav-group.collapsed .nav-group-list{display:contents}"));
    }

    @Test
    void rendersAppearanceFlavors() throws Exception {
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Themes",
                List.of(new ToolFindings(Tool.PMD)));
        String html = Files.readString(rendered.toPath());

        // The header carries the appearance selector with all four flavors.
        assertTrue(html.contains("id=\"theme-select\""));
        assertTrue(html.contains("<option value=\"light\">Light</option>"));
        assertTrue(html.contains("<option value=\"dark\">Dark</option>"));
        assertTrue(html.contains("<option value=\"darcula-dark\">Darcula dark</option>"));
        assertTrue(html.contains("<option value=\"darcula-light\">Darcula light</option>"));

        // Each dark flavor defines its own palette on the root element.
        assertTrue(html.contains(":root[data-theme=dark]"));
        assertTrue(html.contains(":root[data-theme=darcula-dark]"));
        assertTrue(html.contains(":root[data-theme=darcula-light]"));
        assertTrue(html.contains("@media (prefers-color-scheme:dark)"),
                "visitors without a stored choice must follow the system preference");

        // The boot script applies the stored flavor before the first paint.
        assertTrue(html.contains("maven-site-collector-theme"));
        assertTrue(html.contains("document.documentElement.setAttribute('data-theme',theme)"));
    }

    @Test
    void rendersPagersWithSelectablePageSize() throws Exception {
        ToolFindings pmd = new ToolFindings(Tool.PMD);
        for (int i = 0; i < 12; i++) {
            pmd.add(new Finding(Tool.PMD, "mod-a", "A" + i + ".java", i, 1, "Rule" + i,
                    "message " + i, Severity.MEDIUM));
        }
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Paging",
                List.of(pmd, new ToolFindings(Tool.RAT)));
        String html = Files.readString(rendered.toPath());

        // Only tables with findings get a pager.
        assertEquals(1, countOccurrences(html, "class=\"pager\""));
        assertTrue(html.contains("class=\"page-size\""));
        assertTrue(html.contains("<option value=\"10\" selected>10</option>"), "10 is the default page size");
        assertTrue(html.contains("<option value=\"50\">50</option>"));
        assertTrue(html.contains("<option value=\"100\">100</option>"));
        assertTrue(html.contains("<option value=\"all\">All</option>"));
        assertTrue(html.contains("pager-info"));
        assertTrue(html.contains("page-prev"));
        assertTrue(html.contains("page-next"));

        // The pager script must tolerate tool sections without any pager
        // controls (clean tools render no pager markup) — a null dereference
        // there would break paging for every other table.
        assertTrue(html.contains("if(!rows.length||!info||!prev||!next||!sizeSelect)"),
                "makePager must guard against sections without pager controls");
    }

    @Test
    void rendersColumnSortFilterAndExportControls() throws Exception {
        ToolFindings pmd = new ToolFindings(Tool.PMD);
        pmd.add(new Finding(Tool.PMD, "mod-a", "A.java", 1, 1, "Rule0", "message", Severity.MEDIUM));
        pmd.add(new Finding(Tool.PMD, "mod-b", "B.java", 9, 3, "Rule1", "message 2", Severity.HIGH));
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Cols",
                List.of(pmd, new ToolFindings(Tool.SPOTBUGS)));
        String html = Files.readString(rendered.toPath());

        // Every column header is a sort button with an indicator span.
        assertEquals(6, countOccurrences(html, "class=\"sort-btn\""),
                "all six column headers must be sortable");
        assertTrue(html.contains("class=\"sort-ind\""));

        // A filter input per column, addressing columns by index.
        assertEquals(6, countOccurrences(html, "class=\"col-filter\""),
                "all six columns must have a filter input");
        for (int col = 0; col < 6; col++) {
            assertTrue(html.contains("data-col=\"" + col + "\""));
        }

        // Export bar with CSV/JSON/XML buttons, only on the table with findings.
        assertEquals(1, countOccurrences(html, "class=\"export\""));
        assertTrue(html.contains("export-csv"));
        assertTrue(html.contains("export-json"));
        assertTrue(html.contains("export-xml"));

        // The inlined script wires sorting, column filtering and export.
        assertTrue(html.contains("function sortBy(col)"));
        assertTrue(html.contains("function passColumnFilters(row)"));
        assertTrue(html.contains("URL.createObjectURL"));
    }

    @Test
    void rendersResponsiveLayout() throws Exception {
        ToolFindings pmd = new ToolFindings(Tool.PMD);
        pmd.add(new Finding(Tool.PMD, "mod-a", "A.java", 1, 1, "Rule0", "message", Severity.MEDIUM));
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Resp",
                List.of(pmd, new ToolFindings(Tool.SPOTBUGS)));
        String html = Files.readString(rendered.toPath());

        // Viewport meta tag enables device-width scaling on mobile browsers.
        assertTrue(html.contains("name=\"viewport\""),
                "the page must declare a responsive viewport meta tag");

        // Small-screen breakpoint adjusts spacing, stacking and wrapping.
        assertTrue(html.contains("@media (max-width:700px)"),
                "a small-screen media query must be present");
        assertTrue(html.contains(".cards{grid-template-columns:1fr"),
                "cards must stack into a single column on small screens");
        assertTrue(html.contains("flex-wrap:wrap"),
                "filter controls must be allowed to wrap on small screens");

        // The sidebar collapses into a horizontally scrolling chip bar.
        assertTrue(html.contains(".side-nav ul{flex-direction:row"),
                "the sidebar must become a chip bar on small screens");
        assertTrue(html.contains("grid-template-areas:'header header'"),
                "the desktop layout must be a header/nav/main shell grid");

        // Trend charts keep a readable minimum size and scroll instead of
        // shrinking their axis labels on narrow screens.
        assertTrue(html.contains(".chart{overflow-x:auto}"));
        assertTrue(html.contains("min-width:520px"));
    }

    @Test
    void cleanToolSectionsCarryNoPagerControls() throws Exception {
        ToolFindings pmd = new ToolFindings(Tool.PMD);
        pmd.add(new Finding(Tool.PMD, "mod-a", "A.java", 1, 1, "Rule0", "message", Severity.MEDIUM));
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Mixed",
                List.of(pmd, new ToolFindings(Tool.SPOTBUGS), new ToolFindings(Tool.RAT)));
        String html = Files.readString(rendered.toPath());

        // Only the section with findings gets pager markup; the others must
        // not, otherwise makePager would find controls that do not exist.
        assertEquals(1, countOccurrences(html, "class=\"pager\""));
        assertTrue(html.contains("<p class=\"empty\">No findings reported by SpotBugs.</p>"));
    }

    @Test
    void rendersDescriptionVersionAndMenuLinks() throws Exception {
        MenuLink apache = new MenuLink();
        apache.setLabel("Apache Software Foundation");
        apache.setUrl("https://www.apache.org/");
        apache.setGroup("External");
        MenuLink download = new MenuLink();
        download.setLabel("Download");
        download.setUrl("https://example.com/download");
        download.setIcon("\uD83D\uDCE6");
        MenuLink docs = new MenuLink();
        docs.setLabel("Docs");
        docs.setUrl("https://example.com/docs");
        docs.setPosition("start");
        MenuLink unsafe = new MenuLink();
        unsafe.setLabel("Unsafe");
        unsafe.setUrl("javascript:alert(1)");
        MenuLink markedUp = new MenuLink();
        markedUp.setLabel("<script>alert(1)</script>");
        markedUp.setUrl("https://example.com/x");
        PageOptions options = new PageOptions("A short project description.", "1.2.3",
                List.of(apache, download, docs, unsafe, markedUp));

        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Custom",
                List.of(new ToolFindings(Tool.PMD)), List.of(), null, options);
        String html = Files.readString(rendered.toPath());

        // The description replaces the default subtitle, the version is shown
        // statically as a badge next to the title.
        assertTrue(html.contains("<p class=\"subtitle\">A short project description. &middot; generated "));
        assertFalse(html.contains("Static analysis findings across all reactor modules"));
        assertTrue(html.contains("class=\"version-badge\" title=\"Project version\">v1.2.3</span>"));

        // Links of one group render together as a collapsible group with an
        // external-link marker; the group label comes from the configuration.
        assertTrue(html.contains(">External <span class=\"chev\""));
        assertTrue(html.contains("href=\"https://www.apache.org/\" target=\"_blank\" rel=\"noopener\""));
        assertTrue(html.contains("Apache Software Foundation"));
        assertTrue(html.contains("class=\"nav-icon\">\uD83D\uDCE6</span>"));
        assertTrue(html.contains("class=\"ext\""));

        // Non-http(s) URLs are dropped defensively; labels are HTML-escaped.
        assertFalse(html.contains("javascript:"), "non-http URLs must never be rendered");
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"),
                "a label with markup must be escaped, not interpreted");

        // A start-position link renders above the Overview entry; the default
        // (end) links render below the built-in menu groups.
        assertTrue(html.indexOf(">Docs<span") < html.indexOf(">Overview</a>"),
                "start-position links must render above the Overview entry");
        assertTrue(html.indexOf(">Apache Software Foundation") > html.indexOf(">Overview</a>"),
                "end-position links must render below the built-in menu");
    }

    @Test
    void keepsDefaultHeaderWithoutCustomization() throws Exception {
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Plain",
                List.of(new ToolFindings(Tool.PMD)), List.of(), null, null);
        String html = Files.readString(rendered.toPath());

        assertTrue(html.contains("Static analysis findings across all reactor modules"),
                "without options the default subtitle stays");
        assertFalse(html.contains("title=\"Project version\""), "no version badge without a version");
        assertFalse(html.contains("nav-group-links-"), "no menu link groups without links");
    }

    @Test
    void rendersProjectDetailsMenuAndViews() throws Exception {
        ProjectDetails details = new ProjectDetails(
                List.of("commons-compress-core", "commons-compress-tools"),
                List.of(new ProjectDetails.Developer("jdoe", "John Doe", "jdoe@example.com",
                        "https://example.com/jdoe", "ACME", "Committer", "Europe/Berlin")),
                List.of(new ProjectDetails.Developer("asmith", "Alice Smith", null, null, null, null, null)),
                List.of(new ProjectDetails.License("Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0.txt",
                        "remote repo", null)),
                new ProjectDetails.Scm("scm:git:https://git.example.com/repo.git",
                        "scm:git:git@example.com:repo.git", "HEAD"),
                new ProjectDetails.IssueManagement("GitHub Issues", "https://github.com/example/repo/issues"),
                new ProjectDetails.CiManagement("GitHub Actions", "https://github.com/example/repo/actions"),
                List.of(new ProjectDetails.MailingList("User List", "https://lists.example.com/subscribe",
                        "https://lists.example.com/unsubscribe", "dev@example.com",
                        "https://lists.example.com/archives")),
                new ProjectDetails.DistributionManagement(
                        List.of(new ProjectDetails.Repository("apache.releases", "Apache Releases",
                                "https://repository.example.com/releases")),
                        List.of(new ProjectDetails.Repository("apache.snapshots", "Apache Snapshots",
                                "https://repository.example.com/snapshots")),
                        "https://example.com/site"));

        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Details",
                List.of(new ToolFindings(Tool.PMD)), List.of(), details);
        String html = Files.readString(rendered.toPath());

        // The sidebar carries a "Project details" collapsible group with all
        // eight entries.
        assertTrue(html.contains("id=\"nav-group-details\""));
        assertTrue(html.contains("aria-controls=\"nav-details-list\">Project details"));
        for (String viewId : List.of("view-modules", "view-team", "view-licenses", "view-scm", "view-issues",
                "view-ci", "view-mailing-lists", "view-distribution")) {
            assertTrue(html.contains("data-view=\"" + viewId + "\""), "menu entry for " + viewId);
            assertTrue(html.contains("href=\"#" + viewId + "\""), "menu anchor must link to #" + viewId);
            assertTrue(html.contains("id=\"" + viewId + "\""), "view section for " + viewId);
        }

        // Modules are rendered as a chip list with a count badge.
        assertTrue(html.contains("<code>commons-compress-core</code>"));
        assertTrue(html.contains("<code>commons-compress-tools</code>"));

        // Team: developers and contributors tables with mailto links.
        assertTrue(html.contains("John Doe"));
        assertTrue(html.contains("mailto:jdoe@example.com"));
        assertTrue(html.contains(">Developers</h3>"));
        assertTrue(html.contains(">Contributors</h3>"));

        // Licenses link to their URL.
        assertTrue(html.contains("https://www.apache.org/licenses/LICENSE-2.0.txt"));

        // SCM shows the connection plus a derived, copy-pasteable checkout command.
        assertTrue(html.contains("git clone https://git.example.com/repo.git"));
        assertTrue(html.contains("class=\"snippet\""));
        assertTrue(html.contains("scm:git:git@example.com:repo.git"));

        // Issue/CI management show system and URL.
        assertTrue(html.contains("GitHub Issues"));
        assertTrue(html.contains("https://github.com/example/repo/issues"));
        assertTrue(html.contains("https://github.com/example/repo/actions"));

        // Mailing lists and distribution management render links.
        assertTrue(html.contains("dev@example.com"));
        assertTrue(html.contains("https://repository.example.com/releases"));
        assertTrue(html.contains("https://repository.example.com/snapshots"));
        assertTrue(html.contains("https://example.com/site"));

        // The empty-state hint must not appear when the data is present.
        assertFalse(html.contains("Not defined in the root POM."));
    }

    @Test
    void rendersProjectDetailsEmptyStatesAndOmitsMenuWithoutDetails() throws Exception {
        // Without details (older call style) the menu group is not rendered.
        File noDetails = new ModernSiteRenderer().render(tempDir.resolve("a").toFile(), "index", "NoDetails",
                List.of(new ToolFindings(Tool.PMD)));
        String htmlNoDetails = Files.readString(noDetails.toPath());
        assertFalse(htmlNoDetails.contains("id=\"nav-group-details\""));
        assertFalse(htmlNoDetails.contains("id=\"view-modules\""));

        // With an empty model every section stays in the menu but shows the
        // empty hint instead of hiding.
        ProjectDetails empty = new ProjectDetails(List.of(), List.of(), List.of(), List.of(), null, null, null,
                List.of(), null);
        File rendered = new ModernSiteRenderer().render(tempDir.resolve("b").toFile(), "index", "Empty",
                List.of(new ToolFindings(Tool.PMD)), List.of(), empty);
        String html = Files.readString(rendered.toPath());
        assertTrue(html.contains("id=\"view-modules\""));
        assertTrue(html.contains("id=\"view-distribution\""));
        assertEquals(8, countOccurrences(html, "Not defined in the root POM."));
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }

    @Test
    void escapesHtmlSpecialCharacters() {
        assertEquals("&lt;a href=&quot;x&quot;&gt;&amp;&#39;y&#39;",
                ModernSiteRenderer.escapeHtml("<a href=\"x\">&'y'"));
        assertEquals("", ModernSiteRenderer.escapeHtml(null));
        assertEquals("plain text", ModernSiteRenderer.escapeHtml("plain text"));
    }
}