package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.DemandeLancement;
import fr.cerelios.protocole.messages.DemandePublicationCle;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.ReponseLancement;
import fr.cerelios.protocole.messages.ReponsePublicationCle;
import fr.cerelios.protocole.messages.RoleCompte;
import fr.cerelios.protocole.messages.TestDemande;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ServeurUrneTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final long DANS_UNE_HEURE = Instant.now().getEpochSecond() + 3600;

    private static ServeurUrne serveur;

    @BeforeAll
    static void inscrireLesComptes() {
        Authentification authentification = new Authentification();
        authentification.inscrire("carole", "s3cret", Set.of(Role.ELECTEUR, Role.SCRUTATEUR));
        authentification.inscrire("alice", "adm1n", Set.of(Role.ADMINISTRATEUR));
        serveur = new ServeurUrne(0, authentification, new Organisateur(GROUPE, agregat -> {}));
    }

    @Test
    void desIdentifiantsCorrectsSontAcceptesAvecLesRolesDuCompte() {
        ReponseConnexion reponse = serveur.traiterMessage(demande("carole", "s3cret")).getReponseConnexion();

        assertTrue(reponse.getAcceptee());
        assertEquals(Set.of(RoleCompte.ROLE_ELECTEUR, RoleCompte.ROLE_SCRUTATEUR), Set.copyOf(reponse.getRolesList()));
    }

    @Test
    void unMotDePasseIncorrectEstRefuseSansRole() {
        ReponseConnexion reponse = serveur.traiterMessage(demande("carole", "S3cret")).getReponseConnexion();

        assertFalse(reponse.getAcceptee());
        assertEquals(0, reponse.getRolesCount());
    }

    @Test
    void unMessageQuiNEstPasUneDemandeDeConnexionNAPasDeReponse() {
        Message autre = Message.newBuilder().setDemandeCle(TestDemande.getDefaultInstance()).build();

        assertNull(serveur.traiterMessage(autre));
    }

    // Critère « serveur de login » d'US-01 : la demande et la réponse passent par une vraie socket.
    @Test
    void laConnexionPasseParLeReseau() throws Exception {
        try (ServerSocket ecoute = new ServerSocket(0)) {
            Thread coteServeur = new Thread(() -> {
                try {
                    serveur.traiterClient(ecoute.accept());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            coteServeur.start();

            Message reponse;
            try (Socket client = new Socket("localhost", ecoute.getLocalPort())) {
                demande("carole", "s3cret").writeDelimitedTo(client.getOutputStream());
                reponse = Message.parseDelimitedFrom(client.getInputStream());
            }
            coteServeur.join(5_000);

            assertTrue(reponse.getReponseConnexion().getAcceptee());
        }
    }

    // Critère d'acceptation 1 d'US-05 : l'empreinte de la clé revient à l'administrateur.
    @Test
    void unAdministrateurLanceUnReferendumQuandLesClesSontPubliees() {
        assertTrue(publier("carole", "s3cret", Elgamal.keyGen(GROUPE).publique()).getAcceptee());

        ReponseLancement reponse = lancer("alice", "adm1n", DANS_UNE_HEURE, "carole");

        assertTrue(reponse.getAccepte());
        assertEquals("", reponse.getErreur());
        assertFalse(reponse.getIdReferendum().isEmpty());
        assertEquals(64, reponse.getEmpreinteCle().length());
    }

    @Test
    void seulUnAdministrateurPeutLancerUnReferendum() {
        publier("carole", "s3cret", Elgamal.keyGen(GROUPE).publique());

        for (ReponseLancement reponse :
                List.of(
                        lancer("carole", "s3cret", DANS_UNE_HEURE, "carole"),
                        lancer("alice", "faux", DANS_UNE_HEURE, "carole"))) {
            assertFalse(reponse.getAccepte());
            assertEquals("Compte non autorisé", reponse.getErreur());
        }
    }

    @Test
    void seulUnScrutateurPeutPublierUneCle() {
        BigInteger part = Elgamal.keyGen(GROUPE).publique();

        for (ReponsePublicationCle reponse :
                List.of(publier("alice", "adm1n", part), publier("carole", "faux", part))) {
            assertFalse(reponse.getAcceptee());
            assertEquals("Compte non autorisé", reponse.getErreur());
        }
    }

    @Test
    void uneCleInvalideEstRefuseeAvecSaRaison() {
        ReponsePublicationCle reponse = publier("carole", "s3cret", BigInteger.ONE);

        assertFalse(reponse.getAcceptee());
        assertFalse(reponse.getErreur().isEmpty());
    }

    // Critère d'acceptation 3 d'US-05 : l'administrateur apprend qui n'a pas publié sa clé.
    @Test
    void unLancementRefuseDonneSaRaison() {
        ReponseLancement reponse = lancer("alice", "adm1n", DANS_UNE_HEURE, "david");

        assertFalse(reponse.getAccepte());
        assertEquals("Clé non publiée par : david", reponse.getErreur());
    }

    // Critère d'acceptation 4 d'US-05 : la saisie refusée peut être corrigée puis renvoyée.
    @Test
    void uneDateDeFinPasseeEstRefuseeEtLaSaisiePeutEtreCorrigee() {
        publier("carole", "s3cret", Elgamal.keyGen(GROUPE).publique());

        ReponseLancement refus = lancer("alice", "adm1n", Instant.now().getEpochSecond() - 1, "carole");

        assertFalse(refus.getAccepte());
        assertEquals("La date de fin est déjà passée", refus.getErreur());
        assertTrue(lancer("alice", "adm1n", DANS_UNE_HEURE, "carole").getAccepte());
    }

    private static ReponsePublicationCle publier(String identifiant, String motDePasse, BigInteger part) {
        DemandePublicationCle demande = DemandePublicationCle.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setPartPublique(ByteString.copyFrom(part.toByteArray()))
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandePublicationCle(demande).build())
                .getReponsePublicationCle();
    }

    private static ReponseLancement lancer(String identifiant, String motDePasse, long dateFin, String scrutateur) {
        DemandeLancement demande = DemandeLancement.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setQuestion("Faut-il ouvrir le samedi ?")
                .addAllReponses(List.of("Non", "Oui"))
                .setDateFin(dateFin)
                .addScrutateurs(scrutateur)
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeLancement(demande).build())
                .getReponseLancement();
    }

    private static Message demande(String identifiant, String motDePasse) {
        DemandeConnexion demande =
                DemandeConnexion.newBuilder().setIdentifiant(identifiant).setMotDePasse(motDePasse).build();
        return Message.newBuilder().setDemandeConnexion(demande).build();
    }
}
