package fr.cerelios.crypto;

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

    private static final String SCHNORR = "cerelios/schnorr/";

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

    private static boolean exposantValide(Groupe groupe, BigInteger... exposants) {
        for (BigInteger e : exposants) {
            if (e == null || e.signum() < 0 || e.compareTo(groupe.q()) >= 0) {
                return false;
            }
        }
        return true;
    }
}
