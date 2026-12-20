package io.github.ralfbattenfeld.maven.site.render;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import io.github.ralfbattenfeld.maven.site.history.SnapshotJson;
import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Snapshot;
import io.github.ralfbattenfeld.maven.site.model.Tool;
import io.github.ralfbattenfeld.maven.site.model.ToolFindings;

/**
 * Renders the collected findings into a single, modern, self-contained HTML
 * page. The output has all styling and behaviour inlined (no external
 * CSS/JS/CDN dependencies) and deliberately avoids the classic Maven site
 * machinery (no {@code site.xml}, no Doxia velets, no skin decoration).
 */
public class ModernSiteRenderer {

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * The column headers of every findings table. All tables share this
     * layout, so the inlined script can address columns by index.
     */
    private static final String[] TABLE_COLUMNS = {"Severity", "Module", "File", "Line", "Rule", "Message"};

    /**
     * Renders the given findings without any trend history.
     */
    public File render(File outputDirectory, String outputName, String title, List<ToolFindings> toolFindings)
            throws IOException {
        return render(outputDirectory, outputName, title, toolFindings, List.of());
    }

    /**
     * Renders the given findings to {@code <outputDirectory>/<outputName>.html}
     * and returns the created file.
     *
     * @param outputDirectory the directory to write into, created if needed
     * @param outputName      the file name without the {@code .html} extension
     * @param title           the page title
     * @param toolFindings    the per-tool findings, in display order
     * @param history         the persisted snapshots (oldest first), used to
     *                        draw the trend charts; may be empty
     */
    public File render(File outputDirectory, String outputName, String title, List<ToolFindings> toolFindings,
            List<Snapshot> history) throws IOException {
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw new IOException("Could not create output directory " + outputDirectory);
        }
        File target = new File(outputDirectory, outputName + ".html");
        String html = buildHtml(title, toolFindings, history);
        try (Writer writer = Files.newBufferedWriter(target.toPath(), StandardCharsets.UTF_8)) {
            writer.write(html);
        }
        return target;
    }

    private String buildHtml(String title, List<ToolFindings> toolFindings, List<Snapshot> history) {
        int total = toolFindings.stream().mapToInt(ToolFindings::getTotal).sum();
        Map<Severity, Integer> overall = new java.util.EnumMap<>(Severity.class);
        for (ToolFindings toolFindings1 : toolFindings) {
            toolFindings1.countBySeverity().forEach((severity, count) -> overall.merge(severity, count, Integer::sum));
        }

        StringBuilder html = new StringBuilder(16 * 1024);
        appendDoctypeAndHead(html, title);
        appendStyles(html);
        html.append("<body>");
        appendHeader(html, title, total, overall);
        appendToolbar(html);
        appendSummaryCards(html, toolFindings);
        appendTrendSection(html, history);
        appendToolSections(html, toolFindings);
        appendFooter(html);
        appendHistoryData(html, history);
        appendScript(html);
        html.append("</body></html>");
        return html.toString();
    }

    private void appendDoctypeAndHead(StringBuilder html, String title) {
        html.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n");
        html.append("<meta charset=\"UTF-8\">\n");
        html.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n");
        html.append("<title>").append(escapeHtml(title)).append("</title>\n");
    }

    private void appendStyles(StringBuilder html) {
        html.append("<style>\n");
        html.append(STYLES);
        html.append("</style>\n");
        html.append("</head>\n");
    }

    private void appendHeader(StringBuilder html, String title, int total, Map<Severity, Integer> overall) {
        html.append("<div class=\"container\">\n");
        html.append("<header class=\"page\">\n");
        html.append("<h1>").append(escapeHtml(title)).append("</h1>\n");
        html.append("<p class=\"subtitle\">Static analysis findings across all reactor modules &middot; generated ")
                .append(LocalDateTime.now().format(TIMESTAMP_FORMAT)).append("</p>\n");
        html.append("<div class=\"totals\">");
        html.append(totalBadge("Total", String.valueOf(total), "total"));
        for (Severity severity : Severity.values()) {
            Integer count = overall.get(severity);
            if (count != null && count > 0) {
                html.append(totalBadge(severity.getDisplayName(), String.valueOf(count), cssSeverity(severity)));
            }
        }
        html.append("</div>\n");
        html.append("</header>\n");
    }

    private void appendToolbar(StringBuilder html) {
        html.append("<div class=\"toolbar\">\n");
        html.append("<input id=\"search\" type=\"search\" placeholder=\"Filter findings by file, rule or message...\"");
        html.append(" aria-label=\"Filter findings\">\n");
        html.append("<div class=\"severity-filters\" role=\"group\" aria-label=\"Filter by severity\">");
        html.append("<button class=\"chip active\" data-severity=\"all\">All</button>");
        for (Severity severity : List.of(Severity.HIGH, Severity.MEDIUM, Severity.LOW)) {
            html.append("<button class=\"chip\" data-severity=\"").append(severity.name().toLowerCase())
                    .append("\">").append(severity.getDisplayName()).append("</button>");
        }
        html.append("</div>\n");
        html.append("</div>\n");
    }

    private void appendSummaryCards(StringBuilder html, List<ToolFindings> toolFindings) {
        html.append("<section class=\"cards\">\n");
        for (ToolFindings toolFindings1 : toolFindings) {
            Tool tool = toolFindings1.getTool();
            html.append("<a class=\"card\" href=\"#tool-").append(tool.name().toLowerCase()).append("\">");
            html.append("<span class=\"card-tool\">").append(escapeHtml(tool.getDisplayName())).append("</span>");
            html.append("<span class=\"card-count\">").append(toolFindings1.getTotal()).append("</span>");
            html.append("<span class=\"card-breakdown\">");
            Map<Severity, Integer> counts = toolFindings1.countBySeverity();
            if (counts.isEmpty()) {
                html.append("<span class=\"muted\">clean</span>");
            } else {
                for (Map.Entry<Severity, Integer> entry : counts.entrySet()) {
                    html.append("<span class=\"pill ").append(cssSeverity(entry.getKey())).append("\">")
                            .append(entry.getKey().getDisplayName()).append(": ").append(entry.getValue())
                            .append("</span>");
                }
            }
            html.append("</span>\n");
            html.append("<span class=\"card-spark\" data-spark=\"").append(tool.name()).append("\"></span>\n");
            html.append("</a>\n");
        }
        html.append("</section>\n");
    }

    /**
     * Renders the trend section as a collapsible {@code <details>} element,
     * consistent with the tool sections: the header (title and snapshot count)
     * only reveals the charts when clicked. Its body holds the scope selector
     * (all snapshots vs. release builds only), the two chart containers filled
     * by the inlined script, and a hint while the history is still too short
     * for a trend.
     */
    private void appendTrendSection(StringBuilder html, List<Snapshot> history) {
        html.append("<details class=\"tool trends\" id=\"trends\">\n");
        html.append("<summary><span class=\"chevron\">&#9656;</span>Findings trend")
                .append(" <span class=\"count-badge\" id=\"trend-snapshot-count\">")
                .append(history.size()).append(history.size() == 1 ? " snapshot" : " snapshots")
                .append("</span></summary>\n");
        if (history.isEmpty()) {
            html.append("<p class=\"empty\">No history yet — this page records the first snapshot in the")
                    .append(" project's findings history file. Trend charts appear from the next build on.</p>\n");
            html.append("</details>\n");
            return;
        }
        html.append("<div class=\"tool-body\">\n");
        html.append("<div class=\"scope-filters\" role=\"group\" aria-label=\"Select which snapshots to chart\">");
        html.append("<button class=\"chip active\" data-scope=\"all\">All builds</button>");
        html.append("<button class=\"chip\" data-scope=\"releases\">Releases &amp; tags</button>");
        html.append("</div>\n");
        html.append("<p class=\"muted\" id=\"trend-note\" hidden></p>\n");
        html.append("<h3 class=\"chart-title\">Findings per tool</h3>\n");
        html.append("<div class=\"chart\" id=\"chart-tools\"></div>\n");
        html.append("<h3 class=\"chart-title\">Severity trend</h3>\n");
        html.append("<div class=\"chart\" id=\"chart-severity\"></div>\n");
        html.append("</div>\n</details>\n");
    }

    /**
     * Embeds the history snapshots as JSON so the inlined script can draw the
     * trend charts from them without any network access.
     */
    private void appendHistoryData(StringBuilder html, List<Snapshot> history) {
        html.append("<script type=\"application/json\" id=\"findings-history\">")
                .append(SnapshotJson.write(history).replace("</", "<\\/"))
                .append("</script>\n");
    }

    /**
     * Renders the per-tool findings sections. Each section is a collapsible
     * {@code <details>} element: the header (tool name and count) only reveals
     * the findings table when clicked. Every table is paginated client-side
     * with selectable page sizes 10 (default) / 50 / 100 / all. Each column
     * header offers sorting (click to toggle ascending/descending) and a
     * dedicated filter input; the table can be exported as CSV, JSON or XML.
     */
    private void appendToolSections(StringBuilder html, List<ToolFindings> toolFindings) {
        for (ToolFindings toolFindings1 : toolFindings) {
            Tool tool = toolFindings1.getTool();
            html.append("<details class=\"tool\" id=\"tool-").append(tool.name().toLowerCase()).append("\">\n");
            html.append("<summary><span class=\"chevron\">&#9656;</span>")
                    .append(escapeHtml(tool.getDisplayName()));
            html.append(" <span class=\"count-badge\">").append(toolFindings1.getTotal()).append("</span></summary>\n");
            html.append("<div class=\"tool-body\">\n");

            if (toolFindings1.isEmpty()) {
                html.append("<p class=\"empty\">No findings reported by ").append(escapeHtml(tool.getDisplayName()))
                        .append(".</p>\n");
                html.append("</div>\n</details>\n");
                continue;
            }

            appendExportBar(html);
            html.append("<div class=\"table-wrap\">\n<table>\n");
            html.append("<thead>\n<tr>");
            for (String column : TABLE_COLUMNS) {
                html.append("<th><button class=\"sort-btn\" type=\"button\" title=\"Sort by ")
                        .append(column).append("\">").append(column)
                        .append("<span class=\"sort-ind\"></span></button></th>");
            }
            html.append("</tr>\n<tr class=\"col-filters\">");
            for (int column = 0; column < TABLE_COLUMNS.length; column++) {
                html.append("<th><input class=\"col-filter\" type=\"search\" data-col=\"").append(column)
                        .append("\" placeholder=\"Filter\" aria-label=\"Filter by ").append(TABLE_COLUMNS[column])
                        .append("\"></th>");
            }
            html.append("</tr>\n</thead>\n<tbody>\n");

            List<Finding> sorted = toolFindings1.getFindings().stream()
                    .sorted(Comparator.comparingInt((Finding f) -> severityRank(f.getSeverity()))
                            .thenComparing(f -> nullSafe(f.getModule()))
                            .thenComparing(f -> nullSafe(f.getFile()))
                            .thenComparingInt(Finding::getLine))
                    .toList();

            for (Finding finding : sorted) {
                appendFindingRow(html, finding);
            }
            html.append("</tbody>\n</table>\n</div>\n");
            appendPager(html);
            html.append("</div>\n</details>\n");
        }
    }

    /**
     * Renders the pager controls below a findings table: the page size
     * selector (10/50/100/all, 10 preselected), the visible range info and
     * the previous/next buttons. Behaviour lives in the inlined script.
     */
    private void appendPager(StringBuilder html) {
        html.append("<div class=\"pager\">\n");
        html.append("<label class=\"muted\">Per page ");
        html.append("<select class=\"page-size\" aria-label=\"Findings per page\">");
        html.append("<option value=\"10\" selected>10</option>");
        html.append("<option value=\"50\">50</option>");
        html.append("<option value=\"100\">100</option>");
        html.append("<option value=\"all\">All</option>");
        html.append("</select></label>\n");
        html.append("<span class=\"pager-info\" role=\"status\"></span>\n");
        html.append("<span class=\"pager-nav\">");
        html.append("<button class=\"chip page-prev\" type=\"button\">&#8249; Prev</button>");
        html.append("<button class=\"chip page-next\" type=\"button\">Next &#8250;</button>");
        html.append("</span>\n");
        html.append("</div>\n");
    }

    /**
     * Renders the export bar above a findings table: buttons to download the
     * currently filtered (and sorted) rows as CSV, JSON or XML. The actual
     * conversion and download live in the inlined script.
     */
    private void appendExportBar(StringBuilder html) {
        html.append("<div class=\"export\">\n");
        html.append("<span class=\"muted\">Export filtered findings:</span>\n");
        html.append("<button class=\"chip export-csv\" type=\"button\">CSV</button>\n");
        html.append("<button class=\"chip export-json\" type=\"button\">JSON</button>\n");
        html.append("<button class=\"chip export-xml\" type=\"button\">XML</button>\n");
        html.append("</div>\n");
    }

    private void appendFindingRow(StringBuilder html, Finding finding) {
        String severityClass = cssSeverity(finding.getSeverity());
        html.append("<tr data-severity=\"").append(finding.getSeverity().name().toLowerCase()).append("\">");
        html.append("<td><span class=\"badge ").append(severityClass).append("\">")
                .append(escapeHtml(finding.getSeverity().getDisplayName())).append("</span></td>");
        html.append("<td>").append(escapeHtml(finding.getModule())).append("</td>");
        html.append("<td class=\"file\">").append(escapeHtml(displayFile(finding.getFile()))).append("</td>");
        html.append("<td class=\"line\">").append(finding.getLine() > 0 ? finding.getLine() : "&mdash;").append("</td>");
        html.append("<td class=\"rule\">").append(escapeHtml(nullSafe(finding.getRule(), "&mdash;"))).append("</td>");
        html.append("<td class=\"message\">").append(escapeHtml(nullSafe(finding.getMessage(), ""))).append("</td>");
        html.append("</tr>\n");
    }

    private void appendFooter(StringBuilder html) {
        html.append("<footer class=\"page-footer\">Generated by the Maven Site Collector plugin.</footer>\n");
        html.append("</div>\n");
    }

    private void appendScript(StringBuilder html) {
        html.append("<script>\n");
        html.append(SCRIPT);
        html.append(TREND_SCRIPT);
        html.append("</script>\n");
    }

    private String totalBadge(String label, String value, String cssClass) {
        return "<span class=\"total-badge " + cssClass + "\"><strong>" + escapeHtml(value) + "</strong> "
                + escapeHtml(label) + "</span>";
    }

    private static String displayFile(String file) {
        if (file == null || file.isEmpty()) {
            return "\u2014";
        }
        int slash = Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\'));
        return slash >= 0 && slash < file.length() - 1 ? file.substring(slash + 1) : file;
    }

    private static String cssSeverity(Severity severity) {
        return switch (severity) {
            case HIGH -> "sev-high";
            case MEDIUM -> "sev-medium";
            case LOW -> "sev-low";
            case INFO -> "sev-info";
            case UNKNOWN -> "sev-unknown";
        };
    }

    private static int severityRank(Severity severity) {
        return switch (severity) {
            case HIGH -> 0;
            case MEDIUM -> 1;
            case LOW -> 2;
            case INFO -> 3;
            case UNKNOWN -> 4;
        };
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private static String nullSafe(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /**
     * Escapes the five characters that are special in HTML text and attribute
     * content so that tool messages cannot break the generated markup.
     */
    static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }

    // The stylesheet and the small amount of vanilla JavaScript are kept as
    // constants so the generated page stays fully self-contained.

    private static final String STYLES = """
            :root{
              --bg:#f5f6f8;--panel:#ffffff;--text:#1f2933;--muted:#6b7280;--border:#e5e7eb;
              --accent:#2563eb;--high:#dc2626;--medium:#d97706;--low:#2563eb;--info:#0d9488;--unknown:#9ca3af;
              --shadow:0 1px 3px rgba(15,23,42,.08),0 1px 2px rgba(15,23,42,.04);--radius:12px;
            }
            @media (prefers-color-scheme:dark){
              :root{
                --bg:#0b1220;--panel:#111a2e;--text:#e2e8f0;--muted:#94a3b8;--border:#243049;
                --accent:#60a5fa;--high:#f87171;--medium:#fbbf24;--low:#60a5fa;--info:#2dd4bf;--unknown:#64748b;
                --shadow:0 1px 3px rgba(0,0,0,.5);
              }
            }
            *{box-sizing:border-box}
            body{margin:0;background:var(--bg);color:var(--text);
              font-family:system-ui,-apple-system,"Segoe UI",Roboto,Helvetica,Arial,sans-serif;line-height:1.5}
            .container{max-width:1150px;margin:0 auto;padding:32px 20px 72px}
            header.page h1{margin:0 0 4px;font-size:1.9rem;letter-spacing:-.02em}
            .subtitle{margin:0 0 16px;color:var(--muted)}
            .totals{display:flex;flex-wrap:wrap;gap:8px}
            .total-badge{display:inline-flex;align-items:baseline;gap:6px;background:var(--panel);
              border:1px solid var(--border);border-radius:999px;padding:6px 14px;box-shadow:var(--shadow);font-size:.9rem}
            .total-badge strong{font-size:1.05rem}
            .total-badge.total{border-color:var(--accent)}
            .toolbar{display:flex;flex-wrap:wrap;gap:12px;align-items:center;margin:24px 0}
            #search{flex:1;min-width:240px;padding:10px 14px;border:1px solid var(--border);border-radius:10px;
              background:var(--panel);color:var(--text);font-size:.95rem}
            #search:focus{outline:2px solid var(--accent);outline-offset:1px}
            .severity-filters{display:flex;gap:6px}
            .chip{border:1px solid var(--border);background:var(--panel);color:var(--text);border-radius:999px;
              padding:6px 14px;font-size:.85rem;cursor:pointer}
            .chip.active{background:var(--accent);border-color:var(--accent);color:#fff}
            .cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:16px;margin:8px 0 32px}
            .card{display:flex;flex-direction:column;gap:6px;background:var(--panel);border:1px solid var(--border);
              border-radius:var(--radius);padding:18px;text-decoration:none;color:var(--text);box-shadow:var(--shadow);
              transition:transform .12s ease,border-color .12s ease}
            .card:hover{transform:translateY(-2px);border-color:var(--accent)}
            .card-tool{color:var(--muted);font-size:.85rem;text-transform:uppercase;letter-spacing:.06em}
            .card-count{font-size:2rem;font-weight:700;line-height:1}
            .card-breakdown{display:flex;flex-wrap:wrap;gap:6px;margin-top:4px}
            .pill{font-size:.72rem;border-radius:999px;padding:2px 8px;color:#fff}
            .muted{color:var(--muted);font-size:.85rem}
            details.tool{background:var(--panel);border:1px solid var(--border);border-radius:var(--radius);
              padding:20px;margin:0 0 24px;box-shadow:var(--shadow)}
            details.tool>summary{list-style:none;cursor:pointer;display:flex;align-items:center;gap:10px;
              font-size:1.25rem;font-weight:600;user-select:none}
            details.tool>summary::-webkit-details-marker{display:none}
            details.tool>summary:focus-visible{outline:2px solid var(--accent);outline-offset:2px;border-radius:6px}
            details.tool>summary .chevron{color:var(--muted);font-size:.95rem;transition:transform .15s ease}
            details.tool[open]>summary .chevron{transform:rotate(90deg)}
            details.tool[open]>summary{margin-bottom:14px}
            .count-badge{background:var(--bg);border:1px solid var(--border);border-radius:999px;
              padding:2px 10px;font-size:.8rem;color:var(--muted)}
            .empty{color:var(--muted);margin:0}
            .table-wrap{overflow-x:auto}
            table{width:100%;border-collapse:collapse;font-size:.9rem}
            th,td{text-align:left;padding:9px 12px;border-bottom:1px solid var(--border);vertical-align:top}
            th{color:var(--muted);font-weight:600;text-transform:uppercase;font-size:.72rem;letter-spacing:.05em}
            tbody tr:hover{background:color-mix(in srgb,var(--accent) 6%,transparent)}
            td.file{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;white-space:nowrap}
            td.line{white-space:nowrap;color:var(--muted)}
            td.rule{white-space:nowrap}
            td.message{min-width:280px}
            .badge{display:inline-block;border-radius:999px;padding:2px 10px;font-size:.72rem;color:#fff;font-weight:600}
            .sev-high,.pill.sev-high{background:var(--high)}
            .sev-medium,.pill.sev-medium{background:var(--medium)}
            .sev-low,.pill.sev-low{background:var(--low)}
            .sev-info,.pill.sev-info{background:var(--info)}
            .sev-unknown,.pill.sev-unknown{background:var(--unknown)}
            .total-badge.sev-high strong{color:var(--high)}
            .total-badge.sev-medium strong{color:var(--medium)}
            .total-badge.sev-low strong{color:var(--low)}
            .page-footer{margin-top:40px;color:var(--muted);font-size:.85rem;text-align:center}
            tr.hidden{display:none}
            /* The trend section is a details.tool accordion: its box, summary
               header and chevron come from the details.tool rules above. */
            .scope-filters{display:flex;gap:6px;margin:4px 0 8px}
            .chart-title{margin:20px 0 4px;font-size:.8rem;color:var(--muted);text-transform:uppercase;letter-spacing:.06em}
            /* Charts stay readable on narrow screens: they keep a minimum size
               and scroll horizontally instead of shrinking axis labels down. */
            .chart{overflow-x:auto}
            .chart svg{width:100%;min-width:520px;height:auto;display:block}
            .chart-legend{display:flex;flex-wrap:wrap;gap:14px;margin-top:8px;font-size:.8rem;color:var(--muted)}
            .chart-legend .swatch{display:inline-block;width:10px;height:10px;border-radius:3px;margin-right:6px;vertical-align:-1px}
            .card-spark{display:block;height:26px;margin-top:8px}
            .pager{display:flex;flex-wrap:wrap;align-items:center;gap:12px;margin-top:14px;font-size:.85rem}
            .pager label{display:inline-flex;align-items:center;gap:6px}
            .pager select{padding:4px 8px;border:1px solid var(--border);border-radius:8px;
              background:var(--panel);color:var(--text);font-size:.85rem}
            .pager-info{color:var(--muted)}
            .pager-nav{display:flex;gap:6px;margin-left:auto}
            .chip:disabled{opacity:.45;cursor:default}
            th .sort-btn{display:inline-flex;align-items:center;gap:5px;background:none;border:none;color:inherit;
              font:inherit;text-transform:inherit;letter-spacing:inherit;cursor:pointer;padding:0}
            th .sort-btn:hover,th .sort-btn:focus-visible{color:var(--accent)}
            th .sort-btn:focus-visible{outline:2px solid var(--accent);outline-offset:2px;border-radius:4px}
            th .sort-ind{font-size:.62rem;min-width:.62rem}
            th.sorted .sort-btn{color:var(--accent)}
            tr.col-filters th{padding:2px 8px 10px}
            tr.col-filters input{width:100%;min-width:64px;padding:4px 8px;border:1px solid var(--border);
              border-radius:8px;background:var(--bg);color:var(--text);font-size:.78rem;text-transform:none;
              letter-spacing:normal}
            tr.col-filters input:focus{outline:2px solid var(--accent)}
            .export{display:flex;flex-wrap:wrap;align-items:center;gap:6px;margin:0 0 12px}
            /* Responsive layout for small screens (phones): tighter spacing,
               stacked cards, wrapping controls, and table cells that wrap
               instead of forcing a wide layout. */
            @media (max-width:700px){
              .container{padding:20px 12px 56px}
              header.page h1{font-size:1.45rem}
              .toolbar{gap:8px;margin:16px 0}
              #search{flex:1 1 100%;min-width:0}
              .severity-filters{flex-wrap:wrap}
              .cards{grid-template-columns:1fr;gap:12px;margin:8px 0 24px}
              details.tool{padding:14px}
              details.tool>summary{font-size:1.05rem;flex-wrap:wrap}
              .scope-filters{flex-wrap:wrap}
              th,td{padding:7px 8px}
              td.file,td.rule{white-space:normal;word-break:break-word}
              td.message{min-width:0}
              tr.col-filters input{min-width:56px;padding:4px 6px}
              .pager{gap:8px}
              .pager-nav{margin-left:0;width:100%;justify-content:space-between}
              .export{gap:4px}
            }
            """;

    private static final String SCRIPT = """
            (function(){
              var search=document.getElementById('search');
              var chips=Array.prototype.slice.call(document.querySelectorAll('.severity-filters .chip'));
              var activeSeverity='all';

              var SEVRANK={high:0,medium:1,low:2,info:3,unknown:4};
              var EXPORT_KEYS=['severity','module','file','line','rule','message'];

              // One pager per findings table: keeps its own page size (10 by
              // default, 'all' disables paging) and current page, applies the
              // per-column filters and sorting, and renders only the visible
              // slice of the rows matching the global filters.
              function makePager(section){
                var rows=Array.prototype.slice.call(section.querySelectorAll('tbody tr'));
                var info=section.querySelector('.pager-info');
                var prev=section.querySelector('.page-prev');
                var next=section.querySelector('.page-next');
                var sizeSelect=section.querySelector('.page-size');
                // Sections without findings carry no pager controls; return a
                // no-op pager instead of dereferencing null, so one empty tool
                // section cannot break the paging of all the others.
                if(!rows.length||!info||!prev||!next||!sizeSelect){
                  return {section:section,rows:rows,render:function(){return 0;},
                    reset:function(){},accepts:function(){return false;}};
                }
                var state={pageSize:10,page:1};
                var tbody=section.querySelector('tbody');

                // ----- per-column filters -------------------------------------
                var colInputs=Array.prototype.slice.call(section.querySelectorAll('.col-filter'));
                function passColumnFilters(row){
                  for(var i=0;i<colInputs.length;i++){
                    var value=colInputs[i].value.trim().toLowerCase();
                    if(!value)continue;
                    var col=parseInt(colInputs[i].getAttribute('data-col'),10);
                    var cell=row.cells[col];
                    if(!cell||cell.textContent.trim().toLowerCase().indexOf(value)===-1)return false;
                  }
                  return true;
                }
                colInputs.forEach(function(input){
                  input.addEventListener('input',function(){state.page=1;apply(true);});
                });

                // ----- per-column sorting -------------------------------------
                var sortBtns=Array.prototype.slice.call(section.querySelectorAll('th .sort-btn'));
                var sortCol=-1,sortDir=1;
                function cellText(row,col){
                  var cell=row.cells[col];
                  return cell?cell.textContent.trim():'';
                }
                function sevRank(row){
                  var rank=SEVRANK[row.getAttribute('data-severity')];
                  return rank===undefined?9:rank;
                }
                function comparator(col){
                  return function(a,b){
                    var cmp;
                    if(col===0){
                      // Severity sorts by rank, not alphabetically.
                      cmp=sevRank(a)-sevRank(b);
                    }else if(col===3){
                      cmp=(parseFloat(cellText(a,col))||0)-(parseFloat(cellText(b,col))||0);
                    }else{
                      cmp=cellText(a,col).toLowerCase().localeCompare(cellText(b,col).toLowerCase());
                    }
                    return cmp*sortDir;
                  };
                }
                function sortBy(col){
                  if(sortCol===col){sortDir=-sortDir;}else{sortCol=col;sortDir=1;}
                  sortBtns.forEach(function(btn,i){
                    btn.parentNode.classList.toggle('sorted',i===col);
                    var ind=btn.querySelector('.sort-ind');
                    if(ind)ind.textContent=i===col?(sortDir===1?'\\u25b2':'\\u25bc'):'';
                  });
                  rows.sort(comparator(col));
                  rows.forEach(function(row){tbody.appendChild(row);});
                  state.page=1;
                  apply();
                }
                sortBtns.forEach(function(btn,col){
                  btn.addEventListener('click',function(){sortBy(col);});
                });

                // ----- export (CSV / JSON / XML) -------------------------------
                // Exports the rows matching the current filters (global search,
                // severity chips and the per-column inputs) in the current
                // sort order — across all pages, not just the visible one.
                function exportRows(){
                  var query=(search.value||'').trim().toLowerCase();
                  return rows.filter(function(row){return accepts(row,query,activeSeverity);})
                    .map(function(row){
                      var obj={};
                      EXPORT_KEYS.forEach(function(key,i){obj[key]=cellText(row,i);});
                      if(obj.line==='\\u2014')obj.line='';
                      return obj;
                    });
                }
                function download(name,mime,content){
                  var blob=new Blob([content],{type:mime});
                  var url=URL.createObjectURL(blob);
                  var anchor=document.createElement('a');
                  anchor.href=url;anchor.download=name;
                  document.body.appendChild(anchor);anchor.click();
                  document.body.removeChild(anchor);
                  setTimeout(function(){URL.revokeObjectURL(url);},1000);
                }
                // NOTE: a literal double quote must never appear in this text
                // block an odd number of times — the plugin descriptor source
                // scanner (QDox) fails to parse such text blocks. The quote is
                // therefore written as a hex escape (DQ) instead.
                var DQ='\\x22';
                function csvEscape(value){
                  var s=String(value);
                  return /[\\x22,\\n\\r]/.test(s)?DQ+s.split(DQ).join(DQ+DQ)+DQ:s;
                }
                function xmlEscape(value){
                  return String(value).split('&').join('&amp;').split('<').join('&lt;')
                    .split('>').join('&gt;').split(DQ).join('&quot;').split(String.fromCharCode(39))
                    .join('&apos;');
                }
                var fileBase=(section.id||'findings').replace(/^tool-/,'');
                var toolName=fileBase.toUpperCase();
                var csvBtn=section.querySelector('.export-csv');
                var jsonBtn=section.querySelector('.export-json');
                var xmlBtn=section.querySelector('.export-xml');
                if(csvBtn)csvBtn.addEventListener('click',function(){
                  var lines=[EXPORT_KEYS.join(',')];
                  exportRows().forEach(function(obj){
                    lines.push(EXPORT_KEYS.map(function(key){return csvEscape(obj[key]);}).join(','));
                  });
                  // BOM so Excel detects UTF-8.
                  download(fileBase+'-findings.csv','text/csv;charset=utf-8','\\ufeff'+lines.join('\\r\\n')+'\\r\\n');
                });
                if(jsonBtn)jsonBtn.addEventListener('click',function(){
                  var data=exportRows();
                  download(fileBase+'-findings.json','application/json',
                    '[\\n'+data.map(function(obj){return '  '+JSON.stringify(obj);}).join(',\\n')+'\\n]\\n');
                });
                if(xmlBtn)xmlBtn.addEventListener('click',function(){
                  // Attributes are built with DQ (the hex escape) — see the note above.
                  var xml='<?xml version='+DQ+'1.0'+DQ+' encoding='+DQ+'UTF-8'+DQ+'?>\\n'
                    +'<findings tool='+DQ+toolName+DQ+'>\\n';
                  exportRows().forEach(function(obj){
                    xml+='  <finding severity='+DQ+xmlEscape(obj.severity)+DQ
                      +' module='+DQ+xmlEscape(obj.module)+DQ
                      +' file='+DQ+xmlEscape(obj.file)+DQ
                      +' line='+DQ+xmlEscape(obj.line)+DQ
                      +' rule='+DQ+xmlEscape(obj.rule)+DQ
                      +' message='+DQ+xmlEscape(obj.message)+DQ+'/>'
                      +'\\n';
                  });
                  download(fileBase+'-findings.xml','application/xml',xml+'</findings>\\n');
                });

                function render(matched){
                  var total=matched.length;
                  rows.forEach(function(row){row.classList.add('hidden');});
                  if(!total){
                    info.textContent='No matching findings.';
                    prev.disabled=true;next.disabled=true;
                    return 0;
                  }
                  var size=state.pageSize==='all'?total:state.pageSize;
                  var pages=Math.max(1,Math.ceil(total/size));
                  if(state.page>pages)state.page=pages;
                  var start=(state.page-1)*size;
                  var end=Math.min(start+size,total);
                  matched.forEach(function(row,i){
                    row.classList.toggle('hidden',i<start||i>=end);
                  });
                  info.textContent='Showing '+(start+1)+'\\u2013'+end+' of '+total
                    +' finding'+(total===1?'':'s');
                  prev.disabled=state.page<=1;
                  next.disabled=state.page>=pages;
                  return total;
                }
                sizeSelect.addEventListener('change',function(){
                  state.pageSize=sizeSelect.value==='all'?'all':parseInt(sizeSelect.value,10);
                  state.page=1;
                  apply();
                });
                prev.addEventListener('click',function(){if(state.page>1){state.page--;apply();}});
                next.addEventListener('click',function(){state.page++;apply();});
                function accepts(row,query,severity){
                  var matchesSeverity=severity==='all'||row.getAttribute('data-severity')===severity;
                  var matchesQuery=!query||row.textContent.toLowerCase().indexOf(query)!==-1;
                  return matchesSeverity&&matchesQuery&&passColumnFilters(row);
                }
                return {section:section,rows:rows,render:render,accepts:accepts,
                  reset:function(){state.page=1;}};
              }

              var pagers=Array.prototype.slice.call(document.querySelectorAll('details.tool'))
                .map(makePager).filter(function(p){return p.rows.length>0;});

              // Renders the current filter/page state. When open is true (any
              // user-driven filter change) matching sections expand so the
              // matches are visible; on the initial load nothing expands.
              function apply(open){
                var query=(search.value||'').trim().toLowerCase();
                pagers.forEach(function(pager){
                  var matched=pager.rows.filter(function(row){
                    return pager.accepts(row,query,activeSeverity);
                  });
                  var visible=pager.render(matched);
                  if(open&&visible>0)pager.section.open=true;
                });
              }

              search.addEventListener('input',function(){
                pagers.forEach(function(p){p.reset();});
                apply(true);
              });
              chips.forEach(function(chip){
                chip.addEventListener('click',function(){
                  chips.forEach(function(c){c.classList.remove('active');});
                  chip.classList.add('active');
                  activeSeverity=chip.getAttribute('data-severity');
                  pagers.forEach(function(p){p.reset();});
                  apply(true);
                });
              });

              // Card anchor links (#tool-<name>) open the matching section.
              function openFromHash(){
                if(!location.hash)return;
                var target;
                try{target=document.getElementById(decodeURIComponent(location.hash.slice(1)));}
                catch(e){return;}
                if(target&&target.tagName==='DETAILS')target.open=true;
              }
              window.addEventListener('hashchange',openFromHash);
              openFromHash();

              // Apply the default paging (10 rows per table) on load, without
              // expanding any section.
              apply(false);
            })();
            """;

    // Draws the trend charts from the embedded history JSON with hand-rolled
    // inline SVG — no chart library, keeping the page fully self-contained.
    private static final String TREND_SCRIPT = """
            (function(){
              var dataEl=document.getElementById('findings-history');
              if(!dataEl)return;
              var history=[];
              try{history=JSON.parse(dataEl.textContent||'[]');}catch(e){history=[];}
              var scope='all';
              var TOOLS=['PMD','SPOTBUGS','CHECKSTYLE','ERROR_PRONE','SUREFIRE','CPD','JAPICMP','RAT'];
              var LABELS={PMD:'PMD',SPOTBUGS:'SpotBugs',CHECKSTYLE:'Checkstyle','ERROR_PRONE':'Error Prone',SUREFIRE:'Surefire',CPD:'CPD',JAPICMP:'japicmp',RAT:'RAT'};
              var COLORS=['#2563eb','#dc2626','#0d9488','#d97706','#7c3aed','#db2777','#65a30d','#0891b2'];
              function toolTotal(s,tool){return s.tools&&s.tools[tool]?s.tools[tool].total:0;}
              function filtered(){return history.filter(function(s){return scope==='all'||s.release;});}
              function esc(t){return String(t).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');}
              function niceMax(v){if(v<=10)return 10;var exp=Math.pow(10,Math.floor(Math.log10(v)));return Math.ceil(v/exp)*exp;}
              function shortDate(ts){return (ts||'').slice(0,10);}
              function fullDate(ts){return (ts||'').replace('T',' ').slice(0,16)+' UTC';}

              function drawChart(containerId,snapshots,series){
                var container=document.getElementById(containerId);
                if(!container)return;
                container.innerHTML='';
                if(!snapshots.length){
                  var empty=document.createElement('div');empty.className='muted';
                  empty.textContent='No snapshots match this selection.';
                  container.appendChild(empty);return;
                }
                var W=720,H=250,L=46,R=12,T=12,B=32;
                var max=1;
                series.forEach(function(s){s.values.forEach(function(v){if(v>max)max=v;});});
                max=niceMax(max);
                var plotW=W-L-R,plotH=H-T-B,n=snapshots.length;
                function X(i){return n===1?L+plotW/2:L+plotW*i/(n-1);}
                function Y(v){return T+plotH-(plotH*v/max);}
                var svg='<svg viewBox="0 0 '+W+' '+H+'" role="img" aria-label="trend chart">';
                for(var t=0;t<=4;t++){
                  var val=max*t/4,yy=Y(val);
                  svg+='<line x1="'+L+'" y1="'+yy+'" x2="'+(W-R)+'" y2="'+yy+'" stroke="currentColor" stroke-opacity="0.12"/>';
                  svg+='<text x="'+(L-6)+'" y="'+(yy+4)+'" text-anchor="end" font-size="10" fill="currentColor" opacity="0.65">'+val+'</text>';
                }
                var step=Math.max(1,Math.ceil(n/6));
                for(var i=0;i<n;i+=step){
                  svg+='<text x="'+X(i)+'" y="'+(H-10)+'" text-anchor="middle" font-size="10" fill="currentColor" opacity="0.65">'+shortDate(snapshots[i].timestamp)+'</text>';
                }
                var legend='';
                series.forEach(function(s){
                  var pts=s.values.map(function(v,i){return X(i)+','+Y(v);}).join(' ');
                  svg+='<polyline points="'+pts+'" fill="none" stroke="'+s.color+'" stroke-width="2" stroke-linejoin="round"/>';
                  s.values.forEach(function(v,i){
                    svg+='<circle cx="'+X(i)+'" cy="'+Y(v)+'" r="3" fill="'+s.color+'"><title>'+esc(s.label+' \u00b7 '+fullDate(snapshots[i].timestamp)+' \u00b7 '+v)+'</title></circle>';
                  });
                  legend+='<span><span class="swatch" style="background:'+s.color+'"></span>'+esc(s.label)+'</span>';
                });
                svg+='</svg>';
                container.innerHTML=svg+'<div class="chart-legend">'+legend+'</div>';
              }

              function drawSparks(snapshots){
                var sparks=document.querySelectorAll('.card-spark');
                Array.prototype.forEach.call(sparks,function(el){
                  var tool=el.getAttribute('data-spark');
                  el.innerHTML='';
                  if(snapshots.length<2)return;
                  var vals=snapshots.map(function(s){return toolTotal(s,tool);});
                  var W=150,H=26,max=Math.max(1,Math.max.apply(null,vals));
                  var pts=vals.map(function(v,i){
                    return (W*i/(vals.length-1)).toFixed(1)+','+(H-3-(H-6)*v/max).toFixed(1);
                  }).join(' ');
                  var color=COLORS[TOOLS.indexOf(tool)%COLORS.length];
                  el.innerHTML='<svg width="'+W+'" height="'+H+'" viewBox="0 0 '+W+' '+H+'" aria-hidden="true"><polyline points="'+pts+'" fill="none" stroke="'+color+'" stroke-width="1.5"/></svg>';
                });
              }

              function severityTotals(snapshots,severity){
                return snapshots.map(function(s){
                  var sum=0;
                  TOOLS.forEach(function(tool){
                    var t=s.tools&&s.tools[tool];
                    if(t&&t.severities)sum+=t.severities[severity]||0;
                  });
                  return sum;
                });
              }

              function drawAll(){
                var snapshots=filtered();
                var countEl=document.getElementById('trend-snapshot-count');
                if(countEl)countEl.textContent=snapshots.length+' of '+history.length+' snapshot'+(history.length===1?'':'s');
                var noteEl=document.getElementById('trend-note');
                if(noteEl){
                  noteEl.hidden=snapshots.length>=2;
                  noteEl.textContent='At least two snapshots are needed to show a trend.';
                }
                var toolSeries=[];
                TOOLS.forEach(function(tool,idx){
                  var values=snapshots.map(function(s){return toolTotal(s,tool);});
                  if(values.some(function(v){return v>0;})){
                    toolSeries.push({label:LABELS[tool],color:COLORS[idx%COLORS.length],values:values});
                  }
                });
                drawChart('chart-tools',snapshots,toolSeries);
                var sevSeries=[];
                [['HIGH','High','#dc2626'],['MEDIUM','Medium','#d97706'],['LOW','Low','#2563eb'],['INFO','Info','#0d9488']]
                  .forEach(function(def){
                    var values=severityTotals(snapshots,def[0]);
                    if(values.some(function(v){return v>0;})){
                      sevSeries.push({label:def[1],color:def[2],values:values});
                    }
                  });
                drawChart('chart-severity',snapshots,sevSeries);
                drawSparks(snapshots);
              }

              var scopeButtons=document.querySelectorAll('[data-scope]');
              Array.prototype.forEach.call(scopeButtons,function(btn){
                btn.addEventListener('click',function(){
                  Array.prototype.forEach.call(scopeButtons,function(b){b.classList.remove('active');});
                  btn.classList.add('active');
                  scope=btn.getAttribute('data-scope');
                  drawAll();
                });
              });
              if(history.length)drawAll();
            })();
            """;
}