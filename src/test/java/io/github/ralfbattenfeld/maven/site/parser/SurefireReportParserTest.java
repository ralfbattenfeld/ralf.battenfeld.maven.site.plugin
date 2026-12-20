package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class SurefireReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesFailureErrorAndSkippedTestCases() throws Exception {
        Path reports = Files.createDirectory(tempDir.resolve("surefire-reports"));
        Files.writeString(reports.resolve("TEST-org.example.FooTest.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="org.example.FooTest" time="0.5" tests="4" errors="1" skipped="1" failures="1">
                  <testcase name="passes" classname="org.example.FooTest" time="0.1"/>
                  <testcase name="fails" classname="org.example.FooTest" time="0.2">
                    <failure message="expected: true but was: false"
                             type="org.opentest4j.AssertionFailedError">stack trace text</failure>
                  </testcase>
                  <testcase name="errors" classname="org.example.FooTest" time="0.1">
                    <error message="boom" type="java.lang.IllegalStateException"/>
                  </testcase>
                  <testcase name="skipped" classname="org.example.FooTest" time="0">
                    <skipped/>
                  </testcase>
                </testsuite>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "surefire-module");
        List<Finding> findings = new SurefireReportParser().parse(reports.toFile(), project);

        assertEquals(3, findings.size());

        Finding failure = findings.get(0);
        assertEquals(Tool.SUREFIRE, failure.getTool());
        assertEquals("surefire-module", failure.getModule());
        assertEquals(Severity.HIGH, failure.getSeverity());
        assertEquals("FooTest", failure.getRule());
        assertEquals("fails: expected: true but was: false", failure.getMessage());
        assertNull(failure.getFile());

        Finding error = findings.get(1);
        assertEquals(Severity.HIGH, error.getSeverity());
        assertEquals("errors: boom", error.getMessage());

        Finding skipped = findings.get(2);
        assertEquals(Severity.INFO, skipped.getSeverity());
        assertEquals("skipped", skipped.getMessage());
    }

    @Test
    void passesWhenOnlyPassingTestCases() throws Exception {
        Path reports = Files.createDirectory(tempDir.resolve("surefire-reports"));
        Files.writeString(reports.resolve("TEST-org.example.OkTest.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="org.example.OkTest" tests="2" errors="0" skipped="0" failures="0">
                  <testcase name="one" classname="org.example.OkTest" time="0.1"/>
                  <testcase name="two" classname="org.example.OkTest" time="0.1"/>
                </testsuite>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "surefire-module");
        List<Finding> findings = new SurefireReportParser().parse(reports.toFile(), project);

        assertTrue(findings.isEmpty());
    }

    @Test
    void mapsOutcomeToSeverity() {
        assertEquals(Severity.HIGH, SurefireReportParser.mapOutcome("failure"));
        assertEquals(Severity.HIGH, SurefireReportParser.mapOutcome("error"));
        assertEquals(Severity.INFO, SurefireReportParser.mapOutcome("skipped"));
        assertEquals(Severity.UNKNOWN, SurefireReportParser.mapOutcome("whatever"));
    }

    @Test
    void reducesClassNameToSimpleName() {
        assertEquals("FooTest", SurefireReportParser.simpleClassName("org.example.FooTest"));
        assertEquals("FooTest", SurefireReportParser.simpleClassName("FooTest"));
        assertNull(SurefireReportParser.simpleClassName(null));
    }
}