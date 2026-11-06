package fr.cerelios.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GroupeTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;

    @Test
    void leDefiEstUnExposantQuiNeDependQueDeSesEntrees() {
        BigInteger defi = GROUPE.defi("domaine", BigInteger.TWO, BigInteger.TEN);

        assertEquals(defi, GROUPE.defi("domaine", BigInteger.TWO, BigInteger.TEN));
        assertTrue(defi.signum() >= 0 && defi.compareTo(GROUPE.q()) < 0);
    }

    @Test
    void leDefiChangeAvecLeDomaineOuLesElements() {
        BigInteger defi = GROUPE.defi("domaine", BigInteger.TWO, BigInteger.TEN);

        assertNotEquals(defi, GROUPE.defi("autre", BigInteger.TWO, BigInteger.TEN));
        assertNotEquals(defi, GROUPE.defi("domaine", BigInteger.TEN, BigInteger.TWO));
    }

    @Test
    void deuxSuitesDifferentesNeSeConfondentPas() {
        // Sans les longueurs, (0x01, 0x0203) et (0x0102, 0x03) donneraient les mêmes octets.
        BigInteger a = GROUPE.defi("d", BigInteger.valueOf(0x01), BigInteger.valueOf(0x0203));
        BigInteger b = GROUPE.defi("d", BigInteger.valueOf(0x0102), BigInteger.valueOf(0x03));

        assertNotEquals(a, b);
    }
}
