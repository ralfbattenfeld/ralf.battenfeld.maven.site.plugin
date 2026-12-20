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

class ErrorProneReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesXmlFindings() throws Exception {
        Path report = tempDir.resolve("error-prone.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <error-prone>
                  <finding file="src/main/java/Foo.java" line="12" column="5" check="MissingOverride"
                           severity="warning" message="Method does not override a supertype method"/>
                  <finding file="src/main/java/Bar.java" line="30" check="StrictUnusedVariable"
                           severity="error" message="Unused variable: x"/>
                </error-prone>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding first = findings.get(0);
        assertEquals(Tool.ERROR_PRONE, first.getTool());
        assertEquals("ep-module", first.getModule());
        assertEquals("src/main/java/Foo.java", first.getFile());
        assertEquals(12, first.getLine());
        assertEquals(5, first.getColumn());
        assertEquals("MissingOverride", first.getRule());
        assertEquals(Severity.MEDIUM, first.getSeverity());

        Finding second = findings.get(1);
        assertEquals("StrictUnusedVariable", second.getRule());
        assertEquals(Severity.HIGH, second.getSeverity());
    }

    @Test
    void parsesPlainTextJavacDiagnostics() throws Exception {
        Path report = tempDir.resolve("error-prone.txt");
        Files.writeString(report, """
                src/main/java/Foo.java:12: warning: [MissingOverride] method does not override a supertype method
                src/main/java/Bar.java:30: error: [StrictUnusedVariable] unused variable: x
                [INFO] some unrelated build log line that must be ignored
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding first = findings.get(0);
        assertEquals("src/main/java/Foo.java", first.getFile());
        assertEquals(12, first.getLine());
        assertEquals("MissingOverride", first.getRule());
        assertEquals(Severity.MEDIUM, first.getSeverity());
        assertEquals("method does not override a supertype method", first.getMessage());

        Finding second = findings.get(1);
        assertEquals(Severity.HIGH, second.getSeverity());
        assertEquals("StrictUnusedVariable", second.getRule());
    }

    @Test
    void returnsEmptyForBlankFile() throws Exception {
        Path report = tempDir.resolve("error-prone.xml");
        Files.writeString(report, "   \n  ");

        MavenProject project = ParserTestSupport.project(tempDir, "m");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);
        assertEquals(0, findings.size());
    }

    @Test
    void mapsSeverityKeywords() {
        assertEquals(Severity.HIGH, ErrorProneReportParser.mapSeverity("error"));
        assertEquals(Severity.HIGH, ErrorProneReportParser.mapSeverity("MUST_FIX"));
        assertEquals(Severity.MEDIUM, ErrorProneReportParser.mapSeverity("warning"));
        assertEquals(Severity.MEDIUM, ErrorProneReportParser.mapSeverity("suggestion"));
        assertEquals(Severity.LOW, ErrorProneReportParser.mapSeverity("note"));
        assertEquals(Severity.UNKNOWN, ErrorProneReportParser.mapSeverity(null));
        assertEquals(Severity.UNKNOWN, ErrorProneReportParser.mapSeverity("weird"));
    }
}