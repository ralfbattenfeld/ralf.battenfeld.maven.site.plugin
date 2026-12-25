# ralf.battenfeld.maven.site.plugin

This project makes site generation modern and fast.

It provides a Maven plugin that **collects the findings** produced by the reports of the
classic Maven *Project Reports* section — **PMD**, **SpotBugs**, **Checkstyle**, **Error
Prone**, **Surefire**, **CPD**, **japicmp**, **RAT**, **JaCoCo**, **Taglist** and
**Versions** — by traversing all modules of the
reactor, and renders them into a **single, modern, self-contained HTML dashboard**. The
generated page deliberately avoids the classic Maven site boilerplate
(no `site.xml`, no Doxia velets, no skin decoration): all styling and behaviour are inlined
into one standalone `index.html`. Every run also records a snapshot of the counts in a
persistent history file, so the dashboard can draw **trend charts** showing where the
findings are going.

## Goals

1. Collect the findings created by the tools of the classic *Project Reports* section
   (PMD, SpotBugs, Checkstyle, Error Prone, Surefire, CPD, japicmp, RAT, JaCoCo, Taglist,
   Versions) by traversing the Maven modules.
2. Generate a new, modern looking site without the boilerplate of the old Maven site
   technology.
3. Understand how each tool writes its findings into a dedicated file and summarize them.
4. Summarize the findings for each plugin in the generated site documentation.

## How it works

The `collect` goal is an **aggregator**: it runs once for the whole reactor. For every
module it looks into the module's build directory (`target/`) for the dedicated report file
each tool writes, parses it, and aggregates the results per tool:

| Tool        | Default report location        | Format parsed                                            |
|-------------|--------------------------------|----------------------------------------------------------|
| PMD         | `target/pmd.xml`               | PMD XML (`<file>` / `<violation>`)                       |
| SpotBugs    | `target/spotbugsXml.xml`       | SpotBugs XML (`<BugInstance>`)                           |
| Checkstyle  | `target/checkstyle-result.xml` | Checkstyle XML (`<file>` / `<error>`)                    |
| Error Prone | `target/error-prone.xml`       | Simple XML, plain-text `javac` or captured build log *   |
| Surefire    | `target/surefire-reports/`     | Surefire XML, one `TEST-*.xml` per test class **         |
| CPD         | `target/cpd.xml`               | CPD XML (`<duplication>` / `<error>`)                    |
| japicmp     | `target/japicmp/japicmp.xml`   | japicmp XML (`<compatibilityChange>`)                    |
| RAT         | `target/rat.txt`               | RAT plain-text report (Detail section)                   |
| JaCoCo      | `target/site/jacoco/jacoco.xml`| JaCoCo XML coverage report (`<counter type="LINE">`) *** |
| Taglist     | `target/taglist/taglist.xml`   | taglist-maven-plugin XML (tagged TODO/FIXME lines)      |
| Versions    | `target/versions.txt`          | versions-maven-plugin plain-text update list ****        |

\*\* Surefire writes a whole directory of reports; the collector reads every `TEST-*.xml`
file inside `target/surefire-reports`. Only **failed**, **errored** and **skipped** test
cases become findings, so a green test run is reported as clean.

\* **Error Prone caveat:** Error Prone is a `javac` plugin and does **not** write a
dedicated report file by default — its diagnostics go to the compiler output. The collector
therefore only reads Error Prone findings when a file has actually been produced; otherwise
Error Prone is skipped and shown as "clean". This repository ships a ready-made capture
script that produces that file — see *Collecting Error Prone findings* below.

\*\*\* **JaCoCo:** the `report` goal of `jacoco-maven-plugin` writes the coverage XML into
the reporting output directory. Every class that is not fully covered becomes one finding
whose severity reflects the line coverage (< 50% High, < 80% Medium, otherwise Low); a
fully covered module is reported as clean.

\*\*\*\* **Versions:** the display goals of `versions-maven-plugin` only print to the
console by default. Produce the file once with e.g.
`mvn versions:display-dependency-updates versions:display-plugin-updates -Dversions.outputFile=target/versions.txt`
and the collector will pick it up; dependency/plugin/parent updates are Medium, entries
that require a newer Maven are Info. Without such a file Versions is skipped.

### Collecting Error Prone findings

