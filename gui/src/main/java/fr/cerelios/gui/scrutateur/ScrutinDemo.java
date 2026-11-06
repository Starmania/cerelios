package fr.cerelios.gui.scrutateur;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.crypto.Preuves.PreuveDechiffrement;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scrutin simulé pour la démonstration : les autres scrutateurs et les vérifications de l'urne
 * tournent en local, avec la vraie cryptographie. À remplacer par les échanges avec l'urne.
 */
public final class ScrutinDemo {

    public static final Groupe GROUPE = Groupe.RFC_3526;

    /** Part publique d'un scrutateur telle que l'urne l'a reçue, et le verdict sur sa preuve. */
    public record Part(String scrutateur, BigInteger publique, boolean preuveValide) {}

    /** Déchiffrement partiel d'un scrutateur reçu par l'urne, et le verdict sur sa preuve. */
    public record Partiel(String scrutateur, BigInteger valeur, boolean preuveValide) {}

    /** Résultat du dépouillement. */
    public record Resultat(int oui, int non) {}

    private static final int ELECTEURS = 12;

    private final String referendum;
    private final Map<String, PaireDeCles> autres = new LinkedHashMap<>();
    // Parts publiques acceptées par l'urne, pour vérifier les déchiffrements partiels.
    private final Map<String, BigInteger> publiques = new HashMap<>();
    private Chiffre agregat;

    public ScrutinDemo(String referendum) {
        this.referendum = referendum;
        for (String nom : List.of("scrutateur-b", "scrutateur-c")) {
            autres.put(nom, Elgamal.keyGen(GROUPE));
        }
    }

    /** Contexte des preuves de {@code scrutateur} : elles ne valent que pour ce référendum. */
    public String contexte(String scrutateur) {
        return referendum + "/" + scrutateur;
    }

    /** Parts reçues par l'urne : celle de {@code scrutateur}, puis celles des autres. */
    public List<Part> parts(String scrutateur, BigInteger publique, PreuveSchnorr preuve) {
        List<Part> parts = new ArrayList<>();
        parts.add(verifier(scrutateur, publique, preuve));
        autres.forEach(
                (nom, cles) ->
                        parts.add(
                                verifier(
                                        nom,
                                        cles.publique(),
                                        Preuves.prouverConnaissance(GROUPE, cles, contexte(nom)))));
        return parts;
    }

    /**
     * Clôt le scrutin : {@value #ELECTEURS} électeurs fictifs votent avec la clé du référendum, et
     * l'urne agrège leurs bulletins. Renvoie l'agrégat publié.
     */
    public Chiffre cloturer() {
        BigInteger cle = Elgamal.combineCles(GROUPE, List.copyOf(publiques.values()));
        SecureRandom alea = new SecureRandom();
        agregat = Elgamal.encrypt(GROUPE, cle, alea.nextInt(2));
        for (int i = 1; i < ELECTEURS; i++) {
            agregat = Elgamal.agrege(GROUPE, agregat, Elgamal.encrypt(GROUPE, cle, alea.nextInt(2)));
        }
        return agregat;
    }

    /** Déchiffrements partiels reçus par l'urne : celui de {@code scrutateur}, puis ceux des autres. */
    public List<Partiel> partiels(String scrutateur, BigInteger valeur, PreuveDechiffrement preuve) {
        List<Partiel> partiels = new ArrayList<>();
        partiels.add(verifier(scrutateur, valeur, preuve));
        autres.forEach(
                (nom, cles) ->
                        partiels.add(
                                verifier(
                                        nom,
                                        Elgamal.dechiffrementPartiel(GROUPE, agregat, cles.secrete()),
                                        Preuves.prouverDechiffrement(
                                                GROUPE, cles, agregat, contexte(nom)))));
        return partiels;
    }

    /**
     * Combine les déchiffrements partiels dont la preuve est valide.
     *
     * @throws DechiffrementImpossibleException s'il en manque un
     */
    public Resultat depouiller(List<Partiel> partiels) throws DechiffrementImpossibleException {
        List<BigInteger> valides =
                partiels.stream().filter(Partiel::preuveValide).map(Partiel::valeur).toList();
        int oui = Elgamal.decrypt(GROUPE, agregat, valides, ELECTEURS);
        return new Resultat(oui, ELECTEURS - oui);
    }

    /** Clé du référendum, calculée à partir des seules parts dont la preuve est valide. */
    public static BigInteger cle(List<Part> parts) {
        return Elgamal.combineCles(
                GROUPE, parts.stream().filter(Part::preuveValide).map(Part::publique).toList());
    }

    /** Début et fin de l'écriture hexadécimale de {@code x}, assez pour la reconnaître. */
    public static String abreger(BigInteger x) {
        String hex = x.toString(16);
        return hex.length() <= 16 ? hex : hex.substring(0, 8) + "…" + hex.substring(hex.length() - 8);
    }

    private Part verifier(String scrutateur, BigInteger publique, PreuveSchnorr preuve) {
        boolean valide = Preuves.verifierConnaissance(GROUPE, publique, preuve, contexte(scrutateur));
        if (valide) {
            publiques.put(scrutateur, publique);
        }
        return new Part(scrutateur, publique, valide);
    }

    private Partiel verifier(String scrutateur, BigInteger valeur, PreuveDechiffrement preuve) {
        BigInteger publique = publiques.get(scrutateur);
        return new Partiel(
                scrutateur,
                valeur,
                publique != null
                        && Preuves.verifierDechiffrement(
                                GROUPE, publique, agregat, valeur, preuve, contexte(scrutateur)));
    }
}
