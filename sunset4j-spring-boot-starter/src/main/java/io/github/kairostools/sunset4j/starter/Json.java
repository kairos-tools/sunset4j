package io.github.kairostools.sunset4j.starter;

import java.util.Map;

/** Writes flat JSON objects, so that no particular JSON library is needed. */
final class Json {

    private Json() {
    }

    /** Null values are left out. Numbers are written as numbers, everything else as text. */
    static String object(Map<String, ?> fields) {
        StringBuilder out = new StringBuilder("{");
        fields.forEach((name, value) -> {
            if (value == null) {
                return;
            }
            if (out.length() > 1) {
                out.append(',');
            }
            string(out, name);
            out.append(':');
            if (value instanceof Number) {
                out.append(value);
            } else {
                string(out, value.toString());
            }
        });
        return out.append('}').toString();
    }

    private static void string(StringBuilder out, String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c < 0x20 || c == 0x2028 || c == 0x2029) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        out.append('"');
    }
}
