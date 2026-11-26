package fr.cerelios.gui;

import java.math.BigInteger;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Référendum tel qu'affiché à l'écran. Un référendum clos ne se vote plus : l'électeur y consulte le
 * résultat, ou apprend que le dépouillement est en cours ; le scrutateur le dépouille.
 */
public record ReferendumAffiche(String id, String titre, String question,
        List<String> reponses, BigInteger cle, boolean clos, Instant dateFin, boolean resultatPublie) {

    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH'h'mm", Locale.FRENCH);

    /** {@code instant} dans le fuseau de ce poste : « 29 novembre 2026 à 14h05 ». */
    public static String date(Instant instant) {
        return FORMAT.format(instant.atZone(ZoneId.systemDefault()));
    }

    @Override
    public String toString() {
        if (!clos) {
            return titre + "  (ouvert jusqu'au " + date(dateFin) + ")";
        }
        return titre + (resultatPublie ? "  (résultat publié)" : "  (clos, dépouillement en cours)");
    }
}
