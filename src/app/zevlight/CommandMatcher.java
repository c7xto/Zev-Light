package app.zevlight;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Decides whether recognised speech is a "light on" or "light off" command.
 * Plain Java (no Android), so build.ps1 can test it on the computer.
 *
 * Rules:
 * - Text is compared word by word after normalising (see {@link #words}), so "offer",
 *   "office" or "coffee" never count as "off".
 * - A command phrase counts when its words appear together, in order, in what was heard:
 *   "please turn the light off" contains "light off".
 * - If both an on and an off phrase are heard, nothing happens.
 * - With a secret word set, what was heard must START with it: "mango light off".
 *   The secret word alone does nothing. An empty or blank secret means "no secret".
 */
public final class CommandMatcher {

    public enum Outcome { ON, OFF, IGNORED, NEEDS_SECRET, BOTH }

    /** What was decided, and the recogniser's text it was decided from. */
    public static final class Heard {
        public final Outcome outcome;
        public final String text;

        Heard(Outcome outcome, String text) {
            this.outcome = outcome;
            this.text = text == null ? "" : text;
        }
    }

    public static final String DEFAULT_ON = "light on, lights on, ലൈറ്റ് ഓൺ";
    public static final String DEFAULT_OFF = "light off, lights off, ലൈറ്റ് ഓഫ്";

    private final List<String[]> on, off;
    private final String[] secret;

    public CommandMatcher(String onPhrases, String offPhrases, String secretWord) {
        on = phrases(onPhrases);
        off = phrases(offPhrases);
        secret = words(secretWord);
    }

    public boolean hasSecret() { return secret.length > 0; }
    /** The secret as it will be matched (normalised words), "" when there is none. */
    public String secretText() { return String.join(" ", secret); }

    /** Decides one recogniser result. */
    public Outcome hear(String text) {
        String[] w = words(text);
        if (w.length == 0) return Outcome.IGNORED;
        int start = 0;
        if (hasSecret()) {
            if (!startsWith(w, secret)) return containsAny(w, on, 0) || containsAny(w, off, 0) ? Outcome.NEEDS_SECRET : Outcome.IGNORED;
            start = secret.length;
        }
        boolean wantOn = containsAny(w, on, start), wantOff = containsAny(w, off, start);
        if (wantOn && wantOff) return Outcome.BOTH;
        if (wantOn) return Outcome.ON;
        if (wantOff) return Outcome.OFF;
        return Outcome.IGNORED;
    }

    /**
     * Decides the recogniser's list of guesses (best first). The best guess wins when it is a
     * command, and "both" from the best guess stays "both". Otherwise the other guesses are
     * used only if every guess that is a command agrees, so one stray guess cannot flip the light.
     */
    public Heard decide(List<String> results) {
        if (results == null || results.isEmpty()) return new Heard(Outcome.IGNORED, "");
        String top = results.get(0);
        Outcome first = hear(top);
        if (first == Outcome.ON || first == Outcome.OFF || first == Outcome.BOTH) return new Heard(first, top);
        Outcome agreed = null;
        String agreedText = null;
        for (int i = 1; i < results.size(); i++) {
            Outcome o = hear(results.get(i));
            if (o != Outcome.ON && o != Outcome.OFF) continue;
            if (agreed == null) { agreed = o; agreedText = results.get(i); }
            else if (agreed != o) return new Heard(first, top);
        }
        return agreed != null ? new Heard(agreed, agreedText) : new Heard(first, top);
    }

    // ---- text ----

    /**
     * Splits a comma, semicolon or line separated list into phrases (each a word array);
     * blank entries are dropped.
     */
    static List<String[]> phrases(String list) {
        if (list == null) return Collections.emptyList();
        List<String[]> out = new ArrayList<>();
        for (String part : list.split(SEPARATORS)) {
            String[] w = words(part);
            if (w.length > 0) out.add(w);
        }
        return out;
    }

    private static final String SEPARATORS = "[,;\\n\\r]";

    /** The first phrase of a list as the user typed it (trimmed), "" if none. For the on-screen example. */
    public static String firstPhrase(String list) {
        if (list == null) return "";
        for (String part : list.split(SEPARATORS)) {
            if (words(part).length > 0) return part.trim();
        }
        return "";
    }

    /**
     * Lower-case words without accents. Letters, digits and combining marks belong to a word;
     * everything else (spaces, punctuation, hyphens, symbols) separates words. Malayalam vowel
     * signs and the virama are combining marks, so they stay inside the word. Only the Latin
     * accent marks (U+0300 to U+036F) are removed.
     */
    static String[] words(String text) {
        String s = normalise(text);
        List<String> out = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (isWordChar(cp)) word.appendCodePoint(cp);
            else if (word.length() > 0) { out.add(word.toString()); word.setLength(0); }
        }
        if (word.length() > 0) out.add(word.toString());
        return out.toArray(new String[0]);
    }

    // Code points named here as numbers, so no invisible characters sit in the source.
    private static final char ZWNJ = 0x200C, ZWJ = 0x200D, SOFT_HYPHEN = 0x00AD, BOM = 0xFEFF;
    private static final char VIRAMA = 0x0D4D; // Malayalam chandrakkala
    private static final int ACCENTS_FIRST = 0x0300, ACCENTS_LAST = 0x036F; // Latin combining accents

    static String normalise(String text) {
        if (text == null) return "";
        String s = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFKD);
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= ACCENTS_FIRST && c <= ACCENTS_LAST) continue; // "líght" -> "light"
            // Old-style Malayalam chillu (consonant + virama + ZWJ) -> the single chillu letter.
            if (c == VIRAMA && i + 1 < s.length() && s.charAt(i + 1) == ZWJ && b.length() > 0) {
                char chillu = chillu(b.charAt(b.length() - 1));
                if (chillu != 0) { b.setCharAt(b.length() - 1, chillu); i++; continue; }
            }
            // Invisible joiners, soft hyphen, BOM: recognisers add or drop them freely.
            if (c == ZWNJ || c == ZWJ || c == SOFT_HYPHEN || c == BOM) continue;
            b.append(c);
        }
        return Normalizer.normalize(b, Normalizer.Form.NFKC);
    }

    /** Atomic chillu letter for a consonant (Unicode 5.1+), or 0. */
    private static char chillu(char consonant) {
        switch (consonant) {
            case 0x0D23: return 0x0D7A; // NNA -> chillu NN
            case 0x0D28: return 0x0D7B; // NA  -> chillu N
            case 0x0D30: return 0x0D7C; // RA  -> chillu RR
            case 0x0D32: return 0x0D7D; // LA  -> chillu L
            case 0x0D33: return 0x0D7E; // LLA -> chillu LL
            case 0x0D15: return 0x0D7F; // KA  -> chillu K
            default: return 0;
        }
    }

    private static boolean isWordChar(int cp) {
        if (Character.isLetterOrDigit(cp)) return true;
        int t = Character.getType(cp);
        return t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK || t == Character.ENCLOSING_MARK;
    }

    private static boolean startsWith(String[] w, String[] prefix) {
        return w.length >= prefix.length && Arrays.equals(Arrays.copyOf(w, prefix.length), prefix);
    }

    private static boolean containsAny(String[] w, List<String[]> phrases, int from) {
        for (String[] p : phrases) {
            for (int i = from; i + p.length <= w.length; i++) {
                boolean match = true;
                for (int j = 0; j < p.length && match; j++) match = w[i + j].equals(p[j]);
                if (match) return true;
            }
        }
        return false;
    }
}