Error Prone runs inside `javac`, so its diagnostics normally only appear in the build log.
The repository ships ready-made capture scripts — **`scripts/error-prone-capture.sh`**
(Linux/macOS, also runnable on Windows via Git Bash or WSL) and
**`scripts/error-prone-capture.ps1`** (Windows PowerShell 5.1+ / PowerShell 7) — which
close that gap: they run a Maven build, extract the Error Prone / javac diagnostics from
the captured log, group them per reactor module and write `<module>/target/error-prone.xml`
— the file the collector reads by default.

```bash
# Linux / macOS / Git Bash / WSL — from the root of the (multi-module) reactor:
scripts/error-prone-capture.sh                   # runs `mvn compile`
scripts/error-prone-capture.sh test-compile      # or any Maven goals/args
scripts/error-prone-capture.sh --log build.log   # convert an existing build log
```

```powershell
# Windows PowerShell / PowerShell 7 — from the root of the reactor:
.\scripts\error-prone-capture.ps1                     # runs `mvn compile`
.\scripts\error-prone-capture.ps1 test-compile        # or any Maven goals/args
.\scripts\error-prone-capture.ps1 -Log build.log      # convert an existing build log
# Maven args starting with a dash need the end-of-parameters token:
.\scripts\error-prone-capture.ps1 --% compile -DskipTests
```

Afterwards collect as usual — the default file name already matches:

```bash
mvn io.github.ralfbattenfeld:maven-site-collector-plugin:<version>:collect
```

What the scripts do (the `.sh` and `.ps1` variants behave identically):

- Recognizes both the `maven-compiler-plugin` log format
  (`[WARNING] /abs/path/Foo.java:[9,19] [MissingOverride] message`) and the plain
  `javac` format (`/abs/path/Foo.java:9: error: [MissingOverride] message`); lines that
  match neither are ignored. Maven prints every compilation error twice (compilation
  section and failure summary) — duplicates are removed. Windows-style paths
  (`C:\...\Foo.java`) are accepted and normalized.
- Attributes each diagnostic to the module whose directory is the longest prefix of the
  reported absolute path, so findings land in the right module's `target/` even in
  multi-module reactors.
- Maps the log level to the severity (`[ERROR]` → High, `[WARNING]` → Medium,
  `[INFO]` → Low), removes stale `error-prone.xml` files from previous capture runs and
  keeps the captured build log at `target/error-prone-build.log`.
- Does not abort on a failing build — failing builds are exactly where Error Prone ERROR
  diagnostics are most important; the build's exit status is only reported.

The collector's Error Prone parser additionally understands **raw captured build logs on
their own**: a log file (with `[ERROR]`/`[WARNING]` prefixes, ANSI colors and even
Windows-style paths) can be pointed at via `errorProneFileName` without any conversion —
the scripts just make the per-module placement and cleanup convenient.

### Windows support

The plugin itself is pure Java and runs natively wherever Maven runs, including Windows:
the `collect` goal, all report parsers, the history file and the generated dashboard use
`java.io`/`java.nio` file APIs and platform-independent path handling. The only
OS-specific piece is the Error Prone capture script, for which a PowerShell port
(`scripts/error-prone-capture.ps1`) is shipped next to the bash script.

