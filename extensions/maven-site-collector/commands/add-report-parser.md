---
description: Adds support for a new quality tool to the maven-site-collector plugin — enum constant, parameters, report parser, unit test and README rows — following the skill's parser checklist.
allowPromptArgument: true
---

Read `${CLAUDE_PLUGIN_ROOT}/skills/maven-site-collector/SKILL.md` and follow it, using
`references/adding-a-parser.md` (next to the SKILL.md) as the step-by-step checklist for the tool
described below.

Target tool: $prompt

Work through the checklist in order: find out how the tool writes its report (default file, format,
severity scale, rule identifiers, any extra wiring it needs), then the `Tool` enum constant, the
`@Parameter` / `locateReportFile` / `createParsers` touch points in `MavenSiteCollector`, the
`<Tool>ReportParser` extending `AbstractReportParser`, the unit test following `CheckstyleReportParserTest`
(`ParserTestSupport` + `@TempDir` + inline sample report), `mvn verify` green, and the two README table
rows. Obey the conventions and pitfalls in the SKILL.md — in particular: normalized severity, module-relative
paths, a missing report never fails the build, and no renderer change for a standard tool.