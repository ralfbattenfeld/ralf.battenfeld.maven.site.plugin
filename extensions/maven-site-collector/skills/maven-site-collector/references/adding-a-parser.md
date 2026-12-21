# Adding a new quality tool — the checklist

One tool = one `Tool` enum constant + one parser class + one test class + registration in two places of
the goal. The dashboard picks the tool up automatically (menu entry, overview card, findings table,
sparkline, history totals all derive from `ToolFindings`).

Work through the steps in order; every step names the file and what an existing tool does there — copy
the shape of `CheckstyleReportParser` (XML tools), `RatReportParser` / `VersionsReportParser` (plain-text
tools) or `SurefireReportParser` (directory of report files).

## 1. Find out how the tool writes its report

Before any code: determine the tool's default report file (or directory), its format (XML / plain text /
other), where the severity lives, and what the fully qualified rule identifier looks like. Note the
caveats — some tools need extra wiring to produce a file at all (Error Prone only writes one when
configured; Versions only with `-Dversions.outputFile`). Document these in the README row (step 7) and
in the parser's class Javadoc.

## 2. `model/Tool.java` — the enum constant

Add the constant with a Javadoc comment naming the report file, e.g.:

```java
/** <Tool name> <one-line description>, writes <report-file>. */
<TOOL_NAME>("Display Name");
```

The enum order is user-visible (menu and report ordering) — append deliberately, not alphabetically by
accident. The display name is what the dashboard shows.

## 3. `MavenSiteCollector.java` — parameter, location, registration

Three touch points:

1. **`@Parameter` field** for the report file name, defaulting to the tool's own output name, with a
   Javadoc in the style of the existing ones:
   ```java
   @Parameter
   private String <tool>FileName = "<default-report-file>";
   ```
   Tools whose report is a directory take a `...ReportDirName` parameter instead (see
   `surefireReportDirName`).
2. **`locateReportFile(File, Tool)`** — add the `switch` case: `firstExisting(buildDirectory,
   <tool>FileName)` (pass a second legacy name when the tool has one, like SpotBugs' `findbugsXml.xml`),
   or `firstExistingDirectory(...)` for directory-based tools.
3. **`createParsers()`** — `parsers.put(Tool.<TOOL_NAME>, new <ToolName>ReportParser());`

## 4. `parser/<ToolName>ReportParser.java` — the parser

Extend `AbstractReportParser`; constructor calls `super(Tool.<TOOL_NAME>)`. Implement:

- `parse(File reportFile, MavenProject project) throws ReportParseException`:
  - XML tools: `createReader(reportFile)` + a `while (reader.hasNext())` event loop over
    `XMLStreamConstants` using the inherited helpers (`localName`, `attribute`, `attributeInt`);
    plain-text tools: read the file line by line (see `RatReportParser`).
  - Wrap `XMLStreamException` in `new ReportParseException("Failed to parse <Tool> report " + reportFile, e)`;
    close the reader in `finally` via `closeQuietly(reader)`.
  - File paths from the report go through `normalizePath(path, project)`; the module name comes from
    `moduleName(project)`.
  - Build each `Finding(getTool(), module, file, line, column, rule, message, severity)`.
- **`static Severity mapSeverity(String ...)`** — package-private static (the test hits it directly),
  mapping the tool's severities onto `HIGH / MEDIUM / LOW / INFO`, `UNKNOWN` for anything unmapped or
  null; Javadoc states the mapping.
- **`static String deriveRule(String ...)`** when the tool reports fully qualified identifiers — shorten
  to a readable rule name (Checkstyle example: last dot segment, cut at `$`, strip a `Check` suffix).
- Class Javadoc with the expected report structure as an escaped `<pre>` block — every existing parser
  has one; keep that convention.

## 5. `parser/<ToolName>ReportParserTest.java` — the unit test

Same package, JUnit 5, following `CheckstyleReportParserTest`:

- `@TempDir Path tempDir` + a sample report written inline as a text block (realistic but minimal —
  one or two entries).
- `MavenProject project = ParserTestSupport.project(tempDir, "<tool>-module");`
- Assert on the parsed findings: tool, module, **module-relative** file path, line, column, rule,
  message, severity.
- Direct tests for `mapSeverity` (every input the tool can emit, plus `null` → `UNKNOWN`) and
  `deriveRule` when present.
- A malformed/empty input case when the format allows it (the parser must throw `ReportParseException`,
  not leak the raw exception).

## 6. Build

```bash
mvn verify
```

All parser, history and renderer tests run; make it green.

## 7. `README.md` — two rows

- The **"Tool | Default report location | Format parsed"** table near the top: the new row (plus a
  footnote when the tool needs extra wiring or has caveats, like the Error Prone and Versions ones).
- The **Configuration** parameter table: the new file-name parameter with its default.

## 8. Smoke test (recommended)

Run the goal against a project that has the tool's report file and open `target/site/index.html`:
the new view appears in the *Tools* menu group, the overview card counts correctly, the "no findings"
state renders when the tool is clean, and the page stays self-contained.

```bash
mvn verify io.github.ralfbattenfeld:maven-site-collector-plugin:<version>:collect
```

## What NOT to touch

- `ModernSiteRenderer` — no change needed for a standard tool; only special presentation requires it
  (and then `ModernSiteRendererTest` too).
- The history classes — a new tool's totals flow into `Snapshot` automatically via `ToolFindings`.
- Existing tools' parsers and tests.