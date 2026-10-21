package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.RoleCompte;
import fr.cerelios.protocole.messages.TestDemande;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ServeurUrneTest {

    private static ServeurUrne serveur;

    @BeforeAll
    static void inscrireCarole() {
        Authentification authentification = new Authentification();
        authentification.inscrire("carole", "s3cret", Set.of(Role.ELECTEUR, Role.SCRUTATEUR));
        serveur = new ServeurUrne(0, authentification);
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

    private static Message demande(String identifiant, String motDePasse) {
        DemandeConnexion demande =
                DemandeConnexion.newBuilder().setIdentifiant(identifiant).setMotDePasse(motDePasse).build();
        return Message.newBuilder().setDemandeConnexion(demande).build();
    }
}
