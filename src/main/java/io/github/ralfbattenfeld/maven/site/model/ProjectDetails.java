src/main/java/io/github/ralfbattenfeld/maven/site/model/ProjectDetails.javapackage io.github.ralfbattenfeld.maven.site.model;

import java.util.List;

/**
 * The root POM details shown by the dashboard's "Project details" menu: the
 * declared sub-modules, developers and contributors, licensing, source code
 * management, issue management, CI management, mailing lists and the artifact
 * deployment repositories — all extracted from the root project's Maven model
 * (its effective POM).
 *
 * <p>All lists and optional elements may be empty or {@code null}-free: the
 * model is normalized so the renderer never has to deal with absent values,
 * it only checks whether a section carries any data at all.</p>
 */
public record ProjectDetails(
        List<String> modules,
        List<Developer> developers,
        List<Developer> contributors,
        List<License> licenses,
        Scm scm,
        IssueManagement issueManagement,
        CiManagement ciManagement,
        List<MailingList> mailingLists,
        DistributionManagement distributionManagement) {

    /** A {@code <developer>} or {@code <contributor>} entry of the POM. */
    public record Developer(String id, String name, String email, String url, String organization, String roles,
            String timezone) {
    }

    /** A {@code <license>} entry of the POM. */
    public record License(String name, String url, String distribution, String comments) {
    }

    /** The {@code <scm>} section: connection URLs and the tag used. */
    public record Scm(String connection, String developerConnection, String tag) {
    }

    /** The {@code <issueManagement>} section: tracker system and URL. */
    public record IssueManagement(String system, String url) {
    }

    /** The {@code <ciManagement>} section: CI system and URL. */
    public record CiManagement(String system, String url) {
    }

    /** A {@code <mailingList>} entry of the POM. */
    public record MailingList(String name, String subscribe, String unsubscribe, String post, String archive) {
    }

    /** A deployment repository (release or snapshot). */
    public record Repository(String id, String name, String url) {
    }

    /**
     * The {@code <distributionManagement>} section: the release and snapshot
     * deployment repositories plus the site deployment URL.
     */
    public record DistributionManagement(List<Repository> repositories, List<Repository> snapshotRepositories,
            String siteUrl) {
    }
}