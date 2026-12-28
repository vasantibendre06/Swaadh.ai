package ai.swaadh.owner;

import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Works out which dishes guests praise or complain about, from what they wrote or said: rating comments,
 * complaints, reasons for returning a dish, and messages to the AI waiter. It looks for the dish's name in each
 * part of a sentence and for words of praise or complaint next to it, in English, Hindi and Marathi. It is a
 * word count, not an AI, so the owner sees the guests' own words next to every number.
 */
final class GuestTalk {
    enum Source { RATING, COMPLAINT, RETURN, WAITER_CHAT }

    /** Something a guest wrote or said. dishName is set when the record itself names the dish (a return). */
    record Remark(Instant at, int table, Source source, String text, Integer stars, String dishName) {}

    record Quote(Instant at, int table, Source source, String text, boolean praise) {}

    record DishTalk(String dish, int praised, int complaints, List<Quote> quotes) {}

    private static final int QUOTES = 3;

    private static final Pattern CLAUSES = Pattern.compile(
            "[.!?;\\n।|]+|,\\s*|\\s+(?:but|and|though|however|लेकिन|पर|और|पण|आणि|परंतु)\\s+", Pattern.CASE_INSENSITIVE);

    private static final List<String> PRAISE = List.of(
            "good", "great", "tasty", "delicious", "yummy", "amazing", "awesome", "excellent", "superb", "loved", "love",
            "best", "perfect", "fantastic", "wonderful", "nice", "fresh", "lovely", "favourite", "favorite", "must try",
            "outstanding", "brilliant", "flavourful", "flavorful", "crispy", "soft",
            // Hindi, in Devanagari and as people type it in Latin letters
            "अच्छा", "अच्छी", "अच्छे", "बढ़िया", "स्वादिष्ट", "लाजवाब", "मज़ेदार", "मजेदार", "शानदार", "बहुत बढ़िया",
            "accha", "achha", "acha", "badhiya", "badiya", "mast", "zabardast", "lajawab", "swadisht",
            // Marathi
            "छान", "मस्त", "भारी", "अप्रतिम", "चविष्ट", "उत्तम", "सुंदर", "chan", "chhan", "bhari", "apratim");

    private static final List<String> COMPLAINT = List.of(
            "bad", "cold", "salty", "bland", "stale", "burnt", "burned", "raw", "undercooked", "overcooked", "oily",
            "soggy", "hard", "dry", "tasteless", "awful", "terrible", "horrible", "worst", "disgusting", "late", "slow",
            "too spicy", "too sweet", "not fresh", "hair", "smell", "smells", "small portion", "expensive", "disappointing",
            "disappointed", "wrong", "missing", "undercook",
            // Hindi
            "खराब", "बेकार", "ठंडा", "ठंडी", "ठंडे", "बासी", "कच्चा", "जला", "नमकीन", "फीका", "तीखा", "बहुत तीखा",
            "kharab", "bekar", "bekaar", "thanda", "thandi", "basi", "pheeka", "feeka",
            // Marathi
            "वाईट", "थंड", "शिळे", "शिळा", "कच्चे", "जळलेले", "खारट", "बेचव", "तिखट", "vait", "thand", "kharat", "bechav");

    /** Words that turn praise into a complaint when they come right before or after it ("not good", "अच्छा नहीं"). */
    private static final Pattern NOT = Pattern.compile(
            "\\b(?:not|never|no|isn't|wasn't|aren't|weren't|didn't)\\s+(?:very\\s+|so\\s+|that\\s+)?$|^\\s*(?:नहीं|नही|नाही|नव्हते|नव्हता|नव्हती|nahin|nahi|nhi)(?=\\s|$)",
            Pattern.CASE_INSENSITIVE);

    private GuestTalk() {}

