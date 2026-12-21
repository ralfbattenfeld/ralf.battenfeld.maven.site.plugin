# Architecture of the collect goal

Package root: `io.github.ralfbattenfeld.maven.site` (source `src/main/java`, tests in the same package
layout under `src/test/java`).

## Data flow of one `collect` run

`MavenSiteCollector` (`@Mojo(name = "collect", defaultPhase = SITE, aggregator = true)`) — one run for the
whole reactor:

1. **Traverse** — iterates `${reactorProjects}`; for each module looks at its build directory
   (`target/`, via `buildDirectory(module)`; modules without one are skipped).
2. **Locate** — for every `Tool` enum constant, `locateReportFile(buildDirectory, tool)` returns the first
   existing report location (file, or directory for Surefire) or `null` when the tool produced nothing —
   a missing report is silently skipped, never a failure.
3. **Parse** — `Map<Tool, ReportParser> parsers = createParsers()` maps each tool to its parser;
   `parser.parse(reportFile, module)` returns `List<Finding>`. A `ReportParseException` is caught per
   report and turned into a build warning (the run continues with the remaining reports).
4. **Aggregate** — results go into an `EnumMap<Tool, ToolFindings>`; `ToolFindings` counts findings per
   severity and per module.
5. **History** — `updateHistory(...)` loads `.mvn/findings-history.json` (or starts fresh on a broken
   file, with a warning), appends the current `Snapshot`, trims to `historyRetention` (default 200),
   saves — all failures are warnings only.
6. **Project details** — `extractProjectDetails()` reads modules, team, licenses, SCM, issue/CI
   management, mailing lists and distribution management off the root POM's model (`ProjectDetails`).
7. **Render** — `new ModernSiteRenderer().render(outputDirectory, outputName, title, ordered, history,
   details)` writes the single self-contained `index.html` (default `target/site/index.html`). Only an
   IOException here fails the build.

## Class map

| Package | Classes | Role |
| --- | --- | --- |
| (root) | `MavenSiteCollector` | The goal. All `@Parameter` fields (output, title, per-tool file names, `historyFile`, `historyRetention`), the traversal, `createParsers()`, `locateReportFile()`, history update, project-details extraction. |
| `model` | `Tool` | Enum of the supported tools; the display name and the enum order drive the dashboard menu and report order. |
| | `Severity` | The normalized scale: `HIGH`, `MEDIUM`, `LOW`, `INFO`, `UNKNOWN` (plus display names). |
| | `Finding` | Immutable: tool, module, file (module-relative), line, column, rule, message, severity. |
| | `ToolFindings` | Per-tool aggregate: findings list, `countBySeverity()`, `countByModule()`. |
| | `Snapshot`, `ProjectDetails` | One history snapshot (timestamp, version, release flag, modules scanned, per-tool totals) and the POM-derived detail sections (nested records for team/licenses/SCM/...). |
| `parser` | `ReportParser` | The interface: `List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException`. |
| | `AbstractReportParser` | Shared helpers: `createReader` (XMLStreamReader factory), `localName`, `attribute`, `attributeInt`, `normalizePath` (absolute → module-relative), `moduleName`, `closeQuietly`. Subclasses own the event loop and the severity/rule mapping. |
| | `<Tool>ReportParser` ×11 | One per tool; `CheckstyleReportParser` is the cleanest XML example, `RatReportParser` / `VersionsReportParser` the plain-text ones, `SurefireReportParser` the directory-of-files one. |
| `history` | `FindingsHistory`, `SnapshotJson`, `Json` | Load/append/trim/save of the history file; hand-rolled JSON (no library) in both directions. |
| `render` | `ModernSiteRenderer` | Builds the whole HTML document as a `StringBuilder`: inline CSS (four palettes: Light, Dark, Darcula dark/light), inline JS (view routing with `#view-*` anchors, search, severity chips, column filters, paging, CSV/JSON/XML export, trend charts as hand-rolled inline SVG), the app shell (header, collapsible menu, views), one view per tool generated from `ToolFindings`, the project-details views, and `escapeHtml` for every interpolated value. |

## What is automatic per tool versus what needs code

Adding a tool (see `adding-a-parser.md`) touches only: the `Tool` enum, two registration points in
`MavenSiteCollector` (parser map + report location) and one new parser + test class. The renderer needs
**no** change: the menu entry, overview card, severity counts, findings table, sparkline and history
totals all derive from the `ToolFindings` list. Renderer work is only needed for *special* presentation.

## The rendered page (what to check after a change)

- App shell: header (title, description, severity badges, search, severity filter chips), left menu
  (Overview, Findings trend, collapsible *Project details* and *Tools* groups), main part showing one
  view at a time.
- Every view is a real anchor (`#view-<name>`, tool views `#view-tool-<lowercase-tool-name>`; the legacy
  `#tool-<name>` anchors still route). Menu groups start collapsed; opening a view re-opens its group.
- Tables: paging (10/50/100/All), sortable columns, per-column filter inputs, export of exactly the
  filtered rows (CSV/JSON/XML) across all pages.
- Trends: *Findings per tool* line chart, *Severity trend* chart, sparklines; *All builds* vs
  *Releases & tags* selector (release = non-`-SNAPSHOT` version).
- Guarantees to preserve: fully self-contained (no external references), responsive (700px breakpoint),
  all interpolated values HTML-escaped.