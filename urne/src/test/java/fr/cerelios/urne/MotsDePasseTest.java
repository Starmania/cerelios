package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MotsDePasseTest {

    @Test
    void unMotDePasseAAuMoinsQuatreVingtsBitsDEntropie() {
        // 32 symboles équiprobables : 5 bits chacun.
        assertEquals(32, MotsDePasse.ALPHABET.chars().distinct().count());
        assertEquals(MotsDePasse.LONGUEUR * 5, MotsDePasse.BITS_ENTROPIE);
        assertTrue(MotsDePasse.BITS_ENTROPIE >= 80);
    }

    @Test
    void leMotDePasseEstFaitDeTroisGroupesDeSixCaracteresDeLAlphabet() {
        String mot = MotsDePasse.tirer();

        assertTrue(mot.matches("[" + MotsDePasse.ALPHABET + "]{6}(-[" + MotsDePasse.ALPHABET + "]{6}){2}"), mot);
    }

    @Test
    void deuxTiragesDonnentDeuxMotsDePasseDifferents() {
        Set<String> tires = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            tires.add(MotsDePasse.tirer());
        }
        assertEquals(1000, tires.size());
    }

    @Test
    void chaqueCaractereDeLAlphabetSortAPeuPresAussiSouvent() {
        int[] compte = new int[MotsDePasse.ALPHABET.length()];
        int tirages = 4000;
        for (int i = 0; i < tirages; i++) {
            for (char c : MotsDePasse.tirer().replace("-", "").toCharArray()) {
                compte[MotsDePasse.ALPHABET.indexOf(c)]++;
            }
        }
        double attendu = tirages * MotsDePasse.LONGUEUR / 32.0;
        for (int n : compte) {
            // 2 250 tirages attendus par caractère : un écart de 15 % serait anormal.
            assertTrue(Math.abs(n - attendu) < 0.15 * attendu, "fréquence " + n + " pour " + attendu + " attendus");
        }
    }
}
