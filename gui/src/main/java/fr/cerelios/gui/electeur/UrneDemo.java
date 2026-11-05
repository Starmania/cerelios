package fr.cerelios.gui.electeur;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Groupe;
import java.math.BigInteger;

/**
 * Urne simulée pour la démonstration : le vote est vraiment chiffré, mais avec une clé tirée au
 * lancement, et le reçu est calculé en local. À remplacer par l'envoi du bulletin à l'urne.
 */
public final class UrneDemo {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final BigInteger CLE = Elgamal.keyGen(GROUPE).publique();

    private UrneDemo() {}

    /** Chiffre {@code vote}, 0 ou 1, et renvoie le reçu que l'urne donnerait : son empreinte. */
    public static String voter(int vote) {
        Chiffre bulletin = Elgamal.encrypt(GROUPE, CLE, vote);
        return bulletin.empreinte();
    }
}
