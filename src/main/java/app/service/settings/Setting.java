package app.service.settings;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/** A typed preference with its storage key, default, and string encoding. */
public record Setting<T>(String key, T defaultValue, Function<String, T> parser, Function<T, String> formatter) {

    public Setting {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(defaultValue, "defaultValue");
        Objects.requireNonNull(parser, "parser");
        Objects.requireNonNull(formatter, "formatter");
    }

    public static <E extends Enum<E>> Setting<E> ofEnum(String key, E defaultValue) {
        Class<E> type = defaultValue.getDeclaringClass();
        return new Setting<>(key, defaultValue, s -> Enum.valueOf(type, s.toUpperCase(Locale.ROOT)), Enum::name);
    }

    public static Setting<Integer> ofInt(String key, int defaultValue) {
        return new Setting<>(key, defaultValue, Integer::valueOf, String::valueOf);
    }

    public static Setting<Boolean> ofBoolean(String key, boolean defaultValue) {
        return new Setting<>(key, defaultValue, Boolean::valueOf, String::valueOf);
    }
}
