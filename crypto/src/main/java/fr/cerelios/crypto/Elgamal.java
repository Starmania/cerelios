package fr.cerelios.crypto;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.TestOnly;

/** Chiffrement Elgamal homomorphe. */
public final class Elgamal {

    private Elgamal() {}

    /**
     * Part de clé d'un scrutateur. {@code secrete} ne quitte jamais son programme ; seule {@code
     * publique} est envoyée à l'urne.
     */
    public record PaireDeCles(BigInteger secrete, BigInteger publique) {

        /** N'affiche pas la clé secrète, pour qu'elle ne finisse pas dans un journal. */
        @Override
        public String toString() {
            return "PaireDeCles[publique=" + publique + "]";
        }
    }

    /** Vote chiffré : u = g^r mod p et v = g^vote · y^r mod p. */
    public record Chiffre(BigInteger u, BigInteger v) {

        public Chiffre {
            Objects.requireNonNull(u, "u");
            Objects.requireNonNull(v, "v");
        }

        /**
         * Empreinte du chiffré : SHA-256 de u puis de v, chacun précédé de sa longueur, en
         * hexadécimal. Elle identifie le bulletin sans rien dire du vote : deux chiffrés du même
         * vote ont des empreintes différentes.
         */
        public String empreinte() {
            MessageDigest sha256;
            try {
                sha256 = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 indisponible dans ce JDK", e);
            }
            for (BigInteger composante : new BigInteger[] {u, v}) {
                byte[] octets = composante.toByteArray();
                // Sans la longueur, deux chiffrés différents pourraient donner les mêmes octets.
                sha256.update(ByteBuffer.allocate(Integer.BYTES).putInt(octets.length).array());
                sha256.update(octets);
            }
            return HexFormat.of().formatHex(sha256.digest());
        }
    }

    /** Génère une part de clé : x tiré au hasard, y = g^x mod p. */
    public static PaireDeCles keyGen(Groupe groupe) {
        return keyGen(groupe, groupe.tirerExposant());
    }

    /** Comme {@link #keyGen(Groupe)}, avec un aléa choisi : réservé aux tests. */
    @TestOnly
    static PaireDeCles keyGen(Groupe groupe, SecureRandom alea) {
        return keyGen(groupe, groupe.tirerExposant(alea));
    }

    private static PaireDeCles keyGen(Groupe groupe, BigInteger x) {
        return new PaireDeCles(x, groupe.g().modPow(x, groupe.p()));
    }

    /**
     * Clé d'un référendum : produit des parts publiques de ses scrutateurs, y = y1 × y2 × … mod p.
     * Déchiffrer demande alors la part secrète de chacun.
     *
     * @throws IllegalArgumentException si une part ou leur produit n'est pas une clé valide : c'est
     *     le cas d'un produit vide, ou d'une part qui annule celle d'un autre scrutateur
     */
    public static BigInteger combineCles(Groupe groupe, Collection<BigInteger> parts) {
        Objects.requireNonNull(groupe, "groupe");
        Objects.requireNonNull(parts, "parts");
        parts.forEach(part -> verifieCle(groupe, part));
        BigInteger y = parts.stream().reduce(BigInteger.ONE, (a, b) -> a.multiply(b).mod(groupe.p()));
        verifieCle(groupe, y);
        return y;
    }

    /**
     * Vérifie une clé publique ou une part de clé.
     *
     * @throws IllegalArgumentException si {@code y} vaut 1 ou sort du sous-groupe d'ordre q
     */
    public static void verifieCle(Groupe groupe, BigInteger y) {
        // Avec une clé hors du sous-groupe d'ordre q (1 ou p - 1 par exemple), v révélerait le vote.
        if (y.equals(BigInteger.ONE) || !groupe.contient(y)) {
            throw new IllegalArgumentException("Clé publique hors du sous-groupe d'ordre q");
        }
    }

    /**
     * Chiffre un vote 0 ou 1 avec la clé {@code y} du référendum. Le vote est placé en exposant
     * pour que le produit de deux chiffrés soit un chiffré de la somme des votes.
     */
    public static Chiffre encrypt(Groupe groupe, BigInteger y, int vote) {
        return encrypt(groupe, y, vote, groupe.tirerExposant());
    }

