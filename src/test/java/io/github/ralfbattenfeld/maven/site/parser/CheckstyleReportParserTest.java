package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class CheckstyleReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesViolationsAndRelativizesPaths() throws Exception {
        String sourceFile = tempDir.resolve("src/main/java/Foo.java").toString();
        Path report = tempDir.resolve("checkstyle-result.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <checkstyle version="10.12.0">
                  <file name="%s">
                    <error line="10" column="5" severity="error" message="Unused import - java.util.List"
                           source="com.puppycrawl.tools.checkstyle.checks.imports.UnusedImportsCheck$CheckOption"/>
                    <error line="42" column="81" severity="warning" message="Line is longer than 80 characters"
                           source="com.puppycrawl.tools.checkstyle.checks.sizes.LineLengthCheck"/>
                  </file>
                </checkstyle>
                """.formatted(sourceFile.replace("\\", "/")));

        MavenProject project = ParserTestSupport.project(tempDir, "checkstyle-module");
        List<Finding> findings = new CheckstyleReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding first = findings.get(0);
        assertEquals(Tool.CHECKSTYLE, first.getTool());
        assertEquals("checkstyle-module", first.getModule());
        assertEquals("src/main/java/Foo.java", first.getFile());
        assertEquals(10, first.getLine());
        assertEquals(5, first.getColumn());
        assertEquals(Severity.HIGH, first.getSeverity());
        assertEquals("UnusedImports", first.getRule());
        assertEquals("Unused import - java.util.List", first.getMessage());

        Finding second = findings.get(1);
        assertEquals(Severity.MEDIUM, second.getSeverity());
        assertEquals("LineLength", second.getRule());
        assertNotNull(second.getMessage());
    }

    @Test
    void mapsSeverityLabels() {
        assertEquals(Severity.HIGH, CheckstyleReportParser.mapSeverity("error"));
        assertEquals(Severity.MEDIUM, CheckstyleReportParser.mapSeverity("warning"));
        assertEquals(Severity.LOW, CheckstyleReportParser.mapSeverity("info"));
        assertEquals(Severity.UNKNOWN, CheckstyleReportParser.mapSeverity("something-else"));
        assertEquals(Severity.UNKNOWN, CheckstyleReportParser.mapSeverity(null));
    }

    @Test
    void derivesShortRuleNames() {
        assertEquals("UnusedImports", CheckstyleReportParser.deriveRule(
                "com.puppycrawl.tools.checkstyle.checks.imports.UnusedImportsCheck$CheckOption"));
        assertEquals("LineLength", CheckstyleReportParser.deriveRule(
                "com.puppycrawl.tools.checkstyle.checks.sizes.LineLengthCheck"));
        assertEquals(null, CheckstyleReportParser.deriveRule(null));
    }

    @Test
    void returnsEmptyListForReportWithoutFiles() throws Exception {
        Path report = tempDir.resolve("empty.xml");
        Files.writeString(report, "<?xml version=\"1.0\" encoding=\"UTF-8\"?><checkstyle version=\"10.0\"/>");

        MavenProject project = ParserTestSupport.project(tempDir, "m");
        List<Finding> findings = new CheckstyleReportParser().parse(report.toFile(), project);
        assertEquals(0, findings.size());
    }
}