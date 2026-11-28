package fr.cerelios.attaques;

import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Groupe;
import java.math.BigInteger;

/**
 * Attaque A1 : un électeur, avec un client modifié, chiffre 50 au lieu de 0 ou 1. Le chiffré a la
 * même forme qu'un bulletin honnête, (g^r, g^50 · y^r) : l'urne ne peut pas le distinguer et
 * l'additionne aux autres. Le bulletin pèse 50 voix.
 *
 * <p>Le client honnête refuse de chiffrer autre chose que 0 ou 1 ({@code Elgamal.encrypt}) : la
 * vérification est faite chez l'électeur, que l'urne ne contrôle pas.
 */
public final class A1BulletinTruque {

    private A1BulletinTruque() {
    }

    /** Chiffré de {@code voix}, n'importe quel entier, même négatif, avec la clé {@code y}. */
    public static Chiffre chiffrer(Groupe groupe, BigInteger y, int voix) {
        BigInteger p = groupe.p();
        BigInteger r = groupe.tirerExposant();
        // g^voix, ou l'inverse de g^|voix| pour un nombre négatif de voix.
        BigInteger gVoix = groupe.g().modPow(BigInteger.valueOf(voix).mod(groupe.q()), p);
        return new Chiffre(groupe.g().modPow(r, p), gVoix.multiply(y.modPow(r, p)).mod(p));
    }
}