Plain-text report files captured on Windows are read tolerantly: CRLF line endings, a
UTF-8 byte order mark (as written by PowerShell's `Out-File`/`Tee-Object`) and
UTF-16LE/UTF-16BE files (the default redirection encoding of Windows PowerShell 5.1)
are detected and decoded automatically, so captured logs and `rat.txt`/`versions.txt`
reports work regardless of how they were captured.

### Which classic project reports are covered

The classic Maven *Project Reports* menu (as generated by the `commons-parent` site, e.g.
for commons-compress) contains: Changes, JIRA Report, Javadoc, Source Xref, Test Source
Xref, Surefire, RAT Report, japicmp, CPD, PMD and SpotBugs. Checkstyle is covered as well
because it is a standard quality report with a machine-readable result file.

All of these reports that write a **dedicated, machine-readable findings file** have a
parser in this plugin (the table above). The remaining ones — Changes, JIRA Report,
Javadoc, Source Xref and Test Source Xref — only produce decorated HTML pages without a
structured findings file, so there is nothing to parse; they stay part of the classic site
navigation rather than this findings dashboard.

On top of the classic menu, the collector also covers three frequently used report tools
with dedicated files: **JaCoCo** (code coverage), **taglist-maven-plugin** (TODO/FIXME
markers in the sources) and **versions-maven-plugin** (available dependency/plugin updates,
when written via `-Dversions.outputFile`).

The result is written to the project's reporting output directory (default `target/site`)
as `index.html`.

The page is an **app shell**: a full-width header (title, description, severity badges,
search and severity filters), a **left menu** (Overview, Findings trend and collapsible
**Project details** and **Tools** groups with one entry per tool/details section and its
findings count) and a **main part** that shows only the menu entry currently selected.
Each entry is a real anchor (`#view-<tool>`), so deep links and browser history keep
working; the legacy `#tool-<name>` anchors still route correctly. Both menu groups start
collapsed and expand only when their header is clicked — opening a view directly (deep
link, summary card or search jump) re-opens the group containing it automatically.

The page is **responsive**: it declares a mobile viewport, adapts its layout below a
700px breakpoint (the menu becomes a horizontally scrolling chip bar under the header,
cards stack, controls wrap, tables tighten) and keeps the trend charts readable on phones
by scrolling them horizontally instead of shrinking them.

### Project details

The left menu also carries a collapsible **Project details** group (collapsed by default,
expanded by clicking its header) with entries extracted directly from the root POM:

- **Modules** — the sub-modules declared in the root POM.
- **Team** — developers and contributors (name, id, email, organization, roles, timezone).
- **Licenses** — the project's licenses with links.
- **SCM** — connection and developer-connection URLs, the tag, and a copy-pasteable
  checkout command derived from a `scm:git:` / `scm:svn:` connection.
- **Issue management** — bug tracker system and URL.
- **CI management** — continuous-integration system and URL.
- **Mailing lists** — subscribe, post, unsubscribe and archive links.
- **Distribution management** — release/snapshot deployment repositories and the site
  deployment URL.

Sections the root POM does not define stay in the menu but show a short
"not defined" hint, so the menu is stable across projects.

### Customizing the page

The page can be customized through the plugin configuration:

- **Description:** the short line under the title. Set it with the `description`
  parameter; when unset it falls back to the root POM's `<description>`, and when
  neither exists the generic default subtitle is used.
- **Version:** the project version is shown statically as a badge next to the page
  title (the version of the project the collector runs on).
- **Menu links:** the `menuLinks` parameter adds links to the left menu (details
  below).
- **Auto-derived project links:** when enabled (the default, switch off with
  `<autoProjectLinks>false</autoProjectLinks>`), a **Project links** menu group is
  derived from the root POM: the project website (`<url>`), source repository
  (from the SCM connections, normalized to an `http(s)` URL), issue tracker, CI
  system and the first mailing list with an `http(s)` URL — each shown only when
  the POM defines it.

#### Configuring menu links

Menu links are configured through the `collect` goal's `menuLinks` parameter —
a list of `menuLink` entries in the plugin configuration of the project's POM:

```xml
<plugin>
  <groupId>io.github.ralfbattenfeld</groupId>
  <artifactId>maven-site-collector-plugin</artifactId>
  <executions>
    <execution>
      <id>collect-findings</id>
      <phase>verify</phase>
      <goals>
        <goal>collect</goal>
      </goals>
      <configuration>
        <menuLinks>
          <menuLink>
            <label>Apache Software Foundation</label>
            <url>https://www.apache.org/</url>
            <group>External</group>
          </menuLink>
          <menuLink>
            <label>Download</label>
            <url>https://commons.apache.org/proper/commons-lang/download_lang.cgi</url>
            <group>External</group>
            <icon>⬇</icon>
          </menuLink>
        </menuLinks>
      </configuration>
    </execution>
  </executions>
</plugin>
```

The per-link elements:

| Element    | Required | Meaning                                                                                                                                       |
|------------|----------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `label`    | yes      | Visible text of the menu entry (HTML-escaped, so markup in it is harmless).                                                                    |
| `url`      | yes      | Target URL — only `http://` and `https://` are rendered; anything else (e.g. `javascript:`) is skipped with a build warning.                   |
| `group`    | no       | Sidebar group name; links sharing a group are rendered together as one collapsible group. Default: `Links`.                                    |
| `position` | no       | `start` renders the group above the Overview entry, `end` (default) below the built-in menu groups (i.e. after "Project details").             |
| `icon`     | no       | Optional small marker in front of the label — an emoji or a letter, no icon-font dependency needed.                                            |

How they are rendered:

- Each link group appears as a **collapsible sidebar group**, collapsed by default —
  the same accordion behavior as "Tools" and "Project details".
- Each entry is an external link: it opens in a **new tab**
  (`target="_blank" rel="noopener"`), with a small external-link marker (↗) at
  the right edge and the optional icon in front of the label.
- Groups are ordered by first occurrence; links with the same `group` name stay
  together regardless of where they appear in the list.
- On mobile widths the entries show up in the horizontal chip bar automatically.
- Since the parameters have no `-D` user-property bindings, menu links can only
  be set via the POM `<configuration>`, not on the command line.

### Appearance flavors

The **Appearance** selector in the header switches between four flavors — **Light**,
**Dark**, **Darcula dark** and **Darcula light** (IntelliJ-inspired palettes). The choice
is stored in the browser's `localStorage` and applied before the first paint; visitors
without a stored choice follow the operating system's dark/light preference. All flavors
are pure CSS variable palettes — the page stays fully self-contained.

### Browsing the findings

The dashboard keeps large result sets readable without any server-side behaviour:

- **Menu-driven views:** the left menu selects what the main part shows — an **Overview**
  with one summary card per tool (severity breakdown and sparkline), the **Findings
  trend** charts, and one view per tool with its findings table. Clicking a summary card
  opens that tool's view.
- **Paging:** every findings table is paginated with a selectable page size of
  **10** (default), **50**, **100** or **All**, with previous/next buttons and a
  "Showing x–y of z" indicator.
- **Sorting and column filters:** every column header (Severity, Module, File, Line,
  Rule, Message) is a sort button — click to sort ascending, click again to flip the
  direction; the Severity column sorts by severity rank and the Line column
  numerically. Below each header sits a per-column filter input; all inputs combine
  with each other and with the filters below.
- **Export:** every table has **CSV**, **JSON** and **XML** export buttons. The
  download contains exactly the rows matching the current filters (search, severity
  chips and column inputs) in the current sort order — across all pages, not just the
  visible one.
- Paging combines with the free-text **search**, the severity filter chips and the
  column filters: all filters apply first, and the pager then pages through the
  matches.

## Usage

Run the goal directly after the analysis tools have produced their reports, e.g.:

```bash
mvn verify io.github.ralfbattenfeld:maven-site-collector-plugin:0.1.0-SNAPSHOT:collect
```

Make sure PMD / SpotBugs / Checkstyle are bound to a phase **earlier** than the collector
runs (for example `verify`), so their report files already exist.

You can also bind the goal to the lifecycle in your `pom.xml`:

```xml
<build>
  <plugins>
    <plugin>
      <groupId>io.github.ralfbattenfeld</groupId>
      <artifactId>maven-site-collector-plugin</artifactId>
      <version>0.1.0-SNAPSHOT</version>
      <executions>
        <execution>
          <phase>verify</phase>
          <goals>
            <goal>collect</goal>
          </goals>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

## Configuration

All parameters are optional; the defaults match the tools' own output.

| Parameter              | Default                          | Description                                             |
|------------------------|----------------------------------|---------------------------------------------------------|
| `outputDirectory`      | reporting output (`target/site`) | Directory the dashboard is written to.         |
| `outputName`           | `index`                          | File name without the `.html` extension.                |
| `title`                | `<project name> – Findings`      | Page title.                                             |
| `description`          | root POM `<description>`         | Short description under the page title (default subtitle when unset). |
| `menuLinks`            | (none)                           | Additional sidebar menu links (label, url, group, position, icon). |
| `autoProjectLinks`     | `true`                           | Derive a "Project links" menu group from the root POM (website, SCM, issues, CI, mailing lists). |
| `pmdFileName`          | `pmd.xml`                        | PMD report file name inside each module's build dir.    |
| `spotBugsFileName`     | `spotbugsXml.xml`                | SpotBugs report file name (also tries `findbugsXml.xml`). |
| `checkstyleFileName`   | `checkstyle-result.xml`          | Checkstyle report file name.                            |
| `errorProneFileName`   | `error-prone.xml`                | Error Prone report file name (read only if it exists — see *Collecting Error Prone findings*). |
| `surefireReportDirName`| `surefire-reports`               | Surefire reports directory inside each module's build dir. |
| `cpdFileName`          | `cpd.xml`                        | PMD Copy-Paste Detector report file name.               |
| `japicmpFileName`      | `japicmp/japicmp.xml`            | japicmp report file name, relative to the build dir.    |
| `ratFileName`          | `rat.txt`                        | Apache RAT license report file name.                    |
| `jacocoFileName`       | `site/jacoco/jacoco.xml`         | JaCoCo coverage report, relative to the build dir.      |
| `taglistFileName`      | `taglist/taglist.xml`            | taglist report file name, relative to the build dir.    |
| `versionsFileName`     | `versions.txt`                   | Versions update list (read only if it exists).          |
| `historyFile`          | `.mvn/findings-history.json`     | Findings history file, relative to the project root.    |
| `historyRetention`     | `200`                            | Max recent snapshots kept (≤ 0 keeps all); release snapshots are always kept too. |
| `historyMode`          | `append`                         | How the build writes into the history: `append`, `release-only`, `read-only` or `off` (see below). |
| `historyMaxDeltaPercent` | `0` (disabled)                 | Warn when the findings total changes by more than this percent versus the newest stored snapshot. |

Example with custom file names:

```xml
<configuration>
  <spotBugsFileName>spotbugsXml.xml</spotBugsFileName>
  <errorProneFileName>error-prone.txt</errorProneFileName>
</configuration>
```

## Findings history and trends

Every `collect` run merges one **snapshot** (timestamp, project coordinates, project
version, release flag, modules scanned, the tools that actually reported, and the
per-tool totals with their severity breakdown) into a JSON history file — by default
`.mvn/findings-history.json` in the project root. The file deliberately lives **outside**
`target/`, so it survives `mvn clean`; **commit it to your repository** to share the trend
data across the whole team and CI — ideally in its own commit, so every trend change is a
reviewable diff.

The trend charts live in their own view, selected via the **Findings trend** entry in the
left menu.

The dashboard embeds the history and draws the trend charts itself with hand-rolled inline
SVG — no chart library, no network access, the page stays fully self-contained:

- a **Findings per tool** line chart (one line per tool with findings),
- a **Severity trend** chart (High/Medium/Low/Info totals over time),
- a sparkline on every tool summary card.

A selector above the charts switches between **All builds** and **Releases & tags**: a
snapshot counts as a release when its project version is not a `-SNAPSHOT`, which covers
release builds and builds of tagged commits.

### Controlling the history merge

A snapshot is only merged into the history after a set of checks, so the trend cannot be
polluted by repeated runs, foreign projects or broken data:

- **Dedup:** a run that repeats the newest stored snapshot (same timestamp, version and
  per-tool results — e.g. two `collect` executions in one build) does not add a second
  point.
- **Scope:** each snapshot records its `groupId:artifactId`. A history file that belongs
  to a different project is left untouched instead of merging two trends into one line.
- **Invariants:** a snapshot whose severity breakdown does not sum up to its total, or
  with negative counts, is dropped with a warning and never written.
- **Ordering:** snapshots are inserted in timestamp order, so an out-of-order clock or a
  cherry-picked branch lands at its chronological position.
- **Honest partial builds:** the snapshot records which tools actually produced a report
  file. The trend charts draw a **gap** for a tool that did not run instead of dipping to
  zero (the fake "all findings fixed" drop).
- **Delta guard:** with `historyMaxDeltaPercent` greater than zero, the collector warns
  when the findings total changes by more than the configured percentage versus the
  newest stored snapshot — the classic sign of a broken parser or a partial build. The
  merge still happens; the warning tells you to verify before committing.

Retention keeps the most recent `historyRetention` snapshots **plus all release
snapshots** — release builds are the expensive-to-recreate data points and are never
trimmed away.

The `historyMode` parameter controls the merge as a human valve:

| Mode           | Behavior                                                                  |
|----------------|---------------------------------------------------------------------------|
| `append`       | default — merge the snapshot after the checks above.                      |
| `release-only` | only append snapshots of release builds (non-`-SNAPSHOT` versions), keeping a clean release timeline. |
| `read-only`    | render the trend charts from the stored snapshots but never modify the file (safe for exploratory runs). |
| `off`          | skip the history entirely.                                                |

An unknown mode falls back to `append` with a warning.

### Recovery and robustness

The history file is written **atomically** (a temporary file moved into place), so an
interrupted build cannot leave a half-written file behind. If the file turns out to be
unreadable, it is moved aside to `findings-history.json.bak` **before** a new history is
started — the data stays recoverable. To deliberately reset a history, delete the file
(or the `.bak`); to roll back, restore it from git.

A broken or unwritable history file only produces a build warning — the collector never
fails the build because of the history.

## Building

```bash
mvn verify
```

This compiles the plugin, runs the unit tests, and produces the plugin descriptor
(`META-INF/maven/plugin.xml`) inside the plugin jar.