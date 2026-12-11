package com.budgetowl.planlink.service;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Whether a payee's name and a plan item's name (a bill, a source of income) are the same words,
 * for the one suggestion that is not a charge rule (#115).
 *
 * <p><b>Whole words, not substrings.</b> Names are split into lowercase words (accents folded,
 * punctuation dropped) and match when every word of the shorter name is a word of the longer one:
 * {@code "SPOTIFY AB"} is {@code "Spotify"}, and {@code "Netflix.com"} is {@code "Netflix"}. A
 * substring test would call the payee {@code ENT} the bill {@code Entergy}, which is the kind of
 * guess the owner asked us to stop making. The shorter name must carry at least three letters or
 * digits, so a word like {@code "a"} is never a reason.
 */
final class NameMatch {

    private static final int MINIMUM_LENGTH = 3;

    private NameMatch() {}

    static boolean matches(String payeeName, String plannedName) {
        Set<String> payee = words(payeeName);
        Set<String> planned = words(plannedName);
        if (payee.isEmpty() || planned.isEmpty()) {
            return false;
        }
        Set<String> shorter = payee.size() <= planned.size() ? payee : planned;
        Set<String> longer = shorter == payee ? planned : payee;
        return longer.containsAll(shorter)
                && shorter.stream().mapToInt(String::length).sum() >= MINIMUM_LENGTH;
    }

    private static Set<String> words(String name) {
        if (name == null) {
            return Set.of();
        }
        String folded =
                Normalizer.normalize(name, Normalizer.Form.NFKD)
                        .replaceAll("\\p{M}+", "")
                        .toLowerCase(Locale.ROOT);
        return new HashSet<>(
                Arrays.stream(folded.split("[^\\p{L}\\p{N}]+")).filter(w -> !w.isEmpty()).toList());
    }
}
