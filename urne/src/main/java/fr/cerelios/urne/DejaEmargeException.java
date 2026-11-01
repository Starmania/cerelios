package fr.cerelios.urne;

/**
 * L'électeur a déjà voté pour ce référendum : son nouveau bulletin est refusé. Distincte du refus
 * pour cause de clôture, pour que l'électeur reçoive le bon message.
 */
public class DejaEmargeException extends IllegalStateException {

    public DejaEmargeException(String identifiant) {
        super("Électeur déjà émargé, bulletin refusé : " + identifiant);
    }
}
