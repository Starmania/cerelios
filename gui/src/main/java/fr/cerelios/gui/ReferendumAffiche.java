package fr.cerelios.gui;

import java.math.BigInteger;
import java.util.List;

/**
 * Référendum tel qu'affiché à l'écran. Un référendum clos ne se vote plus : l'électeur y consulte le
 * résultat, le scrutateur le dépouille.
 */
public record ReferendumAffiche(String id, String titre, String question,
        List<String> reponses, BigInteger cle, boolean clos) {

    @Override
    public String toString() {
        return clos ? titre + " (clos)" : titre;
    }
}
