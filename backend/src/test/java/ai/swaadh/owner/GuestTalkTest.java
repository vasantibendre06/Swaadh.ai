package ai.swaadh.owner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class GuestTalkTest {
    private static final List<String> MENU = List.of("Butter Chicken", "Garlic Naan", "Butter Naan", "Paneer Tikka",
            "Veg Biryani", "Cold Coffee", "Mango Lassi", "Chicken 65");

    private static GuestTalk.Remark said(GuestTalk.Source source, String text, Integer stars) {
        return new GuestTalk.Remark(Instant.now(), 3, source, text, stars, null);
    }

    /** dish → "praised/complaints" */
    private static Map<String, String> read(GuestTalk.Remark... remarks) {
        return GuestTalk.byDish(MENU, List.of(remarks)).stream()
                .collect(Collectors.toMap(GuestTalk.DishTalk::dish, d -> d.praised() + "/" + d.complaints()));
    }

    @Test
    void praiseAndComplaintGoToTheDishTheyAreAbout() {
        assertThat(read(said(GuestTalk.Source.RATING, "The butter chicken was amazing but the garlic naan was cold.", 4)))
                .containsEntry("Butter Chicken", "1/0").containsEntry("Garlic Naan", "0/1").hasSize(2);
    }

    @Test
    void aWordOnlyOneDishHasIsEnough() {
        assertThat(read(said(GuestTalk.Source.RATING, "Loved the biryani!", 5))).containsEntry("Veg Biryani", "1/0");
        // "naan" belongs to two dishes, so on its own it names neither.
        assertThat(read(said(GuestTalk.Source.RATING, "naan was great", 5))).isEmpty();
    }

    @Test
    void aDishWithANumberIsNotEveryDishWithTheSameWord() {
        assertThat(read(said(GuestTalk.Source.RATING, "The butter chicken was amazing", 5)))
                .containsEntry("Butter Chicken", "1/0").doesNotContainKey("Chicken 65");
        assertThat(read(said(GuestTalk.Source.RATING, "chicken 65 was too salty", 2))).containsEntry("Chicken 65", "0/1");
    }

    @Test
    void notGoodIsAComplaintAndNotBadIsPraise() {
        assertThat(read(said(GuestTalk.Source.WAITER_CHAT, "the paneer tikka was not good", null)))
                .containsEntry("Paneer Tikka", "0/1");
        assertThat(read(said(GuestTalk.Source.WAITER_CHAT, "mango lassi was not bad", null)))
                .containsEntry("Mango Lassi", "1/0");
    }

    @Test
    void aDishNameIsNotJudgedByItsOwnWords() {
        assertThat(read(said(GuestTalk.Source.RATING, "Cold coffee was perfect", 5))).containsEntry("Cold Coffee", "1/0");
    }

    @Test
    void hindiAndMarathiInTheirOwnScript() {
        assertThat(read(said(GuestTalk.Source.WAITER_CHAT, "बटर चिकन बहुत अच्छा था", null))).containsEntry("Butter Chicken", "1/0");
        assertThat(read(said(GuestTalk.Source.WAITER_CHAT, "पनीर टिक्का अच्छा नहीं था", null))).containsEntry("Paneer Tikka", "0/1");
        assertThat(read(said(GuestTalk.Source.RATING, "बिर्याणी एकदम भारी होती आणि मँगो लस्सी थंड नव्हती", 4)))
                .containsEntry("Veg Biryani", "1/0");
    }

    @Test
    void ordersWithoutAnOpinionAreNotCounted() {
        assertThat(read(said(GuestTalk.Source.WAITER_CHAT, "I'd like a butter chicken and two garlic naan", null))).isEmpty();
    }

    @Test
    void starsSpeakForARatingThatOnlyNamesTheDish() {
        assertThat(read(said(GuestTalk.Source.RATING, "Butter chicken!", 5))).containsEntry("Butter Chicken", "1/0");
        assertThat(read(said(GuestTalk.Source.RATING, "Butter chicken.", 1))).containsEntry("Butter Chicken", "0/1");
    }

    @Test
    void returnsAndComplaintsCountAgainstTheDish() {
        assertThat(read(new GuestTalk.Remark(Instant.now(), 2, GuestTalk.Source.RETURN, "Too salty", null, "Veg Biryani"),
                said(GuestTalk.Source.COMPLAINT, "The garlic naan came very late", null)))
                .containsEntry("Veg Biryani", "0/1").containsEntry("Garlic Naan", "0/1");
    }

    @Test
    void soundsMatchAcrossScriptsAndSpellings() {
        assertThat(GuestTalk.sounds("बटर चिकन")).isEqualTo(GuestTalk.sounds("butter chicken"));
        assertThat(GuestTalk.sounds("गार्लिक नान")).isEqualTo(GuestTalk.sounds("garlic naan"));
        assertThat(GuestTalk.sounds("buter chiken")).isEqualTo(GuestTalk.sounds("butter chicken"));
    }
}
