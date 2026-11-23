package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.messages.CompteInscrit;
import fr.cerelios.protocole.messages.DemandeInscription;
import fr.cerelios.protocole.messages.DemandeListeComptes;
import fr.cerelios.protocole.messages.DemandeNouveauMotDePasse;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseInscription;
import fr.cerelios.protocole.messages.ReponseListeComptes;
import fr.cerelios.protocole.messages.ReponseNouveauMotDePasse;
import fr.cerelios.protocole.messages.RoleCompte;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Inscription d'un salarié à travers les messages de l'urne. */
class InscriptionServeurTest {

    private final BoiteDeTest boite = new BoiteDeTest();
    private Authentification authentification;
    private ServeurUrne serveur;

    @BeforeEach
    void demarrer() {
        authentification = new Authentification();
        authentification.inscrire("admin", "adm1n", Set.of(Role.ADMINISTRATEUR));
        authentification.inscrire("bob", "b0b", Set.of(Role.ELECTEUR));
        serveur = new ServeurUrne(0, authentification, new Organisateur(Groupe.RFC_3526, (id, agregat) -> {}),
                new Inscriptions(authentification, boite));
    }

    @Test
    void unAdministrateurInscritUnSalarieSansVoirSonMotDePasse() {
        ReponseInscription reponse = inscrire("admin", "adm1n", "carole", RoleCompte.ROLE_SCRUTATEUR);

        assertTrue(reponse.getAcceptee(), reponse.getErreur());
        assertTrue(reponse.getMailEnvoye());
        String motDePasse = boite.dernierMotDePasse("carole@exemple.fr");
        // Rien dans la réponse ne contient le mot de passe.
        assertFalse(reponse.toString().contains(motDePasse));
        assertEquals(Set.of(Role.SCRUTATEUR), authentification.authentifier("carole", motDePasse).orElseThrow());
    }

    @Test
    void seulUnAdministrateurAuthentifiePeutInscrire() {
        for (ReponseInscription reponse : List.of(
                inscrire("bob", "b0b", "carole", RoleCompte.ROLE_ELECTEUR),
                inscrire("admin", "faux", "carole", RoleCompte.ROLE_ELECTEUR))) {
            assertFalse(reponse.getAcceptee());
            assertEquals("Compte non autorisé", reponse.getErreur());
        }
        assertTrue(authentification.compte("carole").isEmpty());
        assertTrue(boite.envoyes.isEmpty());
    }

    @Test
    void unIdentifiantDejaInscritEstRefuseAvecSaRaison() {
        ReponseInscription reponse = inscrire("admin", "adm1n", "bob", RoleCompte.ROLE_ELECTEUR);

        assertFalse(reponse.getAcceptee());
        assertEquals("Identifiant déjà inscrit : bob", reponse.getErreur());
    }

    @Test
    void lAdministrateurVoitLesComptesSansLeursMotsDePasse() {
        inscrire("admin", "adm1n", "carole", RoleCompte.ROLE_ELECTEUR);

        ReponseListeComptes reponse = serveur.traiterMessage(Message.newBuilder().setDemandeListeComptes(
                DemandeListeComptes.newBuilder().setIdentifiant("admin").setMotDePasse("adm1n")).build())
                .getReponseListeComptes();

        assertEquals(List.of("admin", "bob", "carole"),
                reponse.getComptesList().stream().map(CompteInscrit::getIdentifiant).toList());
        assertEquals("carole@exemple.fr", reponse.getComptes(2).getAdresseMail());
        assertTrue(reponse.getComptes(2).getMotDePasseValide());
    }

    @Test
    void sansMessagerieLInscriptionEstRefusee() {
        ServeurUrne sansMail = new ServeurUrne(0, authentification,
                new Organisateur(Groupe.RFC_3526, (id, agregat) -> {}));

        ReponseInscription reponse = sansMail.traiterMessage(demande("admin", "adm1n", "carole",
                RoleCompte.ROLE_ELECTEUR)).getReponseInscription();

        assertFalse(reponse.getAcceptee());
        assertTrue(authentification.compte("carole").isEmpty());
    }

    @Test
    void seulUnAdministrateurDemandeUnNouveauMotDePasse() {
        inscrire("admin", "adm1n", "carole", RoleCompte.ROLE_ELECTEUR);
        String ancien = boite.dernierMotDePasse("carole@exemple.fr");

        assertEquals("Compte non autorisé", renouveler("bob", "b0b", "carole").getErreur());
        assertTrue(authentification.authentifier("carole", ancien).isPresent());

        ReponseNouveauMotDePasse reponse = renouveler("admin", "adm1n", "carole");
        assertTrue(reponse.getEnvoye(), reponse.getErreur());
        assertTrue(authentification.authentifier("carole", ancien).isEmpty());
        assertTrue(authentification.authentifier("carole", boite.dernierMotDePasse("carole@exemple.fr")).isPresent());
    }

    private ReponseNouveauMotDePasse renouveler(String identifiant, String motDePasse, String compte) {
        return serveur.traiterMessage(Message.newBuilder().setDemandeNouveauMotDePasse(
                DemandeNouveauMotDePasse.newBuilder()
                        .setIdentifiant(identifiant)
                        .setMotDePasse(motDePasse)
                        .setCompte(compte)).build())
                .getReponseNouveauMotDePasse();
    }

    private ReponseInscription inscrire(String identifiant, String motDePasse, String compte, RoleCompte role) {
        return serveur.traiterMessage(demande(identifiant, motDePasse, compte, role)).getReponseInscription();
    }

    private static Message demande(String identifiant, String motDePasse, String compte, RoleCompte role) {
        return Message.newBuilder().setDemandeInscription(DemandeInscription.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setCompte(compte)
                .setAdresseMail(compte + "@exemple.fr")
                .addRoles(role)).build();
    }
}
