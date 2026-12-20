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

        // The trend section with the snapshot scope selector is present.
        assertTrue(html.contains("id=\"trends\""));
        assertTrue(html.contains("data-scope=\"all\""));
        assertTrue(html.contains("data-scope=\"releases\""));
        assertTrue(html.contains("id=\"chart-tools\""));
        assertTrue(html.contains("id=\"chart-severity\""));

        // The trend section is a collapsed accordion, like the tool sections.
        assertTrue(html.contains("<details class=\"tool trends\" id=\"trends\">"));
        assertTrue(html.contains("<summary><span class=\"chevron\">&#9656;</span>Findings trend"));
        assertFalse(html.contains("<details class=\"tool trends\" id=\"trends\" open>"),
                "the trend section must be collapsed by default");

        // The snapshots are embedded as JSON for the inline SVG chart script.
        assertTrue(html.contains("id=\"findings-history\""));
        assertTrue(html.contains("\"timestamp\":\"2026-12-01T10:00:00Z\""));
        assertTrue(html.contains("\"release\":true"));
        assertTrue(html.contains("\"PMD\":{\"total\":3,\"severities\":{\"HIGH\":1}}"));

        // Sparkline slots are rendered on every tool card.
        assertTrue(html.contains("data-spark=\"PMD\""));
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
    void rendersCollapsibleToolSections() throws Exception {
        ToolFindings spotbugs = new ToolFindings(Tool.SPOTBUGS);
        spotbugs.add(new Finding(Tool.SPOTBUGS, "mod-a", "A.java", 42, 1, "EI_EXPOSE_REP",
                "May expose internal representation", Severity.HIGH));
        List<ToolFindings> tools = List.of(spotbugs, new ToolFindings(Tool.PMD));

        File rendered = new ModernSiteRenderer().render(tempDir.resolve("site").toFile(), "index", "Accordion", tools);
        String html = Files.readString(rendered.toPath());

        // Every tool is a collapsed <details> element with a clickable header.
        assertTrue(html.contains("<details class=\"tool\" id=\"tool-spotbugs\">"));
        assertTrue(html.contains("<summary><span class=\"chevron\">&#9656;</span>SpotBugs"));
        assertTrue(html.contains("<summary><span class=\"chevron\">&#9656;</span>PMD"));
        assertFalse(html.contains(" open>"), "sections must be collapsed by default");

        // The card anchor links still target the collapsible sections.
        assertTrue(html.contains("href=\"#tool-spotbugs\""));
        assertTrue(html.contains("hashchange"), "anchor navigation must expand the section");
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