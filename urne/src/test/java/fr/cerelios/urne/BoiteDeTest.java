package fr.cerelios.urne;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Messagerie des tests : garde les mails au lieu de les envoyer, ou échoue à la demande. */
final class BoiteDeTest implements Messagerie {

    record Mail(String adresse, String sujet, String corps) {
    }

    private static final Pattern MOT_DE_PASSE = Pattern.compile("Mot de passe : (\\S+)");

    final List<Mail> envoyes = new ArrayList<>();
    boolean enPanne;

    @Override
    public synchronized void envoyer(String adresse, String sujet, String corps) throws IOException {
        if (enPanne) {
            throw new IOException("serveur de mail injoignable");
        }
        envoyes.add(new Mail(adresse, sujet, corps));
    }

    /** Mot de passe contenu dans le dernier mail envoyé à {@code adresse}. */
    synchronized String dernierMotDePasse(String adresse) {
        for (int i = envoyes.size() - 1; i >= 0; i--) {
            if (envoyes.get(i).adresse().equals(adresse)) {
                Matcher m = MOT_DE_PASSE.matcher(envoyes.get(i).corps());
                if (m.find()) {
                    return m.group(1);
                }
            }
        }
        throw new AssertionError("Aucun mot de passe envoyé à " + adresse);
    }
}
