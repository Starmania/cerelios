package fr.cerelios.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Preuves.PreuveDechiffrement;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class PreuvesTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final BigInteger P = GROUPE.p();

    // Critère d'acceptation 4 d'US-21.
    @Test
    void laPreuveDeConnaissanceSeVerifie() {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        PreuveSchnorr preuve = Preuves.prouverConnaissance(GROUPE, cles, "ref/alice");

        assertTrue(Preuves.verifierConnaissance(GROUPE, cles.publique(), preuve, "ref/alice"));
    }

    @Test
    void laPreuveDeConnaissanceNeVautQuePourSaCleEtSonContexte() {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        PreuveSchnorr preuve = Preuves.prouverConnaissance(GROUPE, cles, "ref/alice");

        assertFalse(Preuves.verifierConnaissance(GROUPE, cles.publique(), preuve, "ref/bob"));
        assertFalse(
                Preuves.verifierConnaissance(
                        GROUPE, Elgamal.keyGen(GROUPE).publique(), preuve, "ref/alice"));
        assertFalse(
                Preuves.verifierConnaissance(
                        GROUPE,
                        cles.publique(),
                        new PreuveSchnorr(preuve.defi(), preuve.reponse().add(BigInteger.ONE)),
                        "ref/alice"));
    }

    @Test
    void laPreuveDeConnaissanceRefuseUneCleOuUnExposantHorsLimites() {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        PreuveSchnorr preuve = Preuves.prouverConnaissance(GROUPE, cles, "ctx");

        assertFalse(
                Preuves.verifierConnaissance(GROUPE, P.subtract(BigInteger.ONE), preuve, "ctx"));
        assertFalse(Preuves.verifierConnaissance(GROUPE, BigInteger.ZERO, preuve, "ctx"));
        assertFalse(
                Preuves.verifierConnaissance(
                        GROUPE,
                        cles.publique(),
                        new PreuveSchnorr(preuve.defi(), preuve.reponse().add(GROUPE.q())),
                        "ctx"));
    }

    @Test
    void unDechiffrementPartielCorrectSeProuve() {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        Chiffre chiffre = Elgamal.encrypt(GROUPE, cles.publique(), 1);
        BigInteger partiel = Elgamal.dechiffrementPartiel(GROUPE, chiffre, cles.secrete());

        PreuveDechiffrement preuve = Preuves.prouverDechiffrement(GROUPE, cles, chiffre, "ctx");

        assertTrue(
                Preuves.verifierDechiffrement(
                        GROUPE, cles.publique(), chiffre, partiel, preuve, "ctx"));
        assertFalse(
                Preuves.verifierDechiffrement(
                        GROUPE, cles.publique(), chiffre, partiel, preuve, "autre"));
        assertFalse(
                Preuves.verifierDechiffrement(
                        GROUPE, Elgamal.keyGen(GROUPE).publique(), chiffre, partiel, preuve, "ctx"));
    }

    @Test
    void unDechiffrementPartielForgeEstDetecte() {
        // Le scrutateur renvoie v · g^(-7) pour faire publier 7.
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        Chiffre chiffre = Elgamal.encrypt(GROUPE, cles.publique(), 1);
        BigInteger forge = chiffre.v().multiply(GROUPE.g().pow(7).modInverse(P)).mod(P);

        PreuveDechiffrement preuve = Preuves.prouverDechiffrement(GROUPE, cles, chiffre, "ctx");

        assertFalse(
                Preuves.verifierDechiffrement(
                        GROUPE, cles.publique(), chiffre, forge, preuve, "ctx"));
    }

    @Test
    void unDechiffrementPartielHorsDuGroupeEstRefuse() {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        Chiffre chiffre = Elgamal.encrypt(GROUPE, cles.publique(), 0);
        PreuveDechiffrement preuve = Preuves.prouverDechiffrement(GROUPE, cles, chiffre, "ctx");

        assertFalse(
                Preuves.verifierDechiffrement(
                        GROUPE, cles.publique(), chiffre, BigInteger.ZERO, preuve, "ctx"));
        assertFalse(
                Preuves.verifierDechiffrement(
                        GROUPE, cles.publique(), chiffre, P.subtract(BigInteger.ONE), preuve, "ctx"));
    }

    // Critères d'acceptation 1 et 2 d'US-25 : chacun prouve sa part, puis on combine.
    @Test
    void troisScrutateursProuventLeurPartPuisLaCombinaisonDonneLeResultat()
            throws DechiffrementImpossibleException {
        List<PaireDeCles> scrutateurs =
                List.of(Elgamal.keyGen(GROUPE), Elgamal.keyGen(GROUPE), Elgamal.keyGen(GROUPE));
        BigInteger cle =
                Elgamal.combineCles(
                        GROUPE, scrutateurs.stream().map(PaireDeCles::publique).toList());
        Chiffre agregat = Elgamal.encrypt(GROUPE, cle, 1);
        for (int vote : new int[] {0, 1, 1, 0}) {
            agregat = Elgamal.agrege(GROUPE, agregat, Elgamal.encrypt(GROUPE, cle, vote));
        }

        List<BigInteger> partiels = new ArrayList<>();
        for (PaireDeCles s : scrutateurs) {
            BigInteger partiel = Elgamal.dechiffrementPartiel(GROUPE, agregat, s.secrete());
            PreuveDechiffrement preuve = Preuves.prouverDechiffrement(GROUPE, s, agregat, "ref");
            assertTrue(
                    Preuves.verifierDechiffrement(
                            GROUPE, s.publique(), agregat, partiel, preuve, "ref"));
            partiels.add(partiel);
        }

        assertEquals(3, Elgamal.decrypt(GROUPE, agregat, partiels, 5));
    }

    @Test
    void lesPreuvesDeConnaissanceRefusentUnParametreNul() {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        PreuveSchnorr preuve = Preuves.prouverConnaissance(GROUPE, cles, "ctx");
        BigInteger y = cles.publique();

        refuseNul(() -> Preuves.prouverConnaissance(null, cles, "ctx"));
        refuseNul(() -> Preuves.prouverConnaissance(GROUPE, null, "ctx"));
        refuseNul(() -> Preuves.prouverConnaissance(GROUPE, cles, null));

        refuseNul(() -> Preuves.verifierConnaissance(null, y, preuve, "ctx"));
        refuseNul(() -> Preuves.verifierConnaissance(GROUPE, null, preuve, "ctx"));
        refuseNul(() -> Preuves.verifierConnaissance(GROUPE, y, null, "ctx"));
        refuseNul(() -> Preuves.verifierConnaissance(GROUPE, y, preuve, null));
    }

    @Test
    void lesPreuvesDeDechiffrementRefusentUnParametreNul() {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        BigInteger y = cles.publique();
        Chiffre chiffre = Elgamal.encrypt(GROUPE, y, 1);
        BigInteger d = Elgamal.dechiffrementPartiel(GROUPE, chiffre, cles.secrete());
        PreuveDechiffrement preuve = Preuves.prouverDechiffrement(GROUPE, cles, chiffre, "ctx");

        refuseNul(() -> Preuves.prouverDechiffrement(null, cles, chiffre, "ctx"));
        refuseNul(() -> Preuves.prouverDechiffrement(GROUPE, null, chiffre, "ctx"));
        refuseNul(() -> Preuves.prouverDechiffrement(GROUPE, cles, null, "ctx"));
        refuseNul(() -> Preuves.prouverDechiffrement(GROUPE, cles, chiffre, null));

        refuseNul(() -> Preuves.verifierDechiffrement(null, y, chiffre, d, preuve, "ctx"));
        refuseNul(() -> Preuves.verifierDechiffrement(GROUPE, null, chiffre, d, preuve, "ctx"));
        refuseNul(() -> Preuves.verifierDechiffrement(GROUPE, y, null, d, preuve, "ctx"));
        refuseNul(() -> Preuves.verifierDechiffrement(GROUPE, y, chiffre, null, preuve, "ctx"));
        refuseNul(() -> Preuves.verifierDechiffrement(GROUPE, y, chiffre, d, null, "ctx"));
        refuseNul(() -> Preuves.verifierDechiffrement(GROUPE, y, chiffre, d, preuve, null));
    }

    private static void refuseNul(Executable appel) {
        assertThrows(NullPointerException.class, appel);
    }
}
