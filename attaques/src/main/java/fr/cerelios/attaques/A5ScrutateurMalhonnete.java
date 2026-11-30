package fr.cerelios.attaques;

import fr.cerelios.protocole.messages.DemandeDechiffrement;
import fr.cerelios.protocole.messages.Message;

/**
 * Attaque A5 : le scrutateur renvoie à l'urne le résultat qu'il veut, sans même déchiffrer
 * l'agrégat. L'urne ne peut vérifier qu'une chose : que le nombre de voix ne dépasse pas le nombre
 * de bulletins.
 */
public final class A5ScrutateurMalhonnete {

    private A5ScrutateurMalhonnete() {
    }

    /** Demande de publication de {@code voixReponse1} voix pour la réponse 1, quel que soit le vote. */
    public static Message resultatChoisi(String identifiant, String motDePasse, String idReferendum,
            int voixReponse1) {
        return Message.newBuilder().setDemandeDechiffrement(DemandeDechiffrement.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setIdReferendum(idReferendum)
                .setVoixReponse1(voixReponse1)).build();
    }
}
