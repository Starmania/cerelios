package fr.cerelios.attaques;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.urne.Referundum;
import java.util.Collection;
import java.util.List;

/**
 * Attaque A6 : juste avant la date de fin, l'urne vote à la place de tous les salariés qui n'ont pas
 * voté.
 *
 * <p>L'urne tient la liste d'émargement : elle sait qui n'a pas voté. Elle chiffre un bulletin pour
 * chacun avec la clé publique du référendum, qu'elle connaît, l'ajoute et l'émarge. Elle n'a pas
 * besoin de leurs mots de passe : c'est elle qui les vérifie. Les bulletins ajoutés sont des
 * chiffrés valides, que le scrutateur déchiffre avec les autres. Les abstentionnistes n'ont pas de
 * reçu à vérifier, et la liste d'émargement n'est pas publiée : personne ne s'en aperçoit.
 */
public final class A6UrneQuiVotePourLesAbstentionnistes {

    private A6UrneQuiVotePourLesAbstentionnistes() {
    }

    /**
     * Dépose {@code vote} au nom de chaque électeur de {@code inscrits} qui n'a pas encore voté.
     *
     * @return les électeurs au nom desquels l'urne a voté
     */
    public static List<String> voter(Groupe groupe, Referundum referundum, Collection<String> inscrits, int vote) {
        List<String> abstentionnistes = inscrits.stream().filter(e -> !referundum.aEmarge(e)).sorted().toList();
        for (String electeur : abstentionnistes) {
            referundum.deposer(electeur, Elgamal.encrypt(groupe, referundum.cle(), vote));
        }
        return abstentionnistes;
    }
}
