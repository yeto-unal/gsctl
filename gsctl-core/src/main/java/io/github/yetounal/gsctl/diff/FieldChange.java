package io.github.yetounal.gsctl.diff;

import io.github.yetounal.gsctl.config.EnvSubstitutor;

public record FieldChange(
        String field,
        String before,
        String after
) {
    public static FieldChange of(String field, Object before, Object after) {
        String b = before == null ? null : String.valueOf(before);
        String a = after == null ? null : String.valueOf(after);
        return new FieldChange(
                field,
                EnvSubstitutor.maskIfSecret(field, b),
                EnvSubstitutor.maskIfSecret(field, a)
        );
    }
}