    /** Per dish, most talked about first. Only dishes that got praise or a complaint are listed. */
    static List<DishTalk> byDish(List<String> dishNames, List<Remark> remarks) {
        Map<String, List<String>> keys = keys(dishNames);
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, List<Quote>> quotes = new HashMap<>();
        for (Remark remark : remarks) {
            if (remark.dishName() != null) {
                // A return names its dish; the reason is a complaint whatever words it uses.
                add(counts, quotes, remark.dishName(), remark, false);
                continue;
            }
            Map<String, Integer> verdicts = new LinkedHashMap<>();
            List<String> everyDish = new ArrayList<>();
            for (String clause : CLAUSES.split(remark.text())) {
                String folded = fold(clause);
                String sounds = sounds(folded);
                List<String> here = keys.entrySet().stream()
                        .filter(e -> e.getValue().stream().anyMatch(k -> contains(folded, k) || soundsLike(sounds, k)))
                        .map(Map.Entry::getKey).toList();
                // Judge the words around the names, so "Cold Coffee" isn't a complaint about coldness.
                String words = folded;
                for (String name : keys.keySet()) {
                    words = (" " + words + " ").replace(" " + fold(name) + " ", "  ").strip();
                }
                for (String dish : here) {
                    if (!everyDish.contains(dish)) {
                        everyDish.add(dish);
                    }
                    int verdict = verdict(words);
                    if (verdict != 0) {
                        verdicts.merge(dish, verdict, Integer::sum);
                    }
                }
            }
            for (String dish : everyDish) {
                int verdict = verdicts.getOrDefault(dish, 0);
                // A rating's stars speak for the dishes it names without words of praise or complaint.
                if (verdict == 0 && remark.stars() != null && everyDish.size() == 1) {
                    verdict = remark.stars() >= 4 ? 1 : remark.stars() <= 2 ? -1 : 0;
                }
                if (verdict == 0 && remark.source() == Source.COMPLAINT) {
                    verdict = -1;
                }
                if (verdict != 0) {
                    add(counts, quotes, dish, remark, verdict > 0);
                }
            }
        }
        return counts.entrySet().stream()
                .map(e -> new DishTalk(e.getKey(), e.getValue()[0], e.getValue()[1], quotes.get(e.getKey())))
                .sorted(Comparator.comparingInt((DishTalk d) -> -(d.praised() + d.complaints())).thenComparing(DishTalk::dish))
                .toList();
    }

    private static void add(Map<String, int[]> counts, Map<String, List<Quote>> quotes, String dish, Remark remark, boolean praise) {
        counts.computeIfAbsent(dish, d -> new int[2])[praise ? 0 : 1]++;
        List<Quote> list = quotes.computeIfAbsent(dish, d -> new ArrayList<>());
        if (list.size() < QUOTES) {
            list.add(new Quote(remark.at(), remark.table(), remark.source(), remark.text(), praise));
        }
    }

    /** +1 for praise, -1 for a complaint, 0 if the part of the sentence says neither. */
    static int verdict(String folded) {
        int score = 0;
        for (String word : COMPLAINT) {
            String w = fold(word);
            int at = indexOfWord(folded, w);
            if (at >= 0) {
                // "not bad" is mild praise.
                score += NOT.matcher(folded.substring(0, at)).find() ? 1 : -1;
            }
        }
        for (String word : PRAISE) {
            String w = fold(word);
            int at = indexOfWord(folded, w);
            if (at < 0) {
                continue;
            }
            boolean negated = NOT.matcher(folded.substring(0, at)).find() || NOT.matcher(folded.substring(at + w.length())).find();
            score += negated ? -1 : 1;
        }
        return Integer.signum(score);
    }

    /**
     * What to look for per dish: its whole name, and any word of its name that no other dish has (so "biryani"
     * finds "Veg Biryani" when it is the only biryani on the menu).
     */
    private static Map<String, List<String>> keys(List<String> dishNames) {
        Map<String, Integer> wordUse = new HashMap<>();
        for (String name : dishNames) {
            for (String word : Set.copyOf(List.of(fold(name).split("\\s+")))) {
                wordUse.merge(word, 1, Integer::sum);
            }
        }
        Map<String, List<String>> keys = new LinkedHashMap<>();
        for (String name : dishNames) {
            List<String> list = new ArrayList<>();
            list.add(fold(name));
            for (String word : fold(name).split("\\s+")) {
                if (word.length() >= 4 && wordUse.get(word) == 1 && !GENERIC.contains(word) && !list.contains(word)) {
                    list.add(word);
                }
            }
            keys.put(name, list);
        }
        return keys;
    }

