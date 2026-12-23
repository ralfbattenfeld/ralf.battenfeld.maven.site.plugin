package io.github.ralfbattenfeld.maven.site.model;

/**
 * A user-defined link shown in the dashboard's sidebar menu, configured through
 * the collector's {@code menuLinks} parameter. Links open in a new browser tab;
 * only {@code http} and {@code https} URLs are rendered (anything else is
 * skipped with a warning), and labels and icons are HTML-escaped.
 *
 * <p>Written as a plain JavaBean (no-arg constructor plus setters) so that
 * Maven's configuration converter can build the elements from the plugin's
 * {@code <menuLinks>} configuration.</p>
 */
public class MenuLink {

    /** The visible text of the menu entry. */
    private String label;

    /** The target of the link; only {@code http} and {@code https} URLs are rendered. */
    private String url;

    /**
     * The sidebar group the link belongs to; links sharing a group are rendered
     * together as one collapsible group. Defaults to "Links".
     */
    private String group;

    /**
     * Where the group is placed in the sidebar: {@code start} renders above the
     * Overview entry, {@code end} (the default) below the built-in menu groups.
     */
    private String position;

    /** Optional small marker in front of the label (an emoji or a letter). */
    private String icon;

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    public String getPosition() {
        return position;
    }

    public void setPosition(String position) {
        this.position = position;
    }

    public String getIcon() {
        return icon;
    }

    public void setIcon(String icon) {
        this.icon = icon;
    }
}