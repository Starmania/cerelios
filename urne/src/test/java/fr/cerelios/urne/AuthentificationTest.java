package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class AuthentificationTest {

    private static final Set<Role> ELECTEUR = Set.of(Role.ELECTEUR);

    private final Authentification authentification = new Authentification();

    /**
     * Horloge réglable à la main, pour tester le blocage sans attendre 15 minutes.
     */
    private static final class HorlogeMobile extends Clock {
        private Instant maintenant = Instant.parse("2026-01-01T10:00:00Z");

        void avancer(Duration duree) {
            maintenant = maintenant.plus(duree);
        }

        @Override
        public Instant instant() {
            return maintenant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    // Critère d'acceptation 1 d'US-01.
    @Test
    void desIdentifiantsCorrectsDonnentLesRolesDuCompteEtEuxSeuls() {
        authentification.inscrire("alice", "s3cret", ELECTEUR);
        authentification.inscrire("bob", "autre", Set.of(Role.ADMINISTRATEUR));

        assertEquals(Optional.of(ELECTEUR), authentification.authentifier("alice", "s3cret"));
        assertEquals(Optional.of(Set.of(Role.ADMINISTRATEUR)), authentification.authentifier("bob", "autre"));
    }

    @Test
    void unScrutateurPeutAussiEtreElecteur() {
        authentification.inscrire("carole", "s3cret", Set.of(Role.ELECTEUR, Role.SCRUTATEUR));

        assertEquals(
                Optional.of(Set.of(Role.ELECTEUR, Role.SCRUTATEUR)),
                authentification.authentifier("carole", "s3cret"));
    }

    @Test
    void unCompteAAuMoinsUnRoleEtNeCumulePasAdministrateurEtScrutateur() {
        assertThrows(IllegalArgumentException.class, () -> authentification.inscrire("alice", "s3cret", Set.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> authentification.inscrire("alice", "s3cret", Set.of(Role.ADMINISTRATEUR, Role.SCRUTATEUR)));
    }

    // Critère d'acceptation 2 d'US-01.
    @Test
    void unMotDePasseIncorrectEstRefuseEtLEchecEstJournalise() {
        authentification.inscrire("alice", "s3cret", ELECTEUR);
        List<LogRecord> journal = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord ligne) {
                journal.add(ligne);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger logger = Logger.getLogger(Authentification.class.getName());
        logger.addHandler(capture);
        try {
            assertEquals(Optional.empty(), authentification.authentifier("alice", "S3cret"));
        } finally {
            logger.removeHandler(capture);
        }

        assertEquals(1, journal.size());
        assertTrue(journal.get(0).getMessage().contains("alice"));
        assertFalse(journal.get(0).getMessage().contains("S3cret"));
    }

    @Test
    void unIdentifiantInconnuOuUnMotDePasseVideSontRefuses() {
        authentification.inscrire("alice", "s3cret", ELECTEUR);

        assertEquals(Optional.empty(), authentification.authentifier("alice", ""));
        assertEquals(Optional.empty(), authentification.authentifier("bob", "s3cret"));
    }

    @Test
    void unIdentifiantNEstInscritQuUneFois() {
        authentification.inscrire("alice", "s3cret", ELECTEUR);

        assertThrows(
                IllegalArgumentException.class,
                () -> authentification.inscrire("alice", "autre", Set.of(Role.ADMINISTRATEUR)));
        assertEquals(Optional.of(ELECTEUR), authentification.authentifier("alice", "s3cret"));
        assertEquals(Optional.empty(), authentification.authentifier("alice", "autre"));
    }

    @Test
    void unParametreNulEstRefuseToutDeSuite() {
        assertThrows(NullPointerException.class, () -> authentification.inscrire(null, "s3cret", ELECTEUR));
        assertThrows(NullPointerException.class, () -> authentification.inscrire("alice", null, ELECTEUR));
        assertThrows(NullPointerException.class, () -> authentification.inscrire("alice", "s3cret", null));
        assertThrows(NullPointerException.class, () -> authentification.authentifier(null, "s3cret"));
        assertThrows(NullPointerException.class, () -> authentification.authentifier("alice", null));
    }

    @Test
    void quatriemeTentativeRefuseeSansVerifierLeMotDePasse() {
        HorlogeMobile horloge = new HorlogeMobile();
        Authentification auth = new Authentification(horloge);
        auth.inscrire("alice", "bon", ELECTEUR);

        for (int i = 0; i < 3; i++) {
            assertTrue(auth.authentifier("alice", "faux").isEmpty());
        }
        horloge.avancer(Duration.ofMinutes(14));
        assertTrue(auth.authentifier("alice", "bon").isEmpty());

        horloge.avancer(Duration.ofMinutes(2));
        assertEquals(Optional.of(ELECTEUR), auth.authentifier("alice", "bon"));
    }

    @Test
    void unSuccesRemetLeCompteurAZero() {
        Authentification auth = new Authentification(new HorlogeMobile());
        auth.inscrire("alice", "bon", ELECTEUR);

        auth.authentifier("alice", "faux");
        auth.authentifier("alice", "faux");
        assertTrue(auth.authentifier("alice", "bon").isPresent());

        auth.authentifier("alice", "faux");
        auth.authentifier("alice", "faux");
        assertTrue(auth.authentifier("alice", "bon").isPresent());
    }

    @Test
    void leBlocageNeTouchePasLesAutresIdentifiants() {
        Authentification auth = new Authentification(new HorlogeMobile());
        auth.inscrire("alice", "bon", ELECTEUR);
        auth.inscrire("bob", "bon", ELECTEUR);

        for (int i = 0; i < 3; i++) {
            auth.authentifier("alice", "faux");
        }
        assertTrue(auth.authentifier("alice", "bon").isEmpty());
        assertTrue(auth.authentifier("bob", "bon").isPresent());
    }

    @Test
    void unIdentifiantInconnuEstBloqueAussi() {
        HorlogeMobile horloge = new HorlogeMobile();
        Authentification auth = new Authentification(horloge);

        for (int i = 0; i < 3; i++) {
            auth.authentifier("fantome", "x");
        }
        auth.inscrire("fantome", "bon", ELECTEUR);
        assertTrue(auth.authentifier("fantome", "bon").isEmpty());

        horloge.avancer(Duration.ofMinutes(15));
        assertTrue(auth.authentifier("fantome", "bon").isPresent());
    }

    @Test
    void laTableDesEchecsNeGrossitPasSansLimite() {
        HorlogeMobile horloge = new HorlogeMobile();
        // Table de 2 entrées : chaque tentative coûte un calcul PBKDF2 complet.
        Authentification auth = new Authentification(horloge, 2);
        auth.inscrire("alice", "bon", ELECTEUR);

        auth.authentifier("fantome0", "x");
        auth.authentifier("fantome1", "x");
        // La table est pleine : un troisième identifiant inconnu n'est plus suivi, ni donc bloqué.
        for (int i = 0; i < 3; i++) {
            auth.authentifier("fantome2", "x");
        }
        assertTrue(auth.blocageRestant("fantome2").isEmpty());
        // Un compte réel reste suivi et bloquable malgré la table pleine.
        for (int i = 0; i < 3; i++) {
            auth.authentifier("alice", "faux");
        }
        assertTrue(auth.authentifier("alice", "bon").isEmpty());
        assertTrue(auth.blocageRestant("alice").isPresent());
    }
}
