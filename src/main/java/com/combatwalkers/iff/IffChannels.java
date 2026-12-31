package com.combatwalkers.iff;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;

/** A profile is directional. Only the observer's lists decide whom it trusts. */
record IffChannels(int channel, Set<Integer> friends, Set<Integer> enemies, String displayName) {
    static final int MAX_TEXT = 384;
    static final IffChannels DEFAULT = new IffChannels(1, Set.of(), Set.of(), "");

    IffChannels {
        friends = Set.copyOf(friends);
        enemies = Set.copyOf(enemies);
        displayName = cleanName(displayName);
        if (!valid(channel) || friends.size() > 64 || enemies.size() > 64
                || !friends.stream().allMatch(IffChannels::valid) || !enemies.stream().allMatch(IffChannels::valid)
                || enemies.contains(channel) || !Collections.disjoint(friends, enemies)) {
            throw new IllegalArgumentException("Invalid or contradictory IFF channels");
        }
    }

    /** Names are single-line plain text, including when supplied by a client or an imported blueprint. */
    private static String cleanName(String raw) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < raw.length();) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            int type = Character.getType(cp);
            if (cp == '\u00a7' || type == Character.CONTROL || type == Character.FORMAT
                    || type == Character.SURROGATE || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR) continue;
            if (result.length() + Character.charCount(cp) > IffService.MAX_NAME_LENGTH) break;
            result.appendCodePoint(cp);
        }
        return result.toString().strip();
    }

    private static boolean valid(int channel) {
        return channel >= 1 && channel <= 65535;
    }

    IffRelation identify(int other, IffRelation fallback) {
        if (channel == other || friends.contains(other)) return IffRelation.FRIENDLY;
        if (enemies.contains(other)) return IffRelation.HOSTILE;
        return fallback;
    }

    @Nullable
    static IffChannels parse(String own, String friends, String enemies, String displayName) {
        try {
            return new IffChannels(Integer.parseInt(own.trim()), parseList(friends), parseList(enemies), displayName);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static Set<Integer> parseList(String text) {
        if (text.isBlank()) return Set.of();
        return Arrays.stream(text.split("[,，]", -1)).map(String::trim)
                .map(Integer::parseInt).collect(Collectors.toSet());
    }

    static String format(Set<Integer> channels) {
        return new TreeSet<>(channels).stream().map(String::valueOf).collect(Collectors.joining(","));
    }
}
