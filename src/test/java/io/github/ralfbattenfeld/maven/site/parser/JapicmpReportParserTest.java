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

class JapicmpReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesCompatibleAndIncompatibleChanges() throws Exception {
        Path report = tempDir.resolve("japicmp.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <japicmp oldVersion="1.0.0" newVersion="1.1.0-SNAPSHOT">
                  <classes>
                    <class fullyQualifiedName="org.example.Foo" binaryCompatible="true"
                           sourceCompatible="true" changeStatus="CHANGED">
                      <compatibilityChanges>
                        <compatibilityChange type="METHOD_ADDED_TO_PUBLIC_CLASS"
                                             binaryCompatible="true" sourceCompatible="true"/>
                      </compatibilityChanges>
                      <methods>
                        <method name="bar" binaryCompatible="false" sourceCompatible="true"
                                changeStatus="CHANGED">
                          <compatibilityChanges>
                            <compatibilityChange type="METHOD_REMOVED"
                                                 binaryCompatible="false" sourceCompatible="true"/>
                          </compatibilityChanges>
                        </method>
                      </methods>
                    </class>
                  </classes>
                </japicmp>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "japicmp-module");
        List<Finding> findings = new JapicmpReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding compatible = findings.get(0);
        assertEquals(Tool.JAPICMP, compatible.getTool());
        assertEquals("japicmp-module", compatible.getModule());
        assertEquals(Severity.INFO, compatible.getSeverity());
        assertEquals("METHOD_ADDED_TO_PUBLIC_CLASS", compatible.getRule());
        assertTrue(compatible.getMessage().contains("org.example.Foo"));
        assertTrue(compatible.getMessage().contains("source compatible: yes"));
        assertTrue(compatible.getMessage().contains("binary compatible: yes"));

        Finding incompatible = findings.get(1);
        assertEquals(Severity.HIGH, incompatible.getSeverity());
        assertEquals("METHOD_REMOVED", incompatible.getRule());
        assertTrue(incompatible.getMessage().contains("org.example.Foo#bar"));
        assertTrue(incompatible.getMessage().contains("binary compatible: NO"));
    }

    @Test
    void classLevelChangeWithoutMember() throws Exception {
        Path report = tempDir.resolve("japicmp.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <japicmp oldVersion="1.0.0" newVersion="1.1.0">
                  <classes>
                    <class fullyQualifiedName="org.example.Gone" binaryCompatible="false"
                           sourceCompatible="false" changeStatus="REMOVED">
                      <compatibilityChanges>
                        <compatibilityChange type="CLASS_REMOVED"
                                             binaryCompatible="false" sourceCompatible="false"/>
                      </compatibilityChanges>
                    </class>
                  </classes>
                </japicmp>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "japicmp-module");
        List<Finding> findings = new JapicmpReportParser().parse(report.toFile(), project);

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(Severity.HIGH, finding.getSeverity());
        assertTrue(finding.getMessage().startsWith("CLASS_REMOVED in org.example.Gone"));
        assertTrue(finding.getMessage().contains("binary compatible: NO"));
    }
}