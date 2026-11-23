package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** Envoi des mots de passe par un vrai échange SMTP, avec le serveur de test GreenMail. */
class MessagerieSmtpTest {

    @RegisterExtension
    static final GreenMailExtension SERVEUR = new GreenMailExtension(ServerSetupTest.SMTP);

    private static final Pattern MOT_DE_PASSE = Pattern.compile("Mot de passe : (\\S+)");

    private static MessagerieSmtp messagerie() {
        // Sans TLS : GreenMail n'a pas de certificat reconnu. L'urne, elle, exige TLS par défaut.
        return new MessagerieSmtp(new MessagerieSmtp.Reglages(
                "localhost", ServerSetupTest.SMTP.getPort(), "", "", "urne@cerelios.test", false));
    }

    @Test
    void leSalarieRecoitSonMotDePasseParMail() throws Exception {
        Authentification authentification = new Authentification();
        Inscriptions inscriptions = new Inscriptions(authentification, messagerie());

        assertTrue(inscriptions.inscrire("alice", "alice@cerelios.test", Set.of(Role.ELECTEUR)).envoye());

        MimeMessage[] recus = SERVEUR.getReceivedMessages();
        assertEquals(1, recus.length);
        assertEquals("alice@cerelios.test", recus[0].getAllRecipients()[0].toString());
        assertEquals("urne@cerelios.test", recus[0].getFrom()[0].toString());
        Matcher m = MOT_DE_PASSE.matcher(GreenMailUtil.getBody(recus[0]));
        assertTrue(m.find());
        assertEquals(Optional.of(Set.of(Role.ELECTEUR)), authentification.authentifier("alice", m.group(1)));
    }

    @Test
    void leMotDePasseNApparaitPasDansLeJournal() throws Exception {
        List<String> lignes = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord ligne) {
                lignes.add(ligne.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger journal = Logger.getLogger("fr.cerelios");
        journal.addHandler(capture);
        try {
            new Inscriptions(new Authentification(), messagerie())
                    .inscrire("bob", "bob@cerelios.test", Set.of(Role.ELECTEUR));
        } finally {
            journal.removeHandler(capture);
        }

        Matcher m = MOT_DE_PASSE.matcher(GreenMailUtil.getBody(SERVEUR.getReceivedMessages()[0]));
        assertTrue(m.find());
        assertFalse(lignes.isEmpty());
        assertTrue(lignes.stream().noneMatch(l -> l.contains(m.group(1))), lignes.toString());
    }

    @Test
    void unServeurInjoignableFaitEchouerLEnvoi() {
        MessagerieSmtp injoignable = new MessagerieSmtp(new MessagerieSmtp.Reglages(
                "localhost", 1, "", "", "urne@cerelios.test", false));

        assertThrows(IOException.class, () -> injoignable.envoyer("alice@cerelios.test", "sujet", "corps"));
    }

    @Test
    void lesReglagesNAffichentPasLeMotDePasse() {
        MessagerieSmtp.Reglages reglages =
                new MessagerieSmtp.Reglages("smtp.exemple.fr", 587, "urne", "secret-smtp", "urne@exemple.fr", true);

        assertFalse(reglages.toString().contains("secret-smtp"));
    }
}
