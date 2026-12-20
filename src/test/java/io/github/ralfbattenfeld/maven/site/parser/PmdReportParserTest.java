package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class PmdReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesViolationsWithNamespace() throws Exception {
        String sourceFile = tempDir.resolve("src/main/java/Foo.java").toString();
        Path report = tempDir.resolve("pmd.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <pmd xmlns="http://pmd.sourceforge.net/report/2.0.0" version="6.55.0"
                     timestamp="2024-01-01T00:00:00">
                  <file name="%s">
                    <violation beginline="10" endline="10" begincolumn="8" endcolumn="12"
                               rule="UnusedLocalVariable" ruleset="Best Practices" priority="3">
                      Avoid unused local variables such as 'x'.
                    </violation>
                    <violation beginline="20" begincolumn="4" rule="EmptyCatchBlock"
                               ruleset="Error Prone" priority="1">
                      Avoid empty catch blocks.
                    </violation>
                  </file>
                </pmd>
                """.formatted(sourceFile.replace("\\", "/")));

        MavenProject project = ParserTestSupport.project(tempDir, "pmd-module");
        List<Finding> findings = new PmdReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding first = findings.get(0);
        assertEquals(Tool.PMD, first.getTool());
        assertEquals("pmd-module", first.getModule());
        assertEquals("src/main/java/Foo.java", first.getFile());
        assertEquals(10, first.getLine());
        assertEquals(8, first.getColumn());
        assertEquals("UnusedLocalVariable (Best Practices)", first.getRule());
        assertEquals(Severity.MEDIUM, first.getSeverity());
        assertEquals("Avoid unused local variables such as 'x'.", first.getMessage());

        Finding second = findings.get(1);
        assertEquals(Severity.HIGH, second.getSeverity());
        assertEquals("EmptyCatchBlock (Error Prone)", second.getRule());
    }

    @Test
    void mapsPriorityToSeverity() {
        assertEquals(Severity.HIGH, PmdReportParser.mapPriority(1));
        assertEquals(Severity.HIGH, PmdReportParser.mapPriority(2));
        assertEquals(Severity.MEDIUM, PmdReportParser.mapPriority(3));
        assertEquals(Severity.LOW, PmdReportParser.mapPriority(4));
        assertEquals(Severity.LOW, PmdReportParser.mapPriority(5));
        assertEquals(Severity.UNKNOWN, PmdReportParser.mapPriority(0));
    }

    @Test
    void buildsRuleLabel() {
        assertEquals("Rule (Set)", PmdReportParser.ruleLabel("Rule", "Set"));
        assertEquals("Rule", PmdReportParser.ruleLabel("Rule", null));
        assertEquals("Set", PmdReportParser.ruleLabel(null, "Set"));
        assertEquals(null, PmdReportParser.ruleLabel(null, null));
    }
}