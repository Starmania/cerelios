package fr.cerelios.urne;

import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import fr.cerelios.protocole.Contextes;

/** Publication d'une part de clé dans les tests, avec la preuve que l'urne exige. */
final class Parts {

    private Parts() {}

    /** Preuve de Schnorr de {@code paire}, telle que l'envoie le client de {@code scrutateur}. */
    static PreuveSchnorr preuve(PaireDeCles paire, String scrutateur) {
        return Preuves.prouverConnaissance(Groupe.RFC_3526, paire, Contextes.publicationPart(scrutateur));
    }

    static void publier(Organisateur organisateur, String scrutateur, PaireDeCles paire) {
        organisateur.publierPart(scrutateur, paire.publique(), preuve(paire, scrutateur));
    }
}
