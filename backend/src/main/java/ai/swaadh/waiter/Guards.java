package ai.swaadh.waiter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Checks on what guests write and what the model says, in plain code, so they hold even when the model slips. */
final class Guards {
    private Guards() {}

    private static final Pattern ALLERGY = Pattern.compile(
            "allerg|intoleran|c[o]?eliac|gluten|\\bnuts?\\b|peanut|cashew|almond|pistachio|walnut|tree ?nut|dairy|lactose|"
                    + "\\bvegan\\b|shellfish|sesame|\\bsoy|\\begg[- ]?free|milk[- ]?free|can'?t eat|cannot eat|anaphyla|epipen|"
                    // The same in the other languages guests can pick: allergy, peanut, cashew, almond, nuts, gluten.
                    + "al[eé]rg|erdnuss|n[üu]sse|cacahu|man[ií]\\b|arachide|noix|noisette|glutine|"
                    + "एलर्जी|ऍलर्जी|अॅलर्जी|एलर्जि|मूंगफली|मूँगफली|शेंगदाण|काजू|बादाम|"
                    + "એલર્જી|મગફળી|કાજુ|બદામ|అలెర్జీ|అలర్జీ|వేరుశెనగ|జీడిపప్పు|ஒவ்வாமை|அலர்ஜி|வேர்க்கடலை|முந்திரி|"
                    + "ಅಲರ್ಜಿ|ಕಡಲೆಕಾಯಿ|ಗೋಡಂಬಿ|അലർജി|നിലക്കടല|കശുവണ്ടി|অ্যালার্জি|এলার্জি|চিনাবাদাম|কাজু|ਐਲਰਜੀ|ਮੂੰਗਫਲੀ|"
                    + "الحساسية|حساسية|过敏|花生|アレルギー|ピーナッツ|аллерг|арахис|орех",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    static boolean mentionsAllergy(String text) {
        return ALLERGY.matcher(text).find();
    }

    private static final Pattern MONEY = Pattern.compile(
            "(?:₹|\\bRs\\.?|\\bINR)\\s?(\\d[\\d,]*(?:\\.\\d{1,2})?)"
                    + "|(\\d[\\d,]*(?:\\.\\d{1,2})?)\\s?(?:rupees|rs\\b|रुपये|रुपए|रुपया|रुपयांना|रुपयाचे|રૂપિયા|రూపాయలు|ரூபாய்|ರೂಪಾಯಿ|രൂപ|টাকা|ਰੁਪਏ)",
            // \\d also matches digits such as ४२०, which BigDecimal reads as 420.
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    /** Every amount of money in the text, in paise. */
    static Set<Long> amountsIn(String text) {
        Set<Long> found = new java.util.HashSet<>();
        Matcher matcher = MONEY.matcher(text);
        while (matcher.find()) {
            String number = (matcher.group(1) != null ? matcher.group(1) : matcher.group(2)).replace(",", "");
            found.add(new BigDecimal(number).movePointRight(2).longValue());
        }
        return found;
    }

    /** Amounts in the text that are not a real price, total or count of a real price. Empty means the text is fine. */
    static List<String> unknownAmounts(String text, Set<Long> allowedPaise) {
        List<String> unknown = new ArrayList<>();
        Matcher matcher = MONEY.matcher(text);
        while (matcher.find()) {
            String number = (matcher.group(1) != null ? matcher.group(1) : matcher.group(2)).replace(",", "");
            long paise = new BigDecimal(number).movePointRight(2).longValue();
            if (!allowedPaise.contains(paise)) {
                unknown.add(matcher.group().strip());
            }
        }
        return unknown;
    }

    private static final Pattern CLAIMS_ORDER = Pattern.compile(
            "(?:placed|sent|submitted|passed on|forwarded)\\s+(?:your|the)\\s+order|order\\s+(?:has been|is|was)\\s+"
                    + "(?:placed|sent|submitted)|sent (?:it|them|this) to the kitchen",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CLAIMS_REFUND = Pattern.compile(
            "(?:i(?:'ve| have)|has been|have been|is|was|will be)\\s+(?:refunded|credited|waived|comped|removed from (?:your|the) bill)"
                    + "|(?:refund|return|remake|exchange) (?:has been|is|was) (?:approved|processed|done|issued)"
                    + "|(?:on the house|free of charge|won't be charged|will not be charged)",
            Pattern.CASE_INSENSITIVE);

    static boolean claimsRefund(String text) {
        return CLAIMS_REFUND.matcher(text).find();
    }

    /**
     * The guest is holding back rather than saying yes: "no", "wait", "not yet", "don't send", in English and
     * the languages the waiter offers. Used to refuse sending an order, so it errs on the side of not sending.
     */
    private static final Pattern HOLDS_BACK = Pattern.compile(
            "^\\s*(?:no|nope|nah|nahi|nahin|nako|naa|na|nein|non|wait|hold|stop)\\b"
                    + "|\\b(?:not yet|wait|hold on|don'?t|do not|stop|cancel|abhi nahi|ruko|ruk jao|thamba|attends|warte|espera)\\b"
                    + "|नहीं|नही|रुको|मत|नको|थांबा|ના|રાહ|ਨਹੀਂ|ਰੁਕੋ|வேண்டாம்|వద్దు|ಬೇಡ|না|വേണ്ട",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    static boolean holdsBack(String text) {
        return text != null && HOLDS_BACK.matcher(text).find();
    }

    private static final Map<ai.swaadh.model.Preference, Pattern> PREFERENCE_WORDS = Map.of(
            ai.swaadh.model.Preference.LESS_SPICY, Pattern.compile("spic|mild|teekh|tikh|tikha|mirch|chil+i|hot|scharf|piquant|pica|तीख|तिख|मिर्च|मिरच|झणझणीत|તીખ|મરચ", Pattern.CASE_INSENSITIVE),
            ai.swaadh.model.Preference.LESS_OIL, Pattern.compile("oil|greas|tel\\b|huile|\\böl|aceite|तेल|तैल|તેલ", Pattern.CASE_INSENSITIVE),
            ai.swaadh.model.Preference.NO_ONION, Pattern.compile("onion|pya+z|kanda|oignon|zwiebel|cebolla|प्याज|प्याज़|कांद|ડુંગળી|કાંદ", Pattern.CASE_INSENSITIVE),
            ai.swaadh.model.Preference.LESS_SUGAR, Pattern.compile("sugar|sweet|che+ni|chini|meetha|mitha|sucre|zucker|az[uú]car|चीनी|शक्कर|साखर|मीठ|गोड|ખાંડ|મીઠ", Pattern.CASE_INSENSITIVE),
            ai.swaadh.model.Preference.NO_ICE, Pattern.compile("\\bice|baraf|barf|glace|\\beis\\b|hielo|बर्फ|बरफ|આઇસ|બરફ|आइस", Pattern.CASE_INSENSITIVE));

    /** Mostly Latin letters: English, Hinglish, French, German. Other scripts can't be compared word for word. */
    static boolean latin(String text) {
        long letters = text.codePoints().filter(Character::isLetter).count();
        long latin = text.codePoints().filter(c -> Character.isLetter(c) && c < 0x250).count();
        return letters > 0 && latin * 10 >= letters * 8;
    }

    /** Whether the guest's message asks for this preference. Messages in other scripts are trusted to the model. */
    static boolean asked(String message, ai.swaadh.model.Preference preference) {
        // Hindi and Marathi (Devanagari) and Gujarati words are listed above; other scripts are left to the model.
        boolean checkable = latin(message) || message.codePoints().anyMatch(c -> (c >= 0x0900 && c <= 0x097F) || (c >= 0x0A80 && c <= 0x0AFF));
        return !checkable || PREFERENCE_WORDS.get(preference).matcher(message).find();
    }

    /**
     * Keeps the parts of a note the guest asked for in this message (or that were already on the dish), so the
     * model can't copy one dish's wishes onto another. A part counts as asked when it shares a word of 4+ letters
     * with the message. Messages in other scripts are trusted to the model.
     */
    private static final Set<String> COMMON = Set.of("less", "more", "extra", "with", "without", "please", "some",
            "little", "make", "made", "very", "also", "side", "thoda", "zyada", "jyada", "bina", "wala", "wali", "that", "this");

    static String askedParts(String message, String note, String already) {
        if (note.isBlank() || !latin(message)) {
            return note;
        }
        String said = message.toLowerCase(java.util.Locale.ROOT);
        java.util.List<String> kept = new java.util.ArrayList<>();
        for (String part : note.split("\\s*,\\s*")) {
            boolean before = !already.isBlank() && already.toLowerCase(java.util.Locale.ROOT).contains(part.toLowerCase(java.util.Locale.ROOT));
            boolean now = java.util.Arrays.stream(part.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}]+"))
                    .anyMatch(word -> word.length() >= 4 && !COMMON.contains(word)
                            && said.contains(word.substring(0, Math.min(word.length(), 5))));
            if (before || now) {
                kept.add(part);
            }
        }
        return String.join(", ", kept);
    }

    static boolean claimsToHavePlacedOrder(String text) {
        return CLAIMS_ORDER.matcher(text).find();
    }
}
