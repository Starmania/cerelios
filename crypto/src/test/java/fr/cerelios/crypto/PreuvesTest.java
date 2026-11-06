package fr.cerelios.crypto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import java.math.BigInteger;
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

    private static void refuseNul(Executable appel) {
        assertThrows(NullPointerException.class, appel);
    }
}
