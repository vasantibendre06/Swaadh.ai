package ai.swaadh.waiter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

/** The checks that hold whatever language the guest picks. */
class GuardsTest {
    @Test
    void allergyQuestionsAreNoticedInEveryLanguageOnOffer() {
        for (String question : new String[] {
                "मला शेंगदाण्याची ऍलर्जी आहे",          // Marathi
                "मुझे काजू से एलर्जी है",                 // Hindi
                "મને મગફળીની એલર્જી છે",                // Gujarati
                "నాకు వేరుశెనగ అలెర్జీ ఉంది",            // Telugu
                "எனக்கு வேர்க்கடலை ஒவ்வாமை",             // Tamil
                "Je suis allergique aux arachides",      // French
                "Ich habe eine Erdnussallergie",         // German
                "Soy alérgico al maní",                  // Spanish
                "I'm allergic to peanuts"}) {
            assertThat(Guards.mentionsAllergy(question)).as(question).isTrue();
        }
        assertThat(Guards.mentionsAllergy("दो गार्लिक नान दीजिए")).isFalse();
        assertThat(Guards.mentionsAllergy("Deux naans à l'ail, s'il vous plaît")).isFalse();
    }

    @Test
    void pricesInOtherScriptsAreChecked() {
        Set<Long> real = Set.of(42000L);
        assertThat(Guards.unknownAmounts("बटर चिकन ₹४२० का है", real)).isEmpty();
        assertThat(Guards.unknownAmounts("बटर चिकन ₹३५० का है", real)).containsExactly("₹३५०");
        assertThat(Guards.unknownAmounts("बटर चिकन 350 रुपये का है", real)).containsExactly("350 रुपये");
        assertThat(Guards.unknownAmounts("Le poulet au beurre coûte ₹420", real)).isEmpty();
    }
}
