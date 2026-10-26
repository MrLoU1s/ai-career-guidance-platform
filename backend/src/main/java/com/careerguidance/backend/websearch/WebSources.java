package com.careerguidance.backend.websearch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The trusted sites of {@code datasets/web-sources.json} (v2 plan 6.6): the domains the first pass of a web search is limited to,
 * and the name each is shown under. A file with no site, or a site with no domain or name, stops the backend at start-up instead
 * of searching an empty list, which the search service would read as "anywhere".
 *
 * @param version the file's version, recorded nowhere else
 * @param names each domain's name, in the file's order
 */
public record WebSources(String version, Map<String, String> names) {

    public static WebSources load(Path file, JsonMapper json) {
        JsonNode root;
        try {
            root = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file + ": check app.websearch.sources-file", e);
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (JsonNode group : root.required("groups")) {
            for (JsonNode site : group.required("sites")) {
                String domain = site.required("domain").asString().strip().toLowerCase(Locale.ROOT);
                String name = site.required("name").asString().strip();
                if (domain.isEmpty() || name.isEmpty()) {
                    throw new IllegalStateException(file + ": every site needs a domain and a name");
                }
                names.put(domain, name);
            }
        }
        if (names.isEmpty()) {
            throw new IllegalStateException(file + ": no trusted site is listed, so the first pass would search everywhere");
        }
        return new WebSources(root.required("version").asString(), Map.copyOf(names));
    }

    /** The domains, for the search service's {@code include_domains}. */
    public List<String> domains() {
        return new ArrayList<>(names.keySet());
    }

    /** Whether the address is on a trusted site: its host is a listed domain or ends with "." and one. */
    public boolean trusted(String url) {
        return listedDomain(hostOf(url)) != null;
    }

    /**
     * The name a source is shown under: the trusted site's own name (the most specific listed domain wins, so "KUCCPS" rather than
     * the government suffix), or the page's host for any other site.
     */
    public String siteName(String url) {
        String host = hostOf(url);
        String domain = listedDomain(host);
        return domain == null ? host : names.get(domain);
    }

    private String listedDomain(String host) {
        if (host == null || host.isEmpty()) {
            return null;
        }
        String best = null;
        for (String domain : names.keySet()) {
            if ((host.equals(domain) || host.endsWith("." + domain)) && (best == null || domain.length() > best.length())) {
                best = domain;
            }
        }
        return best;
    }

    /** The host of an address without a leading "www.", lower case; empty when the address has none. */
    public static String hostOf(String url) {
        try {
            String host = URI.create(url.strip()).getHost();
            if (host == null) {
                return "";
            }
            host = host.toLowerCase(Locale.ROOT);
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (IllegalArgumentException | NullPointerException e) {
            return "";
        }
    }
}
