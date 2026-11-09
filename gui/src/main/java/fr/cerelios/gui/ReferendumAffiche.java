package fr.cerelios.gui;

import java.math.BigInteger;
import java.util.List;

/**
 * Référendum tel qu'affiché à l'écran ; id et cle sont nuls pour un référendum
 * de démonstration.
 */
public record ReferendumAffiche(String id, String titre, String question,
        List<String> reponses, BigInteger cle) {

    /**
     * Référendum de démonstration, sans id ni clé : il ne peut pas être voté auprès
     * de l'urne.
     */
    public ReferendumAffiche(String titre, String question) {
        this(null, titre, question, List.of("Non", "Oui"), null);
    }

    @Override
    public String toString() {
        return titre;
    }
}
