package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

class JacocoReportParserTest {

    @TempDir
    Path tempDir;

    /**
     * Structurally identical to a real {@code jacoco.xml} produced by
     * {@code jacoco-maven-plugin} 0.8.13 (shortened to one package): the
     * {@code Calc} class has 2 covered and 2 missed lines, i.e. 50% coverage,
     * while {@code Covered} is fully covered.
     */
    @Test
    void reportsPartiallyCoveredClassesOnly() throws Exception {
        Path report = tempDir.resolve("jacoco.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>\
                <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">\
                <report name="jacoco-proj"><sessioninfo id="host" start="1" dump="2"/>
                <package name="demo">
                  <class name="demo/Calc" sourcefilename="Calc.java">
                    <method name="&lt;init&gt;" desc="()V" line="3">
                      <counter type="INSTRUCTION" missed="0" covered="3"/>
                      <counter type="LINE" missed="0" covered="1"/>
                    </method>
                    <method name="sub" desc="(II)I" line="5">
                      <counter type="INSTRUCTION" missed="4" covered="0"/>
                      <counter type="LINE" missed="1" covered="0"/>
                    </method>
                    <counter type="INSTRUCTION" missed="8" covered="7"/>
                    <counter type="LINE" missed="2" covered="2"/>
                    <counter type="CLASS" missed="0" covered="1"/>
                  </class>
                  <class name="demo/Covered" sourcefilename="Covered.java">
                    <counter type="LINE" missed="0" covered="5"/>
                  </class>
                  <sourcefile name="Calc.java">
                    <line nr="3" mi="0" ci="3" mb="0" cb="0"/>
                    <counter type="LINE" missed="2" covered="2"/>
                  </sourcefile>
                  <counter type="LINE" missed="2" covered="7"/>
                </package>
                <counter type="LINE" missed="2" covered="7"/>
                </report>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "jacoco-module");
        List<Finding> findings = new JacocoReportParser().parse(report.toFile(), project);

        // Only the partially covered class is reported; the fully covered one is not.
        assertEquals(1, findings.size());

        Finding finding = findings.get(0);
        assertEquals(Tool.JACOCO, finding.getTool());
        assertEquals("jacoco-module", finding.getModule());
        assertEquals("demo/Calc.java", finding.getFile());
        assertEquals("line-coverage", finding.getRule());
        assertEquals("line coverage: 50% (2 of 4 lines covered)", finding.getMessage());
        // 50% line coverage is the HIGH/MEDIUM boundary: 50% is MEDIUM.
        assertEquals(Severity.MEDIUM, finding.getSeverity());
    }

    @Test
    void mapsCoveragePercentageToSeverity() {
        assertEquals(Severity.HIGH, JacocoReportParser.mapSeverity(0));
        assertEquals(Severity.HIGH, JacocoReportParser.mapSeverity(49));
        assertEquals(Severity.MEDIUM, JacocoReportParser.mapSeverity(50));
        assertEquals(Severity.MEDIUM, JacocoReportParser.mapSeverity(79));
        assertEquals(Severity.LOW, JacocoReportParser.mapSeverity(80));
        assertEquals(Severity.LOW, JacocoReportParser.mapSeverity(99));
    }

    @Test
    void fullyCoveredReportMeansNoFindings() throws Exception {
        Path report = tempDir.resolve("jacoco.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <report name="clean"><package name="demo">
                  <class name="demo/Ok" sourcefilename="Ok.java">
                    <counter type="LINE" missed="0" covered="9"/>
                  </class>
                </package></report>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "jacoco-module");
        List<Finding> findings = new JacocoReportParser().parse(report.toFile(), project);

        assertTrue(findings.isEmpty());
    }

    @Test
    void fallsBackToClassNameWithoutSourceFile() {
        assertEquals("demo.Inner", JacocoReportParser.displayFile("demo", null, "demo/Inner"));
        assertEquals("Foo.java", JacocoReportParser.displayFile("", "Foo.java", "demo/Foo"));
    }
}