package fr.cerelios.crypto;

import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import java.math.BigInteger;
import java.util.Objects;

/**
 * Preuves à divulgation nulle de connaissance, rendues non interactives par Fiat-Shamir : le défi
 * est l'empreinte de l'énoncé et des engagements ({@link Groupe#defi}).
 *
 * <p>Chaque preuve est liée à un {@code contexte} (le référendum, le scrutateur) : recopiée dans un
 * autre contexte, elle ne se vérifie plus.
 */
public final class Preuves {

    private Preuves() {}

    /** Preuve de Schnorr : connaissance de x tel que y = g^x mod p. */
    public record PreuveSchnorr(BigInteger defi, BigInteger reponse) {}

    /** Preuve de Chaum-Pedersen : d = u^x pour le même x que y = g^x. */
    public record PreuveDechiffrement(BigInteger defi, BigInteger reponse) {}

    private static final String SCHNORR = "cerelios/schnorr/";
    private static final String DECHIFFREMENT = "cerelios/dechiffrement/";

    /**
     * Prouve la connaissance de la partie secrète de {@code cles}, sans la révéler. Un scrutateur
     * la joint à sa part publique : l'urne sait ainsi qu'il n'a pas fabriqué sa part à partir de
     * celles des autres pour contrôler seul la clé du référendum.
     */
    public static PreuveSchnorr prouverConnaissance(
            Groupe groupe, PaireDeCles cles, String contexte) {
        Objects.requireNonNull(groupe, "groupe");
        Objects.requireNonNull(cles, "cles");
        Objects.requireNonNull(contexte, "contexte");
        BigInteger w = groupe.tirerExposant();
        BigInteger a = groupe.g().modPow(w, groupe.p());
        BigInteger c = groupe.defi(SCHNORR + contexte, cles.publique(), a);
        return new PreuveSchnorr(c, w.subtract(c.multiply(cles.secrete())).mod(groupe.q()));
    }

    /** Vérifie une preuve de {@link #prouverConnaissance} pour la part publique {@code y}. */
    public static boolean verifierConnaissance(
            Groupe groupe, BigInteger y, PreuveSchnorr preuve, String contexte) {
        Objects.requireNonNull(groupe, "groupe");
        Objects.requireNonNull(y, "y");
        Objects.requireNonNull(preuve, "preuve");
        Objects.requireNonNull(contexte, "contexte");
        if (!groupe.contient(y) || !exposantValide(groupe, preuve.defi(), preuve.reponse())) {
            return false;
        }
        BigInteger p = groupe.p();
        // g^s · y^c = g^(w - c·x) · g^(x·c) = g^w : on retrouve l'engagement.
        BigInteger a =
                groupe.g().modPow(preuve.reponse(), p).multiply(y.modPow(preuve.defi(), p)).mod(p);
        return preuve.defi().equals(groupe.defi(SCHNORR + contexte, y, a));
    }

    /**
     * Prouve qu'un déchiffrement partiel u^x a été calculé avec la part secrète de {@code cles}
     * (Chaum-Pedersen : log_g y = log_u d). Sans cette preuve, un scrutateur pourrait faire
     * publier le résultat de son choix.
     */
    public static PreuveDechiffrement prouverDechiffrement(
            Groupe groupe, PaireDeCles cles, Chiffre chiffre, String contexte) {
        Objects.requireNonNull(groupe, "groupe");
        Objects.requireNonNull(cles, "cles");
        Objects.requireNonNull(chiffre, "chiffre");
        Objects.requireNonNull(contexte, "contexte");
        BigInteger p = groupe.p();
        BigInteger w = groupe.tirerExposant();
        BigInteger d = chiffre.u().modPow(cles.secrete(), p);
        BigInteger a = groupe.g().modPow(w, p);
        BigInteger b = chiffre.u().modPow(w, p);
        BigInteger c = groupe.defi(DECHIFFREMENT + contexte, cles.publique(), chiffre.u(), d, a, b);
        return new PreuveDechiffrement(c, w.subtract(c.multiply(cles.secrete())).mod(groupe.q()));
    }

    /** Vérifie que {@code partiel} vaut u^x, x étant la part secrète de {@code clePublique}. */
    public static boolean verifierDechiffrement(
            Groupe groupe,
            BigInteger clePublique,
            Chiffre chiffre,
            BigInteger partiel,
            PreuveDechiffrement preuve,
            String contexte) {
        Objects.requireNonNull(groupe, "groupe");
        Objects.requireNonNull(clePublique, "clePublique");
        Objects.requireNonNull(chiffre, "chiffre");
        Objects.requireNonNull(partiel, "partiel");
        Objects.requireNonNull(preuve, "preuve");
        Objects.requireNonNull(contexte, "contexte");
        if (!groupe.contient(clePublique)
                || !groupe.contient(chiffre.u())
                || !groupe.contient(partiel)
                || !exposantValide(groupe, preuve.defi(), preuve.reponse())) {
            return false;
        }
        BigInteger p = groupe.p();
        BigInteger s = preuve.reponse();
        BigInteger c = preuve.defi();
        // g^s · y^c = g^w et u^s · d^c = u^w : on retrouve les deux engagements.
        BigInteger a = groupe.g().modPow(s, p).multiply(clePublique.modPow(c, p)).mod(p);
        BigInteger b = chiffre.u().modPow(s, p).multiply(partiel.modPow(c, p)).mod(p);
        return c.equals(
                groupe.defi(DECHIFFREMENT + contexte, clePublique, chiffre.u(), partiel, a, b));
    }

    private static boolean exposantValide(Groupe groupe, BigInteger... exposants) {
        for (BigInteger e : exposants) {
            if (e == null || e.signum() < 0 || e.compareTo(groupe.q()) >= 0) {
                return false;
            }
        }
        return true;
    }
}
