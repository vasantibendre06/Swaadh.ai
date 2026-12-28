package ai.swaadh.waiter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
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

    static boolean claimsToHavePlacedOrder(String text) {
        return CLAIMS_ORDER.matcher(text).find();
    }
}
