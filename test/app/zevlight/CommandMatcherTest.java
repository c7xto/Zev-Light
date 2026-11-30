package app.zevlight;

import java.util.Arrays;
import java.util.Collections;

import app.zevlight.CommandMatcher.Heard;
import app.zevlight.CommandMatcher.Outcome;

/** Plain-Java tests for CommandMatcher, run by build.ps1. Exit code 1 on failure. */
public final class CommandMatcherTest {

    private static int passed, failed;

    // Invisible characters named as numbers so the test source stays readable.
    private static final String ZWJ = cp(0x200D), ZWNJ = cp(0x200C), NBSP = cp(0x00A0), VIRAMA = cp(0x0D4D);

    private static String cp(int... codePoints) { return new String(codePoints, 0, codePoints.length); }

    private static void check(boolean ok, String what) {
        if (ok) passed++;
        else { failed++; System.out.println("FAIL: " + what); }
    }

    private static void expect(CommandMatcher m, String heard, Outcome want) {
        Outcome got = m.hear(heard);
        check(got == want, "\"" + heard + "\" -> " + got + ", expected " + want);
    }

    private static CommandMatcher plain() { return new CommandMatcher(CommandMatcher.DEFAULT_ON, CommandMatcher.DEFAULT_OFF, ""); }
    private static CommandMatcher secret(String s) { return new CommandMatcher(CommandMatcher.DEFAULT_ON, CommandMatcher.DEFAULT_OFF, s); }

