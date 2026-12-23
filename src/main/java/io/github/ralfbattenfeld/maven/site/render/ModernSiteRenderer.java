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
import io.github.ralfbattenfeld.maven.site.model.MenuLink;
import io.github.ralfbattenfeld.maven.site.model.ProjectDetails;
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
        return render(outputDirectory, outputName, title, toolFindings, history, null);
    }

    /**
     * Renders the given findings including the root POM details (modules, team,
     * licenses, SCM, issue management, CI management, mailing lists and
     * distribution management) as an additional menu section; {@code details}
     * may be {@code null} to omit those views.
     */
    public File render(File outputDirectory, String outputName, String title, List<ToolFindings> toolFindings,
            List<Snapshot> history, ProjectDetails details) throws IOException {
        return render(outputDirectory, outputName, title, toolFindings, history, details, null);
    }

    /**
     * Renders the given findings with optional page customizations: the short
     * description under the title, the project version shown statically in the
     * header, and user-defined sidebar menu links; {@code options} may be
     * {@code null} to keep the default look.
     */
    public File render(File outputDirectory, String outputName, String title, List<ToolFindings> toolFindings,
            List<Snapshot> history, ProjectDetails details, PageOptions options) throws IOException {
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw new IOException("Could not create output directory " + outputDirectory);
        }
        File target = new File(outputDirectory, outputName + ".html");
        String html = buildHtml(title, toolFindings, history, details, options);
        try (Writer writer = Files.newBufferedWriter(target.toPath(), StandardCharsets.UTF_8)) {
            writer.write(html);
        }
        return target;
    }

    private String buildHtml(String title, List<ToolFindings> toolFindings, List<Snapshot> history,
            ProjectDetails details, PageOptions options) {
        int total = toolFindings.stream().mapToInt(ToolFindings::getTotal).sum();
        Map<Severity, Integer> overall = new java.util.EnumMap<>(Severity.class);
        for (ToolFindings toolFindings1 : toolFindings) {
            toolFindings1.countBySeverity().forEach((severity, count) -> overall.merge(severity, count, Integer::sum));
        }

        String description = options == null ? null : trimToNull(options.description());
        String version = options == null ? null : trimToNull(options.version());
        List<MenuLink> menuLinks = options == null || options.menuLinks() == null
                ? List.of() : options.menuLinks();

        StringBuilder html = new StringBuilder(16 * 1024);
        appendDoctypeAndHead(html, title);
        appendThemeBootScript(html);
        appendStyles(html);
        html.append("<body>\n<div class=\"shell\">\n");
        appendHeader(html, title, description, version, total, overall);
        appendSidebarNav(html, toolFindings, details, menuLinks);
        html.append("<main class=\"main\">\n");
        appendOverviewView(html, toolFindings);
        appendTrendView(html, history);
        appendProjectDetailsViews(html, details);
        appendToolViews(html, toolFindings);
        html.append("</main>\n");
        appendFooter(html);
        appendHistoryData(html, history);
        appendScript(html);
        html.append("</div>\n</body></html>");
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

    /**
     * Renders the page header: the title with the project version shown
     * statically as a badge, the short description (or the default subtitle),
     * the generation time and the severity total badges, followed by the global
     * toolbar (the free-text search, the severity filter chips and the
     * appearance selector) that filters whichever view the main part currently
     * shows.
     */
    private void appendHeader(StringBuilder html, String title, String description, String version, int total,
            Map<Severity, Integer> overall) {
        html.append("<header class=\"page\">\n");
        html.append("<h1>").append(escapeHtml(title));
        if (version != null) {
            html.append(" <span class=\"version-badge\" title=\"Project version\">v")
                    .append(escapeHtml(version)).append("</span>");
        }
        html.append("</h1>\n");
        html.append("<p class=\"subtitle\">")
                .append(escapeHtml(description == null
                        ? "Static analysis findings across all reactor modules" : description))
                .append(" &middot; generated ").append(LocalDateTime.now().format(TIMESTAMP_FORMAT)).append("</p>\n");
        html.append("<div class=\"totals\">");
        html.append(totalBadge("Total", String.valueOf(total), "total"));
        for (Severity severity : Severity.values()) {
            Integer count = overall.get(severity);
            if (count != null && count > 0) {
                html.append(totalBadge(severity.getDisplayName(), String.valueOf(count), cssSeverity(severity)));
            }
        }
        html.append("</div>\n");
        appendToolbar(html);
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
        html.append("<label class=\"theme-picker muted\">Appearance ");
        html.append("<select id=\"theme-select\" aria-label=\"Appearance flavor\">");
        html.append("<option value=\"light\">Light</option>");
        html.append("<option value=\"dark\">Dark</option>");
        html.append("<option value=\"darcula-dark\">Darcula dark</option>");
        html.append("<option value=\"darcula-light\">Darcula light</option>");
        html.append("</select></label>\n");
        html.append("</div>\n");
    }

    /**
     * Renders the left sidebar menu: an entry for the Overview view, one for
     * the trend view and collapsible groups for the project details and the
     * tools. Each entry is a real anchor, so deep links and browser history
     * keep working; the inlined router shows the matching view in the main
     * part. The groups start collapsed and only expand when their header is
     * clicked — the router re-opens the group of the active view, so deep
     * links and search jumps always reveal the selected entry.
     */
    private void appendSidebarNav(StringBuilder html, List<ToolFindings> toolFindings, ProjectDetails details,
            List<MenuLink> menuLinks) {
        html.append("<nav class=\"side-nav\" aria-label=\"Report sections\">\n<ul>\n");
        int[] groupCounter = {0};
        renderLinkGroups(html, menuLinks, "start", groupCounter);
        html.append("<li><a href=\"#view-overview\" data-view=\"view-overview\" class=\"active\"")
                .append(" aria-current=\"page\">Overview</a></li>\n");
        html.append("<li><a href=\"#view-trends\" data-view=\"view-trends\">Findings trend</a></li>\n");
        if (details != null) {
            html.append("<li class=\"nav-group collapsed\" id=\"nav-group-details\">\n");
            html.append("<button type=\"button\" class=\"nav-toggle\" aria-expanded=\"false\"")
                    .append(" aria-controls=\"nav-details-list\">Project details")
                    .append(" <span class=\"chev\" aria-hidden=\"true\">&#9662;</span></button>\n");
            html.append("<ul class=\"nav-group-list\" id=\"nav-details-list\">\n");
            for (Map.Entry<String, String> entry : DETAIL_VIEWS.entrySet()) {
                html.append("<li><a href=\"#").append(entry.getKey())
                        .append("\" data-view=\"").append(entry.getKey()).append("\">")
                        .append(entry.getValue()).append("</a></li>\n");
            }
            html.append("</ul>\n</li>\n");
        }
        renderLinkGroups(html, menuLinks, "end", groupCounter);
        html.append("<li class=\"nav-group collapsed\" id=\"nav-group-tools\">\n");
        html.append("<button type=\"button\" class=\"nav-toggle\" aria-expanded=\"false\"")
                .append(" aria-controls=\"nav-tools-list\">Tools")
                .append(" <span class=\"chev\" aria-hidden=\"true\">&#9662;</span></button>\n");
        html.append("<ul class=\"nav-group-list\" id=\"nav-tools-list\">\n");
        for (ToolFindings toolFindings1 : toolFindings) {
            Tool tool = toolFindings1.getTool();
            String viewId = "view-tool-" + tool.name().toLowerCase();
            html.append("<li><a href=\"#").append(viewId).append("\" data-view=\"").append(viewId)
                    .append("\">").append(escapeHtml(tool.getDisplayName()))
                    .append(" <span class=\"count-badge\">").append(toolFindings1.getTotal()).append("</span></a></li>\n");
        }
        html.append("</ul>\n</li>\n");
        html.append("</ul>\n</nav>\n");
    }

    /**
     * Renders the user-defined menu links of one position ("start" or "end")
     * as collapsible groups: links sharing a {@code group} (default "Links")
     * are rendered together, in the order of their first occurrence. Links
     * without an http(s) URL or without a label are skipped defensively — the
     * collector already validates and warns about them.
     */
    private void renderLinkGroups(StringBuilder html, List<MenuLink> menuLinks, String position, int[] groupCounter) {
        Map<String, List<MenuLink>> groups = new java.util.LinkedHashMap<>();
        for (MenuLink link : menuLinks) {
            if (link == null || !isRenderableMenuLink(link)) {
                continue;
            }
            boolean atStart = "start".equalsIgnoreCase(nullSafe(link.getPosition()).trim());
            if (!position.equals(atStart ? "start" : "end")) {
                continue;
            }
            String group = nullSafe(link.getGroup()).trim();
            groups.computeIfAbsent(group.isEmpty() ? "Links" : group, key -> new java.util.ArrayList<>()).add(link);
        }
        for (Map.Entry<String, List<MenuLink>> group : groups.entrySet()) {
            String groupId = "nav-group-links-" + groupCounter[0]++;
            html.append("<li class=\"nav-group collapsed\" id=\"").append(groupId).append("\">\n");
            html.append("<button type=\"button\" class=\"nav-toggle\" aria-expanded=\"false\"")
                    .append(" aria-controls=\"").append(groupId).append("-list\">")
                    .append(escapeHtml(group.getKey()))
                    .append(" <span class=\"chev\" aria-hidden=\"true\">&#9662;</span></button>\n");
            html.append("<ul class=\"nav-group-list\" id=\"").append(groupId).append("-list\">\n");
            for (MenuLink link : group.getValue()) {
                appendMenuLink(html, link);
            }
            html.append("</ul>\n</li>\n");
        }
    }

    private static boolean isRenderableMenuLink(MenuLink link) {
        String url = nullSafe(link.getUrl()).trim();
        return !nullSafe(link.getLabel()).trim().isEmpty()
                && (url.startsWith("http://") || url.startsWith("https://"));
    }

    /**
     * Renders one menu link as an external link opening in a new tab; the
     * label and the optional icon are HTML-escaped.
     */
    private void appendMenuLink(StringBuilder html, MenuLink link) {
        html.append("<li><a href=\"").append(escapeHtml(nullSafe(link.getUrl()).trim()))
                .append("\" target=\"_blank\" rel=\"noopener\">");
        String icon = nullSafe(link.getIcon()).trim();
        if (!icon.isEmpty()) {
            html.append("<span class=\"nav-icon\">").append(escapeHtml(icon)).append("</span>");
        }
        html.append(escapeHtml(nullSafe(link.getLabel()).trim()));
        html.append("<span class=\"ext\" aria-hidden=\"true\">&#8599;</span></a></li>\n");
    }

    /**
     * The "Project details" menu: the view id and label of every root-POM
     * detail view, in menu order.
     */
    private static final Map<String, String> DETAIL_VIEWS = new java.util.LinkedHashMap<>(Map.ofEntries(
            Map.entry("view-modules", "Modules"),
            Map.entry("view-team", "Team"),
            Map.entry("view-licenses", "Licenses"),
            Map.entry("view-scm", "SCM"),
            Map.entry("view-issues", "Issue management"),
            Map.entry("view-ci", "CI management"),
            Map.entry("view-mailing-lists", "Mailing lists"),
            Map.entry("view-distribution", "Distribution management")));

    /**
     * Renders the Overview view: one summary card per tool (with severity
     * breakdown and sparkline slot). Card clicks route to the tool's view.
     */
    private void appendOverviewView(StringBuilder html, List<ToolFindings> toolFindings) {
        html.append("<section class=\"view active\" id=\"view-overview\">\n");
        html.append("<h2 class=\"view-title\">Overview</h2>\n");
        html.append("<div class=\"cards\">\n");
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
        html.append("</div>\n");
        html.append("</section>\n");
    }

    /**
     * Renders the trend view: the scope selector (all snapshots vs. release
     * builds only), the two chart containers filled by the inlined script, and
     * a hint while the history is still too short for a trend.
     */
    private void appendTrendView(StringBuilder html, List<Snapshot> history) {
        html.append("<section class=\"view\" id=\"view-trends\">\n");
        html.append("<h2 class=\"view-title\">Findings trend")
                .append(" <span class=\"count-badge\" id=\"trend-snapshot-count\">")
                .append(history.size()).append(history.size() == 1 ? " snapshot" : " snapshots")
                .append("</span></h2>\n");
        if (history.isEmpty()) {
            html.append("<p class=\"empty\">No history yet — this page records the first snapshot in the")
                    .append(" project's findings history file. Trend charts appear from the next build on.</p>\n");
            html.append("</section>\n");
            return;
        }
        html.append("<div class=\"scope-filters\" role=\"group\" aria-label=\"Select which snapshots to chart\">");
        html.append("<button class=\"chip active\" data-scope=\"all\">All builds</button>");
        html.append("<button class=\"chip\" data-scope=\"releases\">Releases &amp; tags</button>");
        html.append("</div>\n");
        html.append("<p class=\"muted\" id=\"trend-note\" hidden></p>\n");
        html.append("<h3 class=\"chart-title\">Findings per tool</h3>\n");
        html.append("<div class=\"chart\" id=\"chart-tools\"></div>\n");
        html.append("<h3 class=\"chart-title\">Severity trend</h3>\n");
        html.append("<div class=\"chart\" id=\"chart-severity\"></div>\n");
        html.append("</section>\n");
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

    // ----- project details views (root POM) --------------------------------
    // One menu-driven view per root-POM section; sections the root POM does
    // not define render an empty hint instead of being hidden, so the menu is
    // stable across projects.

    private void appendProjectDetailsViews(StringBuilder html, ProjectDetails details) {
        if (details == null) {
            return;
        }
        appendModulesView(html, details);
        appendTeamView(html, details);
        appendLicensesView(html, details);
        appendScmView(html, details);
        appendSingleValueView(html, "view-issues", "Issue management", details.issueManagement() == null ? null
                : details.issueManagement().system(),
                details.issueManagement() == null ? null : details.issueManagement().url(), "Tracker");
        appendSingleValueView(html, "view-ci", "CI management", details.ciManagement() == null ? null
                : details.ciManagement().system(),
                details.ciManagement() == null ? null : details.ciManagement().url(), "CI system");
        appendMailingListsView(html, details);
        appendDistributionManagementView(html, details);
    }

    private void appendModulesView(StringBuilder html, ProjectDetails details) {
        html.append("<section class=\"view\" id=\"view-modules\">\n");
        html.append("<h2 class=\"view-title\">Modules");
        if (!details.modules().isEmpty()) {
            html.append(" <span class=\"count-badge\">").append(details.modules().size()).append("</span>");
        }
        html.append("</h2>\n<div class=\"panel\">\n");
        if (details.modules().isEmpty()) {
            appendEmptyDetail(html);
        } else {
            html.append("<p class=\"muted\">Sub-modules declared in the root POM.</p>\n");
            html.append("<ul class=\"module-list\">\n");
            for (String module : details.modules()) {
                html.append("<li><code>").append(escapeHtml(module)).append("</code></li>\n");
            }
            html.append("</ul>\n");
        }
        html.append("</div>\n</section>\n");
    }

    private void appendTeamView(StringBuilder html, ProjectDetails details) {
        html.append("<section class=\"view\" id=\"view-team\">\n");
        html.append("<h2 class=\"view-title\">Team</h2>\n");
        boolean any = !details.developers().isEmpty() || !details.contributors().isEmpty();
        if (!any) {
            html.append("<div class=\"panel\">").append("\n");
            appendEmptyDetail(html);
            html.append("</div>\n</section>\n");
            return;
        }
        if (!details.developers().isEmpty()) {
            html.append("<h3 class=\"chart-title\">Developers</h3>\n");
            appendTeamTable(html, details.developers());
        }
        if (!details.contributors().isEmpty()) {
            html.append("<h3 class=\"chart-title\">Contributors</h3>\n");
            appendTeamTable(html, details.contributors());
        }
        html.append("</section>\n");
    }

    private void appendTeamTable(StringBuilder html, List<ProjectDetails.Developer> people) {
        html.append("<div class=\"panel\">\n<div class=\"table-wrap\">\n<table>\n");
        html.append("<thead><tr><th>Name</th><th>ID</th><th>Email</th><th>Organization</th><th>Roles</th>"
                + "<th>Timezone</th></tr></thead>\n<tbody>\n");
        for (ProjectDetails.Developer person : people) {
            html.append("<tr>");
            html.append("<td>").append(personLinkOrDash(person.name(), person.url())).append("</td>");
            html.append("<td><code>").append(textOrDash(person.id())).append("</code></td>");
            String email = person.email();
            html.append("<td>").append(personLinkOrDash(email,
                    email == null || email.isBlank() ? null : "mailto:" + email)).append("</td>");
            html.append("<td>").append(textOrDash(person.organization())).append("</td>");
            html.append("<td>").append(textOrDash(person.roles())).append("</td>");
            html.append("<td>").append(textOrDash(person.timezone())).append("</td>");
            html.append("</tr>\n");
        }
        html.append("</tbody>\n</table>\n</div>\n</div>\n");
    }

    private void appendLicensesView(StringBuilder html, ProjectDetails details) {
        html.append("<section class=\"view\" id=\"view-licenses\">\n");
        html.append("<h2 class=\"view-title\">Licenses</h2>\n<div class=\"panel\">\n");
        if (details.licenses().isEmpty()) {
            appendEmptyDetail(html);
            html.append("</div>\n</section>\n");
            return;
        }
        html.append("<div class=\"table-wrap\">\n<table>\n");
        html.append("<thead><tr><th>Name</th><th>Distribution</th><th>Link</th><th>Comments</th></tr></thead>\n"
                + "<tbody>\n");
        for (ProjectDetails.License license : details.licenses()) {
            html.append("<tr>");
            html.append("<td>").append(textOrDash(license.name())).append("</td>");
            html.append("<td>").append(textOrDash(license.distribution())).append("</td>");
            html.append("<td>").append(personLinkOrDash(license.name(), license.url())).append("</td>");
            html.append("<td>").append(textOrDash(license.comments())).append("</td>");
            html.append("</tr>\n");
        }
        html.append("</tbody>\n</table>\n</div>\n");
        html.append("</div>\n</section>\n");
    }

    private void appendScmView(StringBuilder html, ProjectDetails details) {
        html.append("<section class=\"view\" id=\"view-scm\">\n");
        html.append("<h2 class=\"view-title\">Source Code Management</h2>\n<div class=\"panel\">\n");
        ProjectDetails.Scm scm = details.scm();
        if (scm == null || (nullSafe(scm.connection()).isEmpty() && nullSafe(scm.developerConnection()).isEmpty()
                && nullSafe(scm.tag()).isEmpty())) {
            appendEmptyDetail(html);
            html.append("</div>\n</section>\n");
            return;
        }
        html.append("<div class=\"detail-grid\">\n");
        appendDetailRow(html, "Connection", linkOrCode(scm.connection()));
        appendDetailRow(html, "Developer connection", linkOrCode(scm.developerConnection()));
        appendDetailRow(html, "Tag", "<code>" + textOrDash(scm.tag()) + "</code>");
        html.append("</div>\n");
        String command = checkoutCommand(scm.connection());
        if (command != null) {
            html.append("<h3 class=\"chart-title\">Checkout</h3>\n");
            html.append("<pre class=\"snippet\">").append(escapeHtml(command)).append("</pre>\n");
        }
        html.append("</div>\n</section>\n");
    }

    private void appendSingleValueView(StringBuilder html, String viewId, String title, String system, String url,
            String systemLabel) {
        html.append("<section class=\"view\" id=\"").append(viewId).append("\">\n");
        html.append("<h2 class=\"view-title\">").append(title).append("</h2>\n<div class=\"panel\">\n");
        if (nullSafe(system).isEmpty() && nullSafe(url).isEmpty()) {
            appendEmptyDetail(html);
            html.append("</div>\n</section>\n");
            return;
        }
        html.append("<div class=\"detail-grid\">\n");
        appendDetailRow(html, systemLabel, textOrDash(system));
        appendDetailRow(html, "URL", linkOrCode(url));
        html.append("</div>\n");
        html.append("</div>\n</section>\n");
    }

    private void appendMailingListsView(StringBuilder html, ProjectDetails details) {
        html.append("<section class=\"view\" id=\"view-mailing-lists\">\n");
        html.append("<h2 class=\"view-title\">Mailing lists</h2>\n<div class=\"panel\">\n");
        if (details.mailingLists().isEmpty()) {
            appendEmptyDetail(html);
            html.append("</div>\n</section>\n");
            return;
        }
        html.append("<div class=\"table-wrap\">\n<table>\n");
        html.append("<thead><tr><th>Name</th><th>Subscribe</th><th>Post</th><th>Unsubscribe</th><th>Archive</th>"
                + "</tr></thead>\n<tbody>\n");
        for (ProjectDetails.MailingList list : details.mailingLists()) {
            html.append("<tr>");
            html.append("<td>").append(textOrDash(list.name())).append("</td>");
            html.append("<td>").append(linkOrCode(list.subscribe())).append("</td>");
            html.append("<td>").append(linkOrCode(list.post())).append("</td>");
            html.append("<td>").append(linkOrCode(list.unsubscribe())).append("</td>");
            html.append("<td>").append(linkOrCode(list.archive())).append("</td>");
            html.append("</tr>\n");
        }
        html.append("</tbody>\n</table>\n</div>\n");
        html.append("</div>\n</section>\n");
    }

    private void appendDistributionManagementView(StringBuilder html, ProjectDetails details) {
        html.append("<section class=\"view\" id=\"view-distribution\">\n");
        html.append("<h2 class=\"view-title\">Distribution management</h2>\n");
        ProjectDetails.DistributionManagement management = details.distributionManagement();
        boolean empty = management == null || (management.repositories().isEmpty()
                && management.snapshotRepositories().isEmpty() && nullSafe(management.siteUrl()).isEmpty());
        if (empty) {
            html.append("<div class=\"panel\">\n");
            appendEmptyDetail(html);
            html.append("</div>\n</section>\n");
            return;
        }
        if (!management.repositories().isEmpty()) {
            html.append("<h3 class=\"chart-title\">Release repositories</h3>\n");
            appendRepositoryTable(html, management.repositories());
        }
        if (!management.snapshotRepositories().isEmpty()) {
            html.append("<h3 class=\"chart-title\">Snapshot repositories</h3>\n");
            appendRepositoryTable(html, management.snapshotRepositories());
        }
        if (!nullSafe(management.siteUrl()).isEmpty()) {
            html.append("<h3 class=\"chart-title\">Site deployment</h3>\n<div class=\"panel\">\n");
            html.append("<div class=\"detail-grid\">\n");
            appendDetailRow(html, "Site URL", linkOrCode(management.siteUrl()));
            html.append("</div>\n</div>\n");
        }
        html.append("</section>\n");
    }

    private void appendRepositoryTable(StringBuilder html, List<ProjectDetails.Repository> repositories) {
        html.append("<div class=\"panel\">\n<div class=\"table-wrap\">\n<table>\n");
        html.append("<thead><tr><th>ID</th><th>Name</th><th>URL</th></tr></thead>\n<tbody>\n");
        for (ProjectDetails.Repository repository : repositories) {
            html.append("<tr>");
            html.append("<td><code>").append(textOrDash(repository.id())).append("</code></td>");
            html.append("<td>").append(textOrDash(repository.name())).append("</td>");
            html.append("<td>").append(linkOrCode(repository.url())).append("</td>");
            html.append("</tr>\n");
        }
        html.append("</tbody>\n</table>\n</div>\n</div>\n");
    }

    private static void appendDetailRow(StringBuilder html, String key, String valueHtml) {
        html.append("<div class=\"detail-key\">").append(key).append("</div>\n");
        html.append("<div class=\"detail-value\">").append(valueHtml).append("</div>\n");
    }

    private static void appendEmptyDetail(StringBuilder html) {
        html.append("<p class=\"empty\">Not defined in the root POM.</p>\n");
    }

    /**
     * Renders a value as a link when it is an http(s) or mailto URL, otherwise
     * as inline code; empty values render as an em dash.
     */
    private static String linkOrCode(String value) {
        String v = nullSafe(value);
        if (v.isEmpty()) {
            return "&mdash;";
        }
        if (isUrl(v)) {
            return "<a href=\"" + escapeHtml(v) + "\" target=\"_blank\" rel=\"noopener\">" + escapeHtml(v) + "</a>";
        }
        return "<code>" + escapeHtml(v) + "</code>";
    }

    /** Escapes a plain-text value, rendering empty values as an em dash. */
    private static String textOrDash(String value) {
        String v = nullSafe(value);
        return v.isEmpty() ? "&mdash;" : escapeHtml(v);
    }

    /** Renders a name as a link to {@code url} when the URL is an http(s) URL. */
    private static String personLinkOrDash(String name, String url) {
        String n = nullSafe(name);
        if (n.isEmpty()) {
            return "&mdash;";
        }
        if (isUrl(url)) {
            return "<a href=\"" + escapeHtml(url) + "\" target=\"_blank\" rel=\"noopener\">" + escapeHtml(n) + "</a>";
        }
        return escapeHtml(n);
    }

    private static boolean isUrl(String value) {
        return value != null && (value.startsWith("http://") || value.startsWith("https://")
                || value.startsWith("mailto:"));
    }

    /**
     * Derives a copy-pasteable checkout command from an SCM connection URL
     * ({@code scm:git:...} or {@code scm:svn:...}, with or without the
     * {@code scm:} prefix); {@code null} when no command can be derived.
     */
    private static String checkoutCommand(String connection) {
        String url = nullSafe(connection);
        if (url.startsWith("scm:")) {
            url = url.substring(4);
        }
        if (url.startsWith("git:")) {
            return "git clone " + url.substring(4);
        }
        if (url.startsWith("svn:")) {
            return "svn checkout " + url.substring(4);
        }
        return null;
    }

    /**
     * Renders the per-tool findings views. Each tool is one view selected via
     * the sidebar menu — the menu replaces the old accordion. Every table is
     * paginated client-side with selectable page sizes 10 (default) / 50 / 100 /
     * all. Each column header offers sorting (click to toggle
     * ascending/descending) and a dedicated filter input; the table can be
     * exported as CSV, JSON or XML.
     */
    private void appendToolViews(StringBuilder html, List<ToolFindings> toolFindings) {
        for (ToolFindings toolFindings1 : toolFindings) {
            Tool tool = toolFindings1.getTool();
            html.append("<section class=\"view tool-view\" id=\"view-tool-")
                    .append(tool.name().toLowerCase()).append("\">\n");
            html.append("<h2 class=\"view-title\">").append(escapeHtml(tool.getDisplayName()));
            html.append(" <span class=\"count-badge\">").append(toolFindings1.getTotal()).append("</span></h2>\n");
            html.append("<div class=\"panel\">\n");

            if (toolFindings1.isEmpty()) {
                html.append("<p class=\"empty\">No findings reported by ").append(escapeHtml(tool.getDisplayName()))
                        .append(".</p>\n");
                html.append("</div>\n</section>\n");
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
            html.append("</div>\n</section>\n");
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
    }

    /**
     * A tiny script that runs before the page renders: it applies the stored
     * appearance flavor — or the system preference on first visit — as a
     * {@code data-theme} attribute on the root element, so the correct color
     * palette is active from the very first paint.
     */
    private void appendThemeBootScript(StringBuilder html) {
        html.append("<script>\n");
        html.append("(function(){\n");
        html.append("  var theme=null;\n");
        html.append("  try{theme=localStorage.getItem('maven-site-collector-theme');}catch(e){}\n");
        html.append("  if(theme!=='light'&&theme!=='dark'&&theme!=='darcula-dark'&&theme!=='darcula-light'){\n");
        html.append("    theme=(window.matchMedia&&window.matchMedia('(prefers-color-scheme: dark)').matches)?'dark':'light';\n");
        html.append("  }\n");
        html.append("  document.documentElement.setAttribute('data-theme',theme);\n");
        html.append("})();\n");
        html.append("</script>\n");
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

    /** Returns the trimmed value, or {@code null} when it is blank. */
    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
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
            /* Appearance flavors: light is the default palette; visitors without
               an explicit choice follow the system preference. The inlined boot
               script sets data-theme from the stored selection, so the right
               palette is active from the first paint. */
            :root{
              --bg:#f5f6f8;--panel:#ffffff;--text:#1f2933;--muted:#6b7280;--border:#e5e7eb;
              --accent:#2563eb;--high:#dc2626;--medium:#d97706;--low:#2563eb;--info:#0d9488;--unknown:#9ca3af;
              --shadow:0 1px 3px rgba(15,23,42,.08),0 1px 2px rgba(15,23,42,.04);--radius:12px;
            }
            @media (prefers-color-scheme:dark){
              :root:not([data-theme]){
                --bg:#0b1220;--panel:#111a2e;--text:#e2e8f0;--muted:#94a3b8;--border:#243049;
                --accent:#60a5fa;--high:#f87171;--medium:#fbbf24;--low:#60a5fa;--info:#2dd4bf;--unknown:#64748b;
                --shadow:0 1px 3px rgba(0,0,0,.5);
              }
            }
            :root[data-theme=dark]{
              --bg:#0b1220;--panel:#111a2e;--text:#e2e8f0;--muted:#94a3b8;--border:#243049;
              --accent:#60a5fa;--high:#f87171;--medium:#fbbf24;--low:#60a5fa;--info:#2dd4bf;--unknown:#64748b;
              --shadow:0 1px 3px rgba(0,0,0,.5);
            }
            /* IntelliJ Darcula flavors. */
            :root[data-theme=darcula-dark]{
              --bg:#2b2b2b;--panel:#3c3f41;--text:#bbbbbb;--muted:#8d9093;--border:#505355;
              --accent:#589df6;--high:#e06c60;--medium:#d3c05c;--low:#6897bb;--info:#6a9955;--unknown:#868a8d;
              --shadow:0 1px 3px rgba(0,0,0,.55);
            }
            :root[data-theme=darcula-light]{
              --bg:#f2f2f2;--panel:#ffffff;--text:#323232;--muted:#757575;--border:#cfd3d6;
              --accent:#3672b9;--high:#c94f46;--medium:#b78a1d;--low:#4a76a8;--info:#558b2f;--unknown:#9e9e9e;
              --shadow:0 1px 3px rgba(15,23,42,.10);
            }
            *{box-sizing:border-box}
            body{margin:0;background:var(--bg);color:var(--text);
              font-family:system-ui,-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;line-height:1.5}
            /* App shell: full-width header, sticky left menu, main view area. */
            .shell{max-width:1280px;margin:0 auto;padding:0 20px 64px;display:grid;
              grid-template-columns:225px minmax(0,1fr);
              grid-template-areas:'header header' 'nav main' 'footer footer';column-gap:28px}
            header.page{grid-area:header;padding:28px 0 18px;border-bottom:1px solid var(--border);margin-bottom:20px}
            header.page h1{margin:0 0 4px;font-size:1.9rem;letter-spacing:-.02em}
            .subtitle{margin:0 0 16px;color:var(--muted)}
            /* The project version, shown statically next to the title. */
            .version-badge{font-size:1rem;font-weight:600;color:var(--muted);background:var(--panel);
              border:1px solid var(--border);border-radius:999px;padding:2px 12px;vertical-align:middle;
              white-space:nowrap}
            .totals{display:flex;flex-wrap:wrap;gap:8px}
            .total-badge{display:inline-flex;align-items:baseline;gap:6px;background:var(--panel);
              border:1px solid var(--border);border-radius:999px;padding:6px 14px;box-shadow:var(--shadow);font-size:.9rem}
            .total-badge strong{font-size:1.05rem}
            .total-badge.total{border-color:var(--accent)}
            .toolbar{display:flex;flex-wrap:wrap;gap:12px;align-items:center;margin-top:16px}
            #search{flex:1;min-width:240px;padding:10px 14px;border:1px solid var(--border);border-radius:10px;
              background:var(--panel);color:var(--text);font-size:.95rem}
            #search:focus{outline:2px solid var(--accent);outline-offset:1px}
            .severity-filters{display:flex;gap:6px}
            .chip{border:1px solid var(--border);background:var(--panel);color:var(--text);border-radius:999px;
              padding:6px 14px;font-size:.85rem;cursor:pointer}
            .theme-picker{display:inline-flex;align-items:center;gap:6px;margin-left:auto;white-space:nowrap}
            .theme-picker select{padding:6px 10px;border:1px solid var(--border);border-radius:8px;
              background:var(--panel);color:var(--text);font-size:.85rem;cursor:pointer}
            /* min-width:0 keeps the grid item from being stretched by the
               menu's intrinsic (min-content) width. */
            nav.side-nav{grid-area:nav;position:sticky;top:16px;align-self:start;min-width:0;
              max-height:calc(100vh - 32px);overflow-y:auto;padding:4px 0 24px}
            .side-nav ul{list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:2px}
            .side-nav a{display:flex;align-items:center;gap:8px;padding:8px 12px;border-radius:8px;
              color:var(--text);text-decoration:none;font-size:.92rem}
            .side-nav a:hover{background:color-mix(in srgb,var(--accent) 10%,transparent)}
            .side-nav a.active{background:var(--accent);color:#fff}
            .side-nav a.active .count-badge{background:rgba(255,255,255,.18);border-color:transparent;color:#fff}
            /* Collapsible menu groups ("Project details", "Tools"): the header
               is a toggle button; the child list only shows while expanded. */
            .side-nav .nav-toggle{display:flex;width:100%;align-items:center;justify-content:space-between;gap:6px;
              margin:14px 0 4px;padding:4px 12px;background:none;border:none;cursor:pointer;font-family:inherit;
              font-size:.68rem;font-weight:600;text-transform:uppercase;letter-spacing:.09em;color:var(--muted)}
            .side-nav .nav-toggle:hover,.side-nav .nav-toggle:focus-visible{color:var(--accent)}
            .side-nav .nav-toggle:focus-visible{outline:2px solid var(--accent);outline-offset:2px;border-radius:4px}
            .side-nav .nav-toggle .chev{font-size:.62rem;transition:transform .15s ease}
            .side-nav .nav-group.collapsed .nav-toggle .chev{transform:rotate(-90deg)}
            .side-nav .nav-group.collapsed .nav-group-list{display:none}
            .side-nav .count-badge{margin-left:auto}
            /* User-defined menu links: external-link marker pushed to the right
               edge, optional icon in front of the label. */
            .side-nav a .ext{margin-left:auto;font-size:.72rem;color:var(--muted)}
            .side-nav a.active .ext{color:#fff}
            .side-nav .nav-icon{line-height:1}
            main.main{grid-area:main;min-width:0}
            /* Exactly one view is visible at a time; the router toggles .active. */
            .view{display:none}
            .view.active{display:block}
            .view-title{display:flex;align-items:center;gap:10px;margin:0 0 16px;font-size:1.35rem}
            .panel{background:var(--panel);border:1px solid var(--border);border-radius:var(--radius);
              padding:20px;margin-bottom:24px;box-shadow:var(--shadow)}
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
            .page-footer{grid-area:footer;margin-top:40px;color:var(--muted);font-size:.85rem;text-align:center}
            tr.hidden{display:none}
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
            /* Project details views: key/value grids, inline code, checkout
               snippets and the module chip list. */
            .view a{color:var(--accent)}
            code{background:var(--bg);border:1px solid var(--border);border-radius:6px;padding:2px 8px;
              font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:.85em;overflow-wrap:anywhere}
            .snippet{display:block;margin:6px 0 0;padding:12px 14px;background:var(--bg);
              border:1px solid var(--border);border-radius:8px;overflow-x:auto;white-space:pre;
              font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:.85rem}
            .detail-grid{display:grid;grid-template-columns:230px minmax(0,1fr);gap:10px 18px;margin:0}
            .detail-key{color:var(--muted);font-size:.8rem;text-transform:uppercase;letter-spacing:.05em;padding-top:3px}
            .detail-value{min-width:0;overflow-wrap:anywhere}
            .module-list{display:flex;flex-wrap:wrap;gap:8px;list-style:none;margin:8px 0 0;padding:0}
            /* Responsive layout for small screens (phones): the sidebar becomes
               a horizontally scrolling chip bar under the header, cards stack,
               controls wrap and table cells wrap instead of forcing a wide
               layout. */
            @media (max-width:700px){
              .shell{grid-template-columns:1fr;grid-template-areas:'header' 'nav' 'main' 'footer';
                column-gap:0;padding:0 12px 48px}
              header.page{padding:20px 0 14px}
              header.page h1{font-size:1.45rem}
              .toolbar{gap:8px;margin-top:12px}
              #search{flex:1 1 100%;min-width:0}
              .theme-picker{margin-left:0}
              .severity-filters{flex-wrap:wrap}
              nav.side-nav{position:static;max-height:none;overflow:visible;min-width:0;padding:0 0 12px}
              .side-nav ul{flex-direction:row;flex-wrap:nowrap;overflow-x:auto;gap:6px;padding-bottom:6px}
              /* On phones the groups dissolve into the chip bar: headers are
                 hidden and every entry stays visible regardless of collapse. */
              .side-nav .nav-toggle{display:none}
              .side-nav .nav-group,.side-nav .nav-group-list,
              .side-nav .nav-group.collapsed .nav-group-list{display:contents}
              .side-nav a{flex:0 0 auto;padding:6px 12px;border:1px solid var(--border);
                border-radius:999px;font-size:.82rem}
              .cards{grid-template-columns:1fr;gap:12px;margin:8px 0 24px}
              .panel{padding:14px}
              .view-title{font-size:1.15rem;flex-wrap:wrap}
              .scope-filters{flex-wrap:wrap}
              th,td{padding:7px 8px}
              td.file,td.rule{white-space:normal;word-break:break-word}
              td.message{min-width:0}
              tr.col-filters input{min-width:56px;padding:4px 6px}
              .pager{gap:8px}
              .pager-nav{margin-left:0;width:100%;justify-content:space-between}
              .export{gap:4px}
              .detail-grid{grid-template-columns:1fr;gap:2px 0}
              .detail-key{padding-top:10px}
            }
            """;

    private static final String SCRIPT = """
            (function(){
              var search=document.getElementById('search');
              var chips=Array.prototype.slice.call(document.querySelectorAll('.severity-filters .chip'));
              var activeSeverity='all';

              var SEVRANK={high:0,medium:1,low:2,info:3,unknown:4};
              var EXPORT_KEYS=['severity','module','file','line','rule','message'];

              // ----- view router (sidebar menu <-> main views) --------------
              // Exactly one .view section is active; the sidebar links, the
              // overview cards and the URL hash all route through showView.
              var views=Array.prototype.slice.call(document.querySelectorAll('.view'));
              var navLinks=Array.prototype.slice.call(document.querySelectorAll('.side-nav a[data-view]'));
              var suppressHash=false;

              // ----- collapsible sidebar groups ------------------------------
              // "Project details" and "Tools" start collapsed; clicking the
              // header toggles the child entries. showView re-opens the group
              // of the active link, so deep links and search jumps always
              // reveal the selected entry.
              function openGroupOf(link){
                var group=link.closest?link.closest('.nav-group'):null;
                if(!group||!group.classList.contains('collapsed'))return;
                group.classList.remove('collapsed');
                var btn=group.querySelector('.nav-toggle');
                if(btn)btn.setAttribute('aria-expanded','true');
              }
              Array.prototype.slice.call(document.querySelectorAll('.side-nav .nav-toggle')).forEach(function(btn){
                btn.addEventListener('click',function(){
                  var group=btn.parentNode;
                  var collapsed=group.classList.toggle('collapsed');
                  btn.setAttribute('aria-expanded',collapsed?'false':'true');
                });
              });

              function showView(id,pushHash){
                var view=document.getElementById(id);
                if(!view||!view.classList.contains('view'))return;
                views.forEach(function(v){v.classList.toggle('active',v===view);});
                navLinks.forEach(function(a){
                  var on=a.getAttribute('data-view')===id;
                  a.classList.toggle('active',on);
                  if(on){a.setAttribute('aria-current','page');openGroupOf(a);}
                  else a.removeAttribute('aria-current');
                });
                if(pushHash!==false&&('#'+id)!==location.hash){
                  suppressHash=true;
                  location.hash=id;
                }
                window.scrollTo(0,0);
              }
              // Maps the URL hash to a view id; the legacy #tool-<name> anchors
              // (summary cards, external links) keep working.
              function viewIdFromHash(){
                if(!location.hash)return null;
                var h;
                try{h=decodeURIComponent(location.hash.slice(1));}catch(e){return null;}
                if(h.indexOf('view-')===0)return h;
                if(h==='overview')return 'view-overview';
                if(h==='trends')return 'view-trends';
                if(h.indexOf('tool-')===0)return 'view-'+h;
                return null;
              }
              function navigateFromHash(){
                if(suppressHash){suppressHash=false;return;}
                var id=viewIdFromHash();
                if(id)showView(id,false);
              }
              window.addEventListener('hashchange',navigateFromHash);

              // ----- appearance flavors ---------------------------------------
              // The boot script in the head already applied the stored flavor;
              // this wires the header selector to switch and persist it.
              var themeSelect=document.getElementById('theme-select');
              if(themeSelect){
                themeSelect.value=document.documentElement.getAttribute('data-theme')||'light';
                themeSelect.addEventListener('change',function(){
                  var theme=themeSelect.value;
                  document.documentElement.setAttribute('data-theme',theme);
                  try{localStorage.setItem('maven-site-collector-theme',theme);}catch(e){}
                });
              }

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
                var fileBase=(section.id||'findings').replace(/^view-tool-/,'');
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

              var pagers=Array.prototype.slice.call(document.querySelectorAll('.view.tool-view'))
                .map(makePager).filter(function(p){return p.rows.length>0;});

              // Renders the current filter/page state across all tables. When
              // open is true (any user-driven filter change) the page jumps to
              // the first table with matches if the current view has none, so
              // filtered results are always visible.
              function apply(open){
                var query=(search.value||'').trim().toLowerCase();
                var activeView=document.querySelector('.view.active');
                var firstMatch=null;
                var activeMatches=0;
                pagers.forEach(function(pager){
                  var matched=pager.rows.filter(function(row){
                    return pager.accepts(row,query,activeSeverity);
                  });
                  var visible=pager.render(matched);
                  if(activeView&&pager.section===activeView)activeMatches=visible;
                  if(visible>0&&!firstMatch)firstMatch=pager;
                });
                if(open&&firstMatch&&activeView!==firstMatch.section&&!activeMatches){
                  showView(firstMatch.section.id);
                }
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

              // Honor deep links on load (#overview, #trends, #tool-<name>,
              // #view-...) and apply the default paging (10 rows per table).
              navigateFromHash();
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
              // A tool the snapshot did not report (the build ran without that
              // tool's report file) is not a measurement: it charts as null and
              // the line breaks instead of dipping to zero. Legacy snapshots
              // without a reported list claim every tool.
              function reported(s,tool){return !s.reported||s.reported.indexOf(tool)!==-1;}
              function toolTotal(s,tool){if(!reported(s,tool))return null;return s.tools&&s.tools[tool]?s.tools[tool].total:0;}
              function measured(v){return v!==null&&v!==undefined;}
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
                  // One polyline per run of consecutive measured points, so an
                  // unreported build leaves a visible gap in the line.
                  var run=[];
                  s.values.forEach(function(v,i){
                    if(!measured(v)){
                      if(run.length>1)svg+='<polyline points="'+run.join(' ')+'" fill="none" stroke="'+s.color+'" stroke-width="2" stroke-linejoin="round"/>';
                      run=[];return;
                    }
                    run.push(X(i)+','+Y(v));
                  });
                  if(run.length>1)svg+='<polyline points="'+run.join(' ')+'" fill="none" stroke="'+s.color+'" stroke-width="2" stroke-linejoin="round"/>';
                  s.values.forEach(function(v,i){
                    if(!measured(v))return;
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
                  var known=vals.filter(measured);
                  if(!known.length)return;
                  var W=150,H=26,max=Math.max(1,Math.max.apply(null,known));
                  var pts=[];
                  vals.forEach(function(v,i){
                    if(!measured(v))return;
                    pts.push(((vals.length===1?W/2:W*i/(vals.length-1))).toFixed(1)
                      +','+(H-3-(H-6)*v/max).toFixed(1));
                  });
                  var color=COLORS[TOOLS.indexOf(tool)%COLORS.length];
                  el.innerHTML='<svg width="'+W+'" height="'+H+'" viewBox="0 0 '+W+' '+H+'" aria-hidden="true"><polyline points="'+pts.join(' ')+'" fill="none" stroke="'+color+'" stroke-width="1.5"/></svg>';
                });
              }

              function severityTotals(snapshots,severity){
                return snapshots.map(function(s){
                  var sum=0,any=false;
                  TOOLS.forEach(function(tool){
                    if(!reported(s,tool))return;
                    any=true;
                    var t=s.tools&&s.tools[tool];
                    if(t&&t.severities)sum+=t.severities[severity]||0;
                  });
                  // Null when no tool was measured, so the line breaks instead
                  // of pretending every severity dropped to zero.
                  return any?sum:null;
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