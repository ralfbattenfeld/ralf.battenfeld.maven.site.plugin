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

class VersionsReportParserTest {

    @TempDir
    Path tempDir;

    /**
     * Content captured from a real {@code versions.outputFile} written by
     * {@code versions-maven-plugin} 2.19.1 for the dependency, plugin and
     * parent update display goals.
     */
    @Test
    void reportsAllUpdateEntries() throws Exception {
        Path report = tempDir.resolve("versions.txt");
        Files.writeString(report, """

                The following dependencies in Dependencies have newer versions:
                  org.apache.commons:commons-lang3 .................... 3.12.0 -> 3.22.0

                The following dependencies in Plugin Dependencies have newer versions:
                  org.apache.maven.shared:maven-shared-utils ............ 3.4.2 -> 3.5.0

                The following dependencies in Dependency Management have newer versions:
                  org.apache.commons:commons-io ................ 2.11.0 -> 2.20.0

                The parent project has a newer version:
                  demo:parent .............................. 1.0 -> 1.1

                The following plugin updates are available:
                  maven-compiler-plugin ............................ 3.10.1 -> 3.16.0

                All plugins have a version specified.

                Require Maven 3.9.0 to use the following plugin updates:
                  org.codehaus.mojo:taglist-maven-plugin ...................... 3.3.1

                Require Maven 4.0.0-beta-3 to use the following plugin updates:
                  maven-compiler-plugin ...................... 3.10.1 -> 4.0.0-beta-1
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "versions-module");
        List<Finding> findings = new VersionsReportParser().parse(report.toFile(), project);

        assertEquals(7, findings.size());

        Finding dependency = findings.get(0);
        assertEquals(Tool.VERSIONS, dependency.getTool());
        assertEquals("versions-module", dependency.getModule());
        assertEquals("org.apache.commons:commons-lang3", dependency.getFile());
        assertEquals("dependency-update", dependency.getRule());
        assertEquals("Newer version available: 3.12.0 -> 3.22.0.", dependency.getMessage());
        assertEquals(Severity.MEDIUM, dependency.getSeverity());

        assertEquals("plugin-dependency-update", findings.get(1).getRule());
        assertEquals("org.apache.maven.shared:maven-shared-utils", findings.get(1).getFile());

        assertEquals("dependency-management-update", findings.get(2).getRule());

        assertEquals("parent-update", findings.get(3).getRule());
        assertEquals("demo:parent", findings.get(3).getFile());

        Finding plugin = findings.get(4);
        assertEquals("plugin-update", plugin.getRule());
        assertEquals("maven-compiler-plugin", plugin.getFile());

        // A "Require Maven" entry without an arrow: the configured version itself
        // already requires the newer Maven.
        Finding configured = findings.get(5);
        assertEquals("maven-requirement", configured.getRule());
        assertEquals("org.codehaus.mojo:taglist-maven-plugin", configured.getFile());
        assertEquals("Configured version 3.3.1 requires Maven 3.9.0.", configured.getMessage());
        assertEquals(Severity.INFO, configured.getSeverity());

        Finding gated = findings.get(6);
        assertEquals("maven-requirement", gated.getRule());
        assertEquals("Update 3.10.1 -> 4.0.0-beta-1 requires Maven 4.0.0-beta-3.", gated.getMessage());
        assertEquals(Severity.INFO, gated.getSeverity());
    }

    @Test
    void reportWithoutUpdatesMeansNoFindings() throws Exception {
        Path report = tempDir.resolve("versions.txt");
        Files.writeString(report, """

                All plugins with a version specified are using the latest versions.

                All plugins have a version specified.
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "versions-module");
        List<Finding> findings = new VersionsReportParser().parse(report.toFile(), project);

        assertTrue(findings.isEmpty());
    }
}