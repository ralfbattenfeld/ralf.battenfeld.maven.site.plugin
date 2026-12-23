package io.github.ralfbattenfeld.maven.site.render;

import java.util.List;

import io.github.ralfbattenfeld.maven.site.model.MenuLink;

/**
 * The optional page customizations of the dashboard: the short description
 * shown under the title (falling back to a generic subtitle when unset), the
 * project version displayed statically in the header, and the user-defined
 * sidebar menu links. All fields may be {@code null} or empty; the whole
 * options object may be {@code null} to keep the default look.
 */
public record PageOptions(String description, String version, List<MenuLink> menuLinks) {
}