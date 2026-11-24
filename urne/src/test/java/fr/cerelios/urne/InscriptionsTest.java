package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InscriptionsTest {

    private final Authentification authentification = new Authentification();
    private final BoiteDeTest boite = new BoiteDeTest();
    private final Inscriptions inscriptions = new Inscriptions(authentification, boite);

    // Le compte est créé, le mot de passe ne passe que par le mail.
    @Test
    void lInscriptionCreeLeCompteEtEnvoieSonMotDePasseAuSalarie() {
        Inscriptions.Envoi envoi = inscriptions.inscrire("alice", "alice@exemple.fr", Set.of(Role.ELECTEUR));

        assertTrue(envoi.envoye(), envoi.erreur());
        assertEquals(1, boite.envoyes.size());
        String motDePasse = boite.dernierMotDePasse("alice@exemple.fr");
        assertEquals(Optional.of(Set.of(Role.ELECTEUR)), authentification.authentifier("alice", motDePasse));
        assertTrue(authentification.compte("alice").orElseThrow().motDePasseValide());
    }

    @Test
    void unIdentifiantDejaInscritEstRefuse() {
        inscriptions.inscrire("alice", "alice@exemple.fr", Set.of(Role.ELECTEUR));

        IllegalArgumentException refus = assertThrows(IllegalArgumentException.class,
                () -> inscriptions.inscrire("alice", "autre@exemple.fr", Set.of(Role.ELECTEUR)));

        assertEquals("Identifiant déjà inscrit : alice", refus.getMessage());
        // Aucun second mail : le mot de passe d'alice n'a pas changé.
        assertEquals(1, boite.envoyes.size());
    }

    @Test
    void uneAdresseOuUnIdentifiantInvalidesSontRefuses() {
        assertThrows(IllegalArgumentException.class,
                () -> inscriptions.inscrire("alice", "pas-une-adresse", Set.of(Role.ELECTEUR)));
        assertThrows(IllegalArgumentException.class,
                () -> inscriptions.inscrire("alice\nfaux", "alice@exemple.fr", Set.of(Role.ELECTEUR)));
        assertThrows(IllegalArgumentException.class,
                () -> inscriptions.inscrire("alice", "alice@exemple.fr", Set.of()));
        assertTrue(authentification.aucunCompte());
    }

    @Test
    void auPremierLancementLAdministrateurEstCreeEtRecoitSonMotDePasse() {
        Optional<Inscriptions.Envoi> envoi = inscriptions.initialiserAdministrateur("admin", "admin@exemple.fr");

        assertTrue(envoi.orElseThrow().envoye());
        String motDePasse = boite.dernierMotDePasse("admin@exemple.fr");
        assertEquals(Optional.of(Set.of(Role.ADMINISTRATEUR)), authentification.authentifier("admin", motDePasse));
        // Au lancement suivant, rien n'est refait.
        assertEquals(Optional.empty(), inscriptions.initialiserAdministrateur("admin", "admin@exemple.fr"));
        assertEquals(1, boite.envoyes.size());
    }

    @Test
    void siLeMailDeLAdministrateurNEstPasPartiIlEstRenvoyeAuLancementSuivant() {
        boite.enPanne = true;
        assertFalse(inscriptions.initialiserAdministrateur("admin", "admin@exemple.fr").orElseThrow().envoye());
        assertFalse(authentification.compte("admin").orElseThrow().motDePasseValide());

        boite.enPanne = false;
        assertTrue(inscriptions.initialiserAdministrateur("admin", "").orElseThrow().envoye());
        String motDePasse = boite.dernierMotDePasse("admin@exemple.fr");
        assertTrue(authentification.authentifier("admin", motDePasse).isPresent());
    }

    // Les comptes survivent à un redémarrage de l'urne.
    @Test
    void lesComptesSontConservesDUnLancementALAutre(@TempDir Path dossier) throws Exception {
        Path fichier = dossier.resolve("donnees/comptes.db");
        String motDePasse;
        try (BaseComptes base = new BaseComptes(fichier)) {
            Inscriptions premier = new Inscriptions(new Authentification(base), boite);
            premier.inscrire("alice", "alice@exemple.fr", Set.of(Role.ELECTEUR, Role.SCRUTATEUR));
            motDePasse = boite.dernierMotDePasse("alice@exemple.fr");
        }

        try (BaseComptes base = new BaseComptes(fichier)) {
            Authentification apres = new Authentification(base);
            assertEquals(Optional.of(Set.of(Role.ELECTEUR, Role.SCRUTATEUR)),
                    apres.authentifier("alice", motDePasse));
            assertEquals("alice@exemple.fr", apres.compte("alice").orElseThrow().adresse());
            assertThrows(IllegalArgumentException.class,
                    () -> apres.creerCompte("alice", "x@exemple.fr", Set.of(Role.ELECTEUR)));
        }
    }

    @Test
    void laBaseNeContientPasLeMotDePasse(@TempDir Path dossier) throws Exception {
        Path fichier = dossier.resolve("comptes.db");
        try (BaseComptes base = new BaseComptes(fichier)) {
            new Inscriptions(new Authentification(base), boite)
                    .inscrire("alice", "alice@exemple.fr", Set.of(Role.ELECTEUR));
        }
        String motDePasse = boite.dernierMotDePasse("alice@exemple.fr");

        byte[] contenu = java.nio.file.Files.readAllBytes(fichier);
        assertFalse(new String(contenu, java.nio.charset.StandardCharsets.ISO_8859_1).contains(motDePasse));
    }

    @Test
    void unNouveauMotDePasseRemplaceLAncienQuiCesseDeFonctionner() {
        inscriptions.inscrire("alice", "alice@exemple.fr", Set.of(Role.ELECTEUR));
        String ancien = boite.dernierMotDePasse("alice@exemple.fr");

        assertTrue(inscriptions.nouveauMotDePasse("alice").envoye());

        String nouveau = boite.dernierMotDePasse("alice@exemple.fr");
        assertFalse(ancien.equals(nouveau));
        assertTrue(authentification.authentifier("alice", ancien).isEmpty());
        assertTrue(authentification.authentifier("alice", nouveau).isPresent());
        assertThrows(IllegalArgumentException.class, () -> inscriptions.nouveauMotDePasse("inconnu"));
    }

    @Test
    void siLeMailNePartPasLAdministrateurEstAvertiEtLeCompteNAPasDeMotDePasseValide() {
        boite.enPanne = true;

        Inscriptions.Envoi envoi = inscriptions.inscrire("alice", "alice@exemple.fr", Set.of(Role.ELECTEUR));

        assertFalse(envoi.envoye());
        assertTrue(envoi.erreur().contains("le compte n'a pas de mot de passe valide"), envoi.erreur());
        assertFalse(authentification.compte("alice").orElseThrow().motDePasseValide());
    }

    @Test
    void siLeNouveauMotDePasseNePartPasLAncienNeFonctionnePlusNonPlus() {
        inscriptions.inscrire("alice", "alice@exemple.fr", Set.of(Role.ELECTEUR));
        String ancien = boite.dernierMotDePasse("alice@exemple.fr");
        boite.enPanne = true;

        assertFalse(inscriptions.nouveauMotDePasse("alice").envoye());

        assertTrue(authentification.authentifier("alice", ancien).isEmpty());
        assertFalse(authentification.compte("alice").orElseThrow().motDePasseValide());
    }

    @Test
    void unScrutateurQuiABesoinDeSaCleNeRecoitPasDeNouveauMotDePasse() {
        HorlogeControle horloge = new HorlogeControle(Instant.now());
        Organisateur organisateur = new Organisateur(Groupe.RFC_3526, (id, agregat) -> {}, horloge);
        Inscriptions protegees = new Inscriptions(authentification, boite, organisateur::aBesoinDeSaCle);
        protegees.inscrire("carole", "carole@exemple.fr", Set.of(Role.SCRUTATEUR));
        String motDePasse = boite.dernierMotDePasse("carole@exemple.fr");
        PaireDeCles cles = Elgamal.keyGen(Groupe.RFC_3526);

        // Clé publiée, pas encore utilisée.
        organisateur.publierCle("carole", cles.publique());
        assertThrows(IllegalStateException.class, () -> protegees.nouveauMotDePasse("carole"));

        // Référendum lancé, pas encore dépouillé.
        Instant fin = horloge.instant().plusSeconds(60);
        Referundum referundum = organisateur.lancer(
                new Referundum.Question("Q ?", List.of("Non", "Oui")), fin, "carole");
        referundum.deposer("bob", Elgamal.encrypt(Groupe.RFC_3526, cles.publique(), 1));
        horloge.regleHorloge(fin.plusSeconds(1));
        assertThrows(IllegalStateException.class, () -> protegees.nouveauMotDePasse("carole"));
        assertTrue(authentification.authentifier("carole", motDePasse).isPresent());

        // Une fois le résultat publié, la clé ne sert plus.
        organisateur.publierResultat(referundum.id(), "carole", 1);
        assertTrue(protegees.nouveauMotDePasse("carole").envoye());
    }
}
