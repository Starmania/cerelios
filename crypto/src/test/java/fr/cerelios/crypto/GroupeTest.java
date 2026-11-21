package fr.cerelios.crypto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GroupeTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;

    @Test
    void leGenerateurEtSesPuissancesSontDansLeSousGroupe() {
        assertTrue(GROUPE.contient(GROUPE.g()));
        assertTrue(GROUPE.contient(GROUPE.g().modPow(GROUPE.tirerExposant(), GROUPE.p())));
    }

    @Test
    void lesValeursHorsDuSousGroupeSontEcartees() {
        BigInteger p = GROUPE.p();

        assertFalse(GROUPE.contient(BigInteger.ZERO));
        assertFalse(GROUPE.contient(p));
        // p - 1 est dans [1, p - 1] mais d'ordre 2.
        assertFalse(GROUPE.contient(p.subtract(BigInteger.ONE)));
    }
}
