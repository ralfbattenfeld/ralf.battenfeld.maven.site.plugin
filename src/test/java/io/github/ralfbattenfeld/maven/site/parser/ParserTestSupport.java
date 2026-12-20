package io.github.ralfbattenfeld.maven.site.parser;

import java.nio.file.Path;

import org.apache.maven.model.Model;
import org.apache.maven.project.MavenProject;

/**
 * Builds minimal {@link MavenProject} instances for parser unit tests.
 */
final class ParserTestSupport {

    private ParserTestSupport() {
        // utility class
    }

    /**
     * Creates a project whose base directory is {@code baseDir} and whose display
     * name is {@code name}.
     */
    static MavenProject project(Path baseDir, String name) {
        Model model = new Model();
        model.setName(name);
        MavenProject project = new MavenProject(model);
        project.setFile(baseDir.resolve("pom.xml").toFile());
        return project;
    }
}