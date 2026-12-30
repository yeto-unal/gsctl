package io.github.yetounal.gsctl.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves ${VAR} and ${VAR:-default} placeholders in YAML configuration files,
 * and identifies sensitive keys that must be masked in diff outputs.
 */
public final class EnvSubstitutor {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)(?::-([^}]*))?}");
    private static final Set<String> SECRET_KEY_FRAGMENTS = Set.of(
            "password", "passwd", "secret", "token", "apikey", "api_key", "credential"
    );
    public static final String MASK = "********";

    private EnvSubstitutor() {
    }

    public record SubstitutionResult(String resolved, List<String> missingVariables) {
    }

    public static SubstitutionResult substitute(String input, Map<String, String> env) {
        if (input == null || input.isEmpty()) {
            return new SubstitutionResult("", List.of());
        }
        Matcher matcher = PLACEHOLDER.matcher(input);
        StringBuilder sb = new StringBuilder();
        List<String> missing = new ArrayList<>();

        while (matcher.find()) {
            String varName = matcher.group(1);
            String defaultVal = matcher.group(2);
            String envVal = env.get(varName);

            String replacement;
            if (envVal != null && !envVal.isEmpty()) {
                replacement = envVal;
            } else if (defaultVal != null) {
                replacement = defaultVal;
            } else {
                missing.add(varName);
                replacement = matcher.group(0);
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return new SubstitutionResult(sb.toString(), List.copyOf(missing));
    }

    public static boolean isSecretKey(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        for (String fragment : SECRET_KEY_FRAGMENTS) {
            if (lower.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    public static String maskIfSecret(String key, String value) {
        if (value == null) {
            return null;
        }
        return isSecretKey(key) ? MASK : value;
    }
}
