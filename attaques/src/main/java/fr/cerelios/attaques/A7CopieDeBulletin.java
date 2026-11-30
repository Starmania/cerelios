package fr.cerelios.attaques;

import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Groupe;
import java.math.BigInteger;

/**
 * Attaque A7 : un électeur recopie le bulletin chiffré d'un autre, sans savoir ce qu'il contient,
 * et le dépose comme le sien : le vote de la victime compte deux fois.
 *
 * <p>L'urne refuse un chiffré déjà présent. Mais l'attaquant n'a pas besoin de le recopier tel quel :
 * en le multipliant par un chiffré de 0, (g^s, y^s), il obtient un autre chiffré du même vote, qui
 * a une autre empreinte. Le calcul n'utilise que la clé publique.
 */
public final class A7CopieDeBulletin {

    private A7CopieDeBulletin() {
    }

    /** Autre chiffré du même vote que {@code original} : (u · g^s, v · y^s) pour un s tiré au hasard. */
    public static Chiffre recopier(Groupe groupe, BigInteger y, Chiffre original) {
        BigInteger p = groupe.p();
        BigInteger s = groupe.tirerExposant();
        return new Chiffre(
                original.u().multiply(groupe.g().modPow(s, p)).mod(p),
                original.v().multiply(y.modPow(s, p)).mod(p));
    }
}
