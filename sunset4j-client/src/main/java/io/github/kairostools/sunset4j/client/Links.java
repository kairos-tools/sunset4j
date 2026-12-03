package io.github.kairostools.sunset4j.client;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds targets in a {@code Link} header (RFC 8288). */
final class Links {

    // The parameters are matched possessively (*+), because Java otherwise needs more stack for each of them.
    // A target may not contain "<", so that a header full of them is not searched to its end from each one.
    private static final Pattern LINK = Pattern.compile("<([^<>]*)>((?:\\s*;\\s*[^\\s=;,]+(?:\\s*=\\s*(?:\"[^\"]*\"|[^\\s\";,]+))?)*+)");
    private static final Pattern REL = Pattern.compile(";\\s*rel\\s*=\\s*(?:\"([^\"]*)\"|([^\\s\";,]+))", Pattern.CASE_INSENSITIVE);

    private Links() {
    }

    /** The first target with the given relation, or null. */
    static String find(String header, String relation) {
        Matcher link = LINK.matcher(header);
        while (link.find()) {
            Matcher rel = REL.matcher(link.group(2));
            if (rel.find()) {
                String value = rel.group(1) != null ? rel.group(1) : rel.group(2);
                if (Arrays.asList(value.toLowerCase(Locale.ROOT).trim().split("\\s+")).contains(relation)) {
                    return link.group(1);
                }
            }
        }
        return null;
    }
}
