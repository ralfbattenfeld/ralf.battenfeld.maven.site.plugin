# Maven Site Collector extension

A **Junie / Claude Code extension** (plugin) for developing the
[maven-site-collector-plugin](https://github.com/ralfbattenfeld/ralf.battenfeld.maven.site.plugin) — the
Maven plugin whose `collect` goal parses the findings of quality tools (PMD, SpotBugs, Checkstyle, Error
Prone, Surefire, CPD, japicmp, RAT, JaCoCo, Taglist, Versions) and renders a single self-contained HTML
dashboard with trend history.

The parent repository doubles as the extension marketplace, so the extension installs straight from GitHub.

## What it contains

| Component | Path | What it does |
| --- | --- | --- |
| Skill | `skills/maven-site-collector/SKILL.md` | The development workflow: the three typical tasks (new tool, dashboard change, history/trend change), the conventions the codebase enforces (normalized severity, module-relative paths, never-fail semantics, self-contained HTML), and the pitfalls. |
| Skill reference | `skills/maven-site-collector/references/architecture.md` | The data flow of the `collect` goal, the class map, and what is generated per tool automatically versus what needs code. |
| Skill reference | `skills/maven-site-collector/references/adding-a-parser.md` | The step-by-step checklist for adding a new quality tool: enum constant, parameters, parser class, unit test, README rows, smoke test. |
| Command | `commands/add-report-parser.md` | `/add-report-parser <tool>` — adds support for a new quality tool end to end. |

The skill covers **developing the plugin** (its own repository); the consumer-facing usage — binding the
`collect` goal into a project — is documented in the repository README.

## Install

From any project (normally a checkout of the plugin itself), in Junie CLI (or Claude Code, which uses the
same marketplace format):

```text
/extensions marketplace add ralfbattenfeld/ralf.battenfeld.maven.site.plugin
/extensions install maven-site-collector
```

Or from a local checkout:

```text
/extensions marketplace add /path/to/ralf.battenfeld.maven.site.plugin
/extensions install maven-site-collector
```

Choose **project scope** (recorded in `.junie/extensions.json`, committable for the team) or **user scope**
(recorded in `~/.junie/extensions/extensions.json`) when prompted. Installed extensions are available in the
running session — no restart. Note that git/URL marketplaces do not auto-update: after a new version of the
extension is pushed, run `/extensions update maven-site-collector`.

## Use

```text
/add-report-parser javancss
```

Or ask in plain language, e.g. *"How does the collect goal work?"* or *"Add support for the SpotBugs
findbugsXml legacy format"* — the skill's description triggers on it.

## Maintaining the extension

Unlike the bootable-test extension in the
[bootable-test-extensions repository](https://github.com/ralfbattenfeld/bootable-test-extensions), this
skill has a **single copy**: it lives inside the extension and describes the plugin of this same repository,
so recipe and code change together — there is no second copy to keep in sync. When the plugin's architecture
changes (new registration point, new convention), update `skills/maven-site-collector/` in the same change,
and bump the version in `.claude-plugin/plugin.json` when the packaged content changes.