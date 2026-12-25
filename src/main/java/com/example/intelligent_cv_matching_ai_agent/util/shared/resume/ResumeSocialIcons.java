package com.example.intelligent_cv_matching_ai_agent.util.shared.resume;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.jsoup.nodes.Element;

/** Visual definitions loaded from the catalog, with defaults for standalone rendering. */
public final class ResumeSocialIcons {

    private static final Pattern PATH = Pattern.compile("[Mm][AaCcHhLlMmQqSsTtVvZz0-9 .,+-]{1,999}");

    private static final Map<String, Icon> DEFAULTS = Map.of(
        "github",
        new Icon(
            "GitHub",
            "M15 22v-4a4.8 4.8 0 0 0-1-3.5c3 0 6-2 6-5.5.1-1.3-.3-2.5-1-3.5.3-1.2.3-2.4 0-3.5"
                + " 0 0-1 0-3 1.5-2.6-.5-5.4-.5-8 0C6 2 5 2 5 2c-.3 1.1-.3 2.3 0 3.5"
                + "A5.4 5.4 0 0 0 4 9c0 3.5 3 5.5 6 5.5-.4.5-.7 1-.8 1.7-.2.6-.3 1.2-.2 1.8v4" + "M9 18c-4.5 2-5-2-7-2"
        ),
        "linkedin",
        new Icon(
            "LinkedIn",
            "M16 8a6 6 0 0 1 6 6v7h-4v-7a2 2 0 0 0-4 0v7h-4v-7a6 6 0 0 1 6-6zM2 9h4v12H2zM4 6a2 2 0 1 0 0-4 2 2 0 0 0 0 4z"
        )
    );

    private static volatile Map<String, Icon> icons = DEFAULTS;

    public record Icon(
        String label,
        String path
    ) {
    }

    private ResumeSocialIcons() {
    }

    public static void configure(
        Map<String, Icon> configured) {
        var definitions = new java.util.LinkedHashMap<>(DEFAULTS);
        configured.forEach(
            (
                provider,
                icon) -> {
                if (DEFAULTS.containsKey(provider) && !icon.label().isBlank() && PATH.matcher(icon.path()).matches()) {
                    definitions.put(provider, icon);
                }
            }
        );
        icons = Map.copyOf(definitions);
    }

    public static Element link(
        String provider,
        String value) {
        Icon icon = icons.get(provider);
        if (icon == null || value.isBlank()) {
            return null;
        }
        URI url;
        try {
            String input = value.strip();
            url = URI.create(input.contains("://") ? input : "https://" + input);
        } catch (IllegalArgumentException exception) {
            return null;
        }
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
        String domain = provider + ".com";
        if (!"https".equalsIgnoreCase(url.getScheme()) && !"http".equalsIgnoreCase(url.getScheme())
            || (!host.equals(domain) && !host.endsWith("." + domain)) || url.getUserInfo() != null
            || url.getPath() == null || url.getPath().length() < 2) {
            return null;
        }
        var link = new Element("a").attr("href", url.toASCIIString()).attr("data-cv-social", provider)
            .attr("style", "display:inline-block;color:inherit;white-space:nowrap").attr("rel", "noopener noreferrer");
        var svg = link.appendElement("svg").attr("xmlns", "http://www.w3.org/2000/svg").attr("width", "1em")
            .attr("height", "1em").attr("viewBox", "0 0 24 24").attr("fill", "none").attr("stroke", "currentColor")
            .attr("stroke-width", "2").attr("stroke-linecap", "round").attr("stroke-linejoin", "round")
            .attr("aria-hidden", "true").attr("style", "vertical-align:-0.15em;margin-right:0.35em");
        svg.appendElement("path").attr("d", icon.path());
        link.appendText(icon.label());
        return link;
    }
}
