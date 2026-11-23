package fr.cerelios.urne;

import java.security.SecureRandom;

/**
 * Mots de passe tirés par l'urne : 18 caractères pris uniformément dans un alphabet de 32,
 * soit 90 bits d'entropie. L'alphabet (base 32 de Crockford, en minuscules) évite les caractères
 * qui se confondent à la lecture : i, l, o et u en sont absents.
 */
public final class MotsDePasse {

    static final String ALPHABET = "0123456789abcdefghjkmnpqrstvwxyz";
    static final int LONGUEUR = 18;
    /** log2(32) = 5 bits par caractère. */
    public static final int BITS_ENTROPIE = LONGUEUR * 5;

    private static final SecureRandom ALEA = new SecureRandom();

    private MotsDePasse() {
    }

    /** Un nouveau mot de passe, en trois groupes de six caractères séparés par des tirets. */
    public static String tirer() {
        StringBuilder mot = new StringBuilder(LONGUEUR + 2);
        for (int i = 0; i < LONGUEUR; i++) {
            if (i > 0 && i % 6 == 0) {
                mot.append('-');
            }
            // 32 divise 2^31 : nextInt(32) est uniforme, sans biais de modulo.
            mot.append(ALPHABET.charAt(ALEA.nextInt(ALPHABET.length())));
        }
        return mot.toString();
    }
}