    /** Words in dish names that say little about which dish is meant. */
    private static final Set<String> GENERIC = Set.of("special", "masala", "fresh", "plain", "with", "house", "style",
            "classic", "spicy", "sweet", "small", "large", "full", "half", "plate", "bowl", "glass", "cold", "soft",
            "good", "best", "lime", "tandoori");

    private static String fold(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return s.replaceAll("[^\\p{L}\\p{M}\\p{N}']+", " ").strip();
    }

    private static boolean contains(String folded, String key) {
        return !key.isBlank() && indexOfWord(folded, key) >= 0;
    }

    /** Where key starts in text as whole words (letters around it don't count as a match), or -1. */
    private static int indexOfWord(String text, String key) {
        int from = 0;
        while (true) {
            int at = text.indexOf(key, from);
            if (at < 0) {
                return -1;
            }
            boolean startOk = at == 0 || !Character.isLetterOrDigit(text.codePointBefore(at));
            int end = at + key.length();
            // Allow simple endings such as plurals ("naans") and Indic suffixes ("नानला").
            boolean endOk = end >= text.length() || !Character.isLetterOrDigit(text.codePointAt(end))
                    || text.substring(end).matches("^(?:s|es)\\b.*") || isIndic(text.codePointBefore(end));
            if (startOk && endOk) {
                return at;
            }
            from = at + 1;
        }
    }

    /**
     * True when the clause has the key's sound: the same consonants in the same order, whole words. This finds
     * "बटर चिकन" and "buter chiken" for "Butter Chicken". Keys with fewer than 3 consonants are too short to trust.
     */
    private static boolean soundsLike(String clauseSounds, String key) {
        String k = sounds(key);
        if (k.replace(" ", "").length() < 3) {
            return false;
        }
        return (" " + clauseSounds + " ").contains(" " + k + " ");
    }

    /** Devanagari (Hindi, Marathi) consonants, in Unicode order from क, as Latin sounds; "" means silent here. */
    private static final String[] DEVANAGARI = {
        "k", "k", "g", "g", "n", "C", "C", "j", "j", "n", "t", "t", "d", "d", "n", "t", "t", "d", "d", "n", "n",
        "p", "f", "b", "b", "m", "", "r", "r", "l", "l", "l", "v", "S", "S", "s", ""};

    /** Each word as its consonant sounds, so different spellings and scripts of one name compare equal. */
    static String sounds(String folded) {
        StringBuilder out = new StringBuilder();
        for (String word : folded.split("\\s+")) {
            StringBuilder w = new StringBuilder();
            String latin = word.replace("ch", "C").replace("sh", "S").replace("ph", "f").replace("ck", "k")
                    .replace("c", "k").replace("q", "k").replace("x", "ks").replace("z", "j").replace("w", "v");
            for (int i = 0; i < latin.length(); ) {
                int c = latin.codePointAt(i);
                i += Character.charCount(c);
                // Gujarati letters sit in the same order as Devanagari, 0x180 further on.
                int d = c >= 0x0A80 && c <= 0x0AFF ? c - 0x180 : c;
                String sound;
                if (d >= 0x0915 && d <= 0x0939) {
                    sound = DEVANAGARI[d - 0x0915];
                } else if (d == 0x0902) {
                    sound = "n"; // the nasal dot, as in मंचूरियन
                } else if (d == 0x095B) {
                    sound = "j";
                } else if (d == 0x095E) {
                    sound = "f";
                } else if (d == 0x095C || d == 0x095D) {
                    sound = "d";
                } else if (c < 128 && Character.isDigit(c)) {
                    sound = String.valueOf((char) c); // "Chicken 65" must keep its number
                    w.append(sound);
                    continue;
                } else if (c < 128 && "bdfgjklmnprstvCS".indexOf(c) >= 0) {
                    sound = String.valueOf((char) c);
                } else {
                    sound = ""; // vowels, vowel signs, h and other marks
                }
                if (!sound.isEmpty() && (w.length() == 0 || w.charAt(w.length() - 1) != sound.charAt(0))) {
                    w.append(sound);
                }
            }
            if (w.length() > 0) {
                out.append(out.length() > 0 ? " " : "").append(w);
            }
        }
        return out.toString();
    }

    private static boolean isIndic(int codePoint) {
        return codePoint >= 0x0900 && codePoint <= 0x0DFF;
    }
}