    public static void main(String[] args) {
        english();
        wholeWordsOnly();
        emptyAndOdd();
        secretWord();
        blankSecretIsSafe();
        malayalam();
        episodeScript();
        accents();
        severalGuesses();
        phraseLists();
        chillus();
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static void english() {
        CommandMatcher m = plain();
        expect(m, "light on", Outcome.ON);
        expect(m, "light off", Outcome.OFF);
        expect(m, "Light OFF!", Outcome.OFF);
        expect(m, "  LIGHTS   on,  please ", Outcome.ON);
        expect(m, "please turn the light off now", Outcome.OFF);
        expect(m, "lights-off", Outcome.OFF);
        expect(m, "light on light off", Outcome.BOTH);
        expect(m, "light", Outcome.IGNORED);
        expect(m, "off", Outcome.IGNORED); // a bare "off" is not the phrase "light off"
        expect(m, "turn it off", Outcome.IGNORED);
    }

    static void wholeWordsOnly() {
        CommandMatcher m = plain();
        expect(m, "special offer", Outcome.IGNORED);
        expect(m, "light offer", Outcome.IGNORED);
        expect(m, "light office", Outcome.IGNORED);
        expect(m, "lights offered", Outcome.IGNORED);
        expect(m, "the lighthouse is off", Outcome.IGNORED);
        expect(m, "light of the world", Outcome.IGNORED);
        expect(m, "light only", Outcome.IGNORED);
        expect(m, "light online", Outcome.IGNORED);
        expect(m, "coffee light", Outcome.IGNORED);
        expect(m, "I took a day off", Outcome.IGNORED);
        expect(m, "highlight off", Outcome.IGNORED);
    }

    static void emptyAndOdd() {
        CommandMatcher m = plain();
        expect(m, null, Outcome.IGNORED);
        expect(m, "", Outcome.IGNORED);
        expect(m, "   \t ", Outcome.IGNORED);
        expect(m, "?!.,", Outcome.IGNORED);
        expect(m, "💡 light 💡 on 💡", Outcome.ON); // emoji are separators
    }

    static void secretWord() {
        CommandMatcher m = secret("Mango");
        check(m.hasSecret() && m.secretText().equals("mango"), "secret set");
        check(secret("  Open,  SESAME! ").secretText().equals("open sesame"), "secret shown as matched");
        expect(m, "mango light off", Outcome.OFF);
        expect(m, "Mango, light ON.", Outcome.ON);
        expect(m, "mango please turn the light off", Outcome.OFF);
        expect(m, "light off", Outcome.NEEDS_SECRET);
        expect(m, "light off mango", Outcome.NEEDS_SECRET); // must come first
        expect(m, "mangoes light off", Outcome.NEEDS_SECRET); // whole word only
        expect(m, "mango", Outcome.IGNORED); // the secret alone does nothing
        expect(m, "mango special offer", Outcome.IGNORED);
        expect(m, "hello there", Outcome.IGNORED);
        expect(m, "mango light on light off", Outcome.BOTH);

        CommandMatcher two = secret("open sesame");
        expect(two, "open sesame light on", Outcome.ON);
        expect(two, "open light on", Outcome.NEEDS_SECRET);
        expect(two, "sesame open light on", Outcome.NEEDS_SECRET);
    }

    static void blankSecretIsSafe() {
        // The Python version raised ValueError on an empty secret; here it simply means "no secret".
        for (String s : new String[] {null, "", "   ", "\n", "!!", " - "}) {
            CommandMatcher m = secret(s);
            check(!m.hasSecret(), "blank secret [" + s + "] means none");
            expect(m, "light off", Outcome.OFF);
        }
    }

    static void malayalam() {
        CommandMatcher m = plain();
        expect(m, "ലൈറ്റ് ഓൺ", Outcome.ON);
        expect(m, "ലൈറ്റ് ഓഫ്!", Outcome.OFF);
        expect(m, "ലൈറ്റ് ഓണ" + VIRAMA + ZWJ, Outcome.ON); // old-style chillu (NNA + virama + ZWJ)
        expect(m, "ലൈറ്റ് ഓഫ്" + ZWNJ, Outcome.OFF); // trailing ZWNJ from some keyboards
        expect(m, "ലൈറ്റ്" + NBSP + "ഓഫ്", Outcome.OFF); // no-break space
        expect(m, "ലൈറ്റ് ഓഫർ", Outcome.IGNORED); // "offer"
        expect(m, "ലൈറ്റ് ഓ", Outcome.IGNORED);
        expect(m, "ലൈറ്റ് ഓഫ", Outcome.IGNORED); // without the virama it is another word

        String[] w = CommandMatcher.words("ലൈറ്റ് ഓഫ്.");
        check(w.length == 2, "two Malayalam words, got " + w.length);
        check(w.length == 2 && w[1].equals("ഓഫ്") && w[1].codePointCount(0, w[1].length()) == 3,
                "virama kept inside the word");
        // The vowel sign OO written as one code point (U+0D4B) or as two (U+0D47 U+0D3E) is the same word.
        check(Arrays.equals(CommandMatcher.words(cp(0x0D37, 0x0D4B)), CommandMatcher.words(cp(0x0D37, 0x0D47, 0x0D3E))), "split vowel sign joins");
        check(!Arrays.equals(CommandMatcher.words(cp(0x0D37, 0x0D4B)), CommandMatcher.words(cp(0x0D37, 0x0D46, 0x0D3E))), "O stays different from OO");

        CommandMatcher sari = secret("ശരി");
        expect(sari, "ശരി, ലൈറ്റ് ഓഫ്", Outcome.OFF);
        expect(sari, "ശരി ലൈറ്റ് ഓൺ", Outcome.ON);
        expect(sari, "ശരിയല്ല ലൈറ്റ് ഓഫ്", Outcome.NEEDS_SECRET);
        expect(sari, "ലൈറ്റ് ഓഫ്", Outcome.NEEDS_SECRET);
    }

    /** Every line of episode 4. Without a secret only Zev's own "ലൈറ്റ് ഓഫ്!" works; with "ശരി" nothing does. */
    static void episodeScript() {
        String[] lines = {
            "ഇനി സ്വിച്ച് വേണ്ട. പറഞ്ഞാൽ മതി.", "ലൈറ്റ് ഓഫ്!", "കൊള്ളാമല്ലോ.", "വെറും അഞ്ച് മിനിറ്റിൽ ഉണ്ടാക്കിയതാ.",
            "അമ്മാ, നാളെ എനിക്ക് ഓഫ് ആണ്.", "മിയാ! ആ വാക്ക് പറയല്ലേ!", "ഏത് വാക്ക്? ഓഫ്?", "ഓൺ! ഓൺ!",
            "വാ, ഷോപ്പിൽ ഓഫർ ഉണ്ട്.", "ശരിയാക്കാം. ഒരു സീക്രട്ട് വാക്ക് വെക്കാം.", "എന്ത് വാക്ക്?", "\"ശരി\".",
            "ശരി.", "... ശരിയല്ല.",
        };
        CommandMatcher m = plain(), sari = secret("ശരി");
        for (int i = 0; i < lines.length; i++) {
            expect(m, lines[i], i == 1 ? Outcome.OFF : Outcome.IGNORED);
            Outcome o = sari.hear(lines[i]);
            check(o != Outcome.ON && o != Outcome.OFF, "line " + (i + 1) + " with secret switched the light");
        }
    }

    static void accents() {
        CommandMatcher m = plain();
        expect(m, "Líght ÖFF", Outcome.OFF);
        expect(m, "LIGHT ON", Outcome.ON);
        expect(m, "ＬＩＧＨＴ ＯＦＦ", Outcome.OFF); // full-width letters
        expect(new CommandMatcher("lumière allumée", "lumière éteinte", ""), "Lumiere eteinte", Outcome.OFF);
        expect(new CommandMatcher("İşık aç", "ışık kapat", ""), "işık aç", Outcome.ON); // dotted capital I
    }

    static void severalGuesses() {
        CommandMatcher m = plain();
        Heard h = m.decide(Arrays.asList("light of", "light off", "like off"));
        check(h.outcome == Outcome.OFF && h.text.equals("light off"), "a later guess is used when the best is not a command");
        h = m.decide(Arrays.asList("light on", "light off"));
        check(h.outcome == Outcome.ON && h.text.equals("light on"), "the best guess wins");
        h = m.decide(Arrays.asList("lie toff", "light off", "light on"));
        check(h.outcome == Outcome.IGNORED && h.text.equals("lie toff"), "disagreeing guesses do nothing");
        h = m.decide(Arrays.asList("special offer", "special office", "specially off"));
        check(h.outcome == Outcome.IGNORED, "offer guesses never switch off");
        h = m.decide(Arrays.asList(null, "", "light off", "lights off"));
        check(h.outcome == Outcome.OFF, "blank guesses are skipped");
        check(m.decide(Collections.<String>emptyList()).outcome == Outcome.IGNORED, "no guesses");
        check(m.decide(null).outcome == Outcome.IGNORED && m.decide(null).text.isEmpty(), "null guesses");
        h = m.decide(Arrays.asList("light on light off", "light on"));
        check(h.outcome == Outcome.BOTH, "a later guess cannot override 'both' from the best guess");

        CommandMatcher s = secret("mango");
        h = s.decide(Arrays.asList("light off", "mango light off"));
        check(h.outcome == Outcome.OFF, "a guess with the secret word counts");
        h = s.decide(Arrays.asList("light off", "lights off"));
        check(h.outcome == Outcome.NEEDS_SECRET && h.text.equals("light off"), "no guess has the secret");
    }

    static void phraseLists() {
        check(CommandMatcher.phrases("light on, lights on;\nടോർച്ച് ഓൺ").size() == 3, "three phrases");
        check(CommandMatcher.phrases(" , ;\n ,").isEmpty(), "blank phrases dropped");
        check(CommandMatcher.phrases(null).isEmpty(), "null list");
        CommandMatcher none = new CommandMatcher("", "  ", "");
        expect(none, "light on", Outcome.IGNORED);
        expect(none, "", Outcome.IGNORED);
        CommandMatcher lumos = new CommandMatcher("Lumos", "Nox", null);
        expect(lumos, "lumos!", Outcome.ON);
        expect(lumos, "Nox.", Outcome.OFF);
        expect(lumos, "noxious", Outcome.IGNORED);
        check(CommandMatcher.phrases(CommandMatcher.DEFAULT_ON).size() == 3, "default on phrases");
        check(CommandMatcher.firstPhrase(" , Light On , lights on").equals("Light On"), "first phrase as typed");
        check(CommandMatcher.firstPhrase(" ,;").isEmpty() && CommandMatcher.firstPhrase(null).isEmpty(), "no first phrase");

        CommandMatcher apostrophe = plain();
        expect(apostrophe, "light's off", Outcome.IGNORED); // "light s off": not the phrase
        CommandMatcher overlap = secret("light"); // a secret that is also a command word
        expect(overlap, "light light off", Outcome.OFF);
        expect(overlap, "light off", Outcome.IGNORED); // after the secret only "off" is left
    }

    /** Every old-style chillu (consonant + virama + ZWJ) matches the single chillu letter. */
    static void chillus() {
        int[][] pairs = {{0x0D23, 0x0D7A}, {0x0D28, 0x0D7B}, {0x0D30, 0x0D7C}, {0x0D32, 0x0D7D}, {0x0D33, 0x0D7E}, {0x0D15, 0x0D7F}};
        for (int[] p : pairs) {
            String old = "അ" + cp(p[0]) + VIRAMA + ZWJ, atomic = "അ" + cp(p[1]);
            check(Arrays.equals(CommandMatcher.words(old), CommandMatcher.words(atomic)), "chillu " + Integer.toHexString(p[1]));
        }
        // A consonant + virama without ZWJ stays as it is (it is not a chillu).
        check(!Arrays.equals(CommandMatcher.words("അ" + cp(0x0D23) + VIRAMA), CommandMatcher.words("അ" + cp(0x0D7A))), "virama alone is kept");
        // Malayalam secret typed with the old chillu, spoken with the new one.
        CommandMatcher s = new CommandMatcher("ലൈറ്റ് ഓൺ", "ലൈറ്റ് ഓഫ്", "അവ" + cp(0x0D7B));
        expect(s, "അവ" + cp(0x0D28) + VIRAMA + ZWJ + " ലൈറ്റ് ഓൺ", Outcome.ON);
    }
}
