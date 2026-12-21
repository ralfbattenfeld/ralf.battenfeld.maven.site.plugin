---
name: maven-site-collector
description: Develops the maven-site-collector-plugin (io.github.ralfbattenfeld:maven-site-collector-plugin) — the Maven plugin whose collect goal parses the findings files of quality tools (PMD, SpotBugs, Checkstyle, Error Prone, Surefire, CPD, japicmp, RAT, JaCoCo, Taglist, Versions) and renders them into a self-contained HTML dashboard with trend history. Use when the user wants to add support for a new quality tool (a new ReportParser), change the dashboard rendering, work on the findings history / trend charts, or understand how the collector plugin is built. The consumer-facing usage (binding the collect goal into a project) is documented in the repository README, not by this skill.
---

# Developing the maven-site-collector plugin

The plugin collects the findings produced by the report files of the classic Maven *Project Reports* tools,
traverses all modules of the reactor, and renders a single modern, self-contained HTML dashboard
(`target/site/index.html`). Every run also appends a snapshot to a persistent history file
(`.mvn/findings-history.json`, outside `target/`) so the dashboard can draw trend charts.

Single Maven module, Java 17, `maven-plugin` packaging, JUnit 5 tests. Build and test:

```bash
mvn verify
```

The reference files next to this SKILL.md carry the parts an agent needs to act on:

| File | What it carries |
| --- | --- |
| `references/architecture.md` | The data flow of the `collect` goal, the class map, and what is generated per tool automatically versus what needs code. |
| `references/adding-a-parser.md` | The step-by-step checklist for adding a new quality tool: enum constant, parameters, parser class, unit test, README row. |

## The workflow

1. **Understand the request.** The three typical tasks:
   - *Add a new quality tool* → follow `references/adding-a-parser.md` end to end (this is what the
     `/add-report-parser` command automates).
   - *Change the dashboard* (views, filters, export, charts, palettes) → the changes live in
     `ModernSiteRenderer`; read `references/architecture.md` first, and extend `ModernSiteRendererTest`
     (it asserts on the rendered HTML string, including the escaping guarantees).
   - *Change the history / trends* → `history/` package (`FindingsHistory`, `Snapshot`, `SnapshotJson`,
     `Json`) and the trend-chart section of the renderer; the JSON format is hand-rolled, keep
     `JsonTest` / `SnapshotJsonTest` / `FindingsHistoryTest` green.
2. **Read the surrounding code before editing.** Every tool follows one shape — look at an existing
   implementation first (`CheckstyleReportParser` is the cleanest XML example, `RatReportParser` /
   `VersionsReportParser` the plain-text ones) and mirror it; the conventions are listed below.
3. **Implement.** Follow the checklist in `references/adding-a-parser.md` for a new tool; mirror the
   comment style and density of the existing classes (Javadoc explains the *expected report format* of
   every parser — keep that up).
4. **Test.** Every parser gets a unit test in the same package using `ParserTestSupport` and `@TempDir`
   with an inline sample report; every renderer change extends `ModernSiteRendererTest`. Run `mvn verify`
   and make it green — the build runs all parser, history and renderer tests.
5. **Smoke-test the dashboard (when the change affects collection or rendering).** Run the goal against a
   project that actually has report files and open the result:
   ```bash
   mvn verify io.github.ralfbattenfeld:maven-site-collector-plugin:<version>:collect
   ```
   Check `target/site/index.html`: the new/changed view appears in the menu, the page is still
   self-contained (no external CSS/JS/network references), and a clean tool still renders its
   "no findings" state.

## Conventions the codebase enforces

- **One parser per tool, one test per parser.** `Tool` enum constant ↔ `<Tool>ReportParser` ↔
  `<Tool>ReportParserTest`; registration happens in exactly two places of `MavenSiteCollector`
  (`createParsers()` and `locateReportFile()`).
- **Severity is normalized.** Every tool-specific severity maps onto `Severity.HIGH / MEDIUM / LOW / INFO`
  (or `UNKNOWN`); the mapping is a package-private static method (`mapSeverity`) so the test can hit it
  directly. Document the mapping in the method's Javadoc.
- **Rules are short and readable.** The fully qualified tool identifier becomes a short rule name
  (`deriveRule`, e.g. Checkstyle's `...UnusedImportsCheck$CheckOption` → `UnusedImports`).
- **Paths are module-relative.** Reports carry absolute paths; parsers run them through
  `AbstractReportParser.normalizePath` so the dashboard shows `src/main/java/Foo.java`.
- **A missing or unreadable report never fails the build.** A tool whose file does not exist is simply
  skipped and rendered as clean (this is how Error Prone and Versions behave — both are optional-file
  tools); a parse failure raises `ReportParseException`, which the goal catches and turns into a warning.
  Same rule for the history file: broken or unwritable ⇒ warning, never a build failure.
- **The dashboard is fully self-contained.** All CSS and JS are inlined into the single HTML file; no
  chart library, no network access. Finding messages are HTML-escaped (`escapeHtml`) — the renderer test
  asserts that a `<script>` in a finding message cannot inject raw markup.
- **The renderer needs no change for a new tool.** Tool views, menu entries, overview cards, severity
  counts and history totals are generated from the `ToolFindings` list; only special rendering needs
  renderer work.

## Pitfalls

- **Surefire is a directory, not a file** (`firstExistingDirectory` + `TEST-*.xml` per class); only
  failed/errored/skipped cases become findings. SpotBugs tries a second legacy name (`findbugsXml.xml`) —
  `firstExisting` accepts several names.
- **Optional-file tools** (Error Prone, Versions) must keep their "read only if the file exists, otherwise
  show as clean" behavior; don't make their absence a warning per module.
- **The history file lives outside `target/` on purpose** (it survives `mvn clean` and is committed to
  consumer repositories). Never move it into the build directory, and keep `historyRetention` trimming
  (`trimTo`) working — unbounded growth would bloat the dashboard payload.
- **Enum order is user-visible.** `Tool.values()` drives the menu and the report ordering; insert a new
  constant deliberately, not alphabetically by accident.
- **Don't break the deep links.** Views are real anchors (`#view-tool-<name>`, legacy `#tool-<name>`
  routes); renaming a view id or a tool's enum name changes URLs consumers may have bookmarked.