    /** Comme {@link #encrypt(Groupe, BigInteger, int)}, avec un aléa choisi : réservé aux tests. */
    @TestOnly
    static Chiffre encrypt(Groupe groupe, BigInteger y, int vote, SecureRandom alea) {
        return encrypt(groupe, y, vote, groupe.tirerExposant(alea));
    }

    private static Chiffre encrypt(Groupe groupe, BigInteger y, int vote, BigInteger r) {
        if (vote != 0 && vote != 1) {
            throw new IllegalArgumentException("Le vote doit valoir 0 ou 1");
        }
        BigInteger p = groupe.p();
        verifieCle(groupe, y);
        BigInteger gVote = vote == 1 ? groupe.g() : BigInteger.ONE;
        return new Chiffre(groupe.g().modPow(r, p), gVote.multiply(y.modPow(r, p)).mod(p));
    }

    /**
     * Agrège deux chiffrés en (u × u′ mod p, v × v′ mod p), qui chiffre la somme de leurs votes.
     * Le calcul n'utilise aucun secret : chacun peut le refaire à partir des bulletins publiés.
     *
     * @throws IllegalArgumentException si une composante de {@code a} ou {@code b} est hors du
     *     sous-groupe d'ordre q
     */
    public static Chiffre agrege(Groupe groupe, Chiffre a, Chiffre b) {
        Objects.requireNonNull(groupe, "groupe");
        // Un seul chiffré hors du sous-groupe, (0, 0) par exemple, rendrait l'agrégat indéchiffrable.
        verifie(groupe, Objects.requireNonNull(a, "a"));
        verifie(groupe, Objects.requireNonNull(b, "b"));
        BigInteger p = groupe.p();
        return new Chiffre(a.u().multiply(b.u()).mod(p), a.v().multiply(b.v()).mod(p));
    }

    private static void verifie(Groupe groupe, Chiffre chiffre) {
        if (!groupe.contient(Objects.requireNonNull(chiffre.u(), "u"))
                || !groupe.contient(Objects.requireNonNull(chiffre.v(), "v"))) {
            throw new IllegalArgumentException("Chiffré hors du sous-groupe d'ordre q");
        }
    }

    /**
     * Déchiffrement partiel d'un scrutateur : u^x mod p, calculé avec sa part secrète {@code x}. Il
     * ne suffit pas à déchiffrer tant qu'il manque la part d'un autre scrutateur.
     */
    public static BigInteger dechiffrementPartiel(Groupe groupe, Chiffre chiffre, BigInteger x) {
        // u n'est pas vérifié : hors du sous-groupe d'ordre q, u^x révélerait la parité de x.
        return chiffre.u().modPow(x, groupe.p());
    }

    /**
     * Combine les déchiffrements partiels de tous les scrutateurs et retrouve la somme des votes :
     * g^somme = v / (produit des u^x) mod p, la somme étant cherchée de 0 à {@code borne}.
     *
     * <p>Les déchiffrements partiels ne sont pas vérifiés ici. Un scrutateur qui forge le sien fait
     * renvoyer la somme de son choix, sans erreur : chacun doit d'abord être accepté avec sa preuve
     * ({@link Preuves#verifierDechiffrement}).
     *
     * @throws IllegalArgumentException si un déchiffrement partiel est nul modulo p
     * @throws DechiffrementImpossibleException si aucune somme de 0 à {@code borne} ne convient :
     *     il manque une part, une part est erronée ou la somme sort de cet intervalle
     */
    public static int decrypt(Groupe groupe, Chiffre chiffre, List<BigInteger> partiels, int borne)
            throws DechiffrementImpossibleException {
        BigInteger p = groupe.p();
        BigInteger masque =
                partiels.stream().reduce(BigInteger.ONE, (a, b) -> a.multiply(b).mod(p));
        if (masque.signum() == 0) {
            throw new IllegalArgumentException("Déchiffrement partiel nul modulo p");
        }
        BigInteger gSomme = chiffre.v().multiply(masque.modInverse(p)).mod(p);
        // Recherche exhaustive : suffit tant que la borne est le nombre d'électeurs.
        BigInteger puissance = BigInteger.ONE;
        for (int somme = 0; somme <= borne; somme++) {
            if (puissance.equals(gSomme)) {
                return somme;
            }
            puissance = puissance.multiply(groupe.g()).mod(p);
        }
        throw new DechiffrementImpossibleException("Aucune somme entre 0 et " + borne + " ne correspond");
    }
}
