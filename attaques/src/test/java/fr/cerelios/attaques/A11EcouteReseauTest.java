package fr.cerelios.attaques;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.Tls;
import fr.cerelios.protocole.Tls.Certificats;
import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.DemandeDepot;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.urne.Authentification;
import fr.cerelios.urne.Organisateur;
import fr.cerelios.urne.Role;
import fr.cerelios.urne.ServeurUrne;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class A11EcouteReseauTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final String MDP_MAGASIN = "test-a11";
    private static final String IDENTIFIANT = "electeur-carole";
    private static final String MOT_DE_PASSE = "mot-de-passe-secret";
    // L'écoute porte sur ce qui circule, pas sur la suite donnée par l'urne : le dépôt n'a pas
    // besoin d'un référendum lancé.
    private static final String ID_REFERENDUM = "referendum-ecoute";

    @TempDir
    static Path dossier;

    private static ServeurUrne urne;
    private static SSLContext contexteClient;

    @BeforeAll
    static void demarrerLUrne() throws Exception {
        Certificats certificats = Tls.preparerCertificatLocal(dossier, MDP_MAGASIN);
        SSLContext contexteServeur = Tls.contexteServeur(certificats.magasin(), MDP_MAGASIN);
        contexteClient = Tls.contexteClient(certificats.confiance(), MDP_MAGASIN);

        Authentification authentification = new Authentification();
        authentification.inscrire(IDENTIFIANT, MOT_DE_PASSE, Set.of(Role.ELECTEUR));
        urne = new ServeurUrne(0, authentification, new Organisateur(GROUPE, (id, agregat) -> {})) {
            @Override
            protected ServerSocket creerEcoute(int port) throws IOException {
                return Tls.ecoute(contexteServeur, port);
            }
        };
        urne.ouvrir();
        Thread boucle = new Thread(urne::demarrer, "urne de test");
        boucle.setDaemon(true);
        boucle.start();
    }

    @AfterAll
    static void arreterLUrne() throws IOException {
        urne.close();
    }

    // Critère d'acceptation 2 d'US-28.
    @Test
    void lEcouteNeLitNiIdentifiantNiMotDePasseNiBulletin() throws Exception {
        Chiffre bulletin = unBulletin();
        try (A11EcouteReseau attaquant = new A11EcouteReseau("localhost", urne.getPort())) {
            ClientSocket client = new ClientSocket("localhost", attaquant.port(), 5_000,
                    contexteClient.getSocketFactory());

            assertTrue(client.envoyer(connexion()).getReponseConnexion().getAcceptee());
            assertTrue(client.envoyer(depot(bulletin)).hasReponseDepot(), "L'urne doit avoir répondu au dépôt");

            byte[] capture = attaquant.capture();
            assertTrue(capture.length > 0, "L'attaquant doit avoir vu passer les échanges");
            assertFalse(contient(capture, IDENTIFIANT.getBytes(StandardCharsets.UTF_8)));
            assertFalse(contient(capture, MOT_DE_PASSE.getBytes(StandardCharsets.UTF_8)));
            assertFalse(contient(capture, bulletin.u().toByteArray()));
            assertFalse(contient(capture, bulletin.v().toByteArray()));
        }
    }

    // Témoin : sans TLS, cette même recherche trouve bien les secrets dans les octets du message.
    @Test
    void laRechercheTrouveUnSecretEnClair() {
        Chiffre bulletin = unBulletin();

        byte[] enClair = depot(bulletin).toByteArray();

        assertTrue(contient(enClair, IDENTIFIANT.getBytes(StandardCharsets.UTF_8)));
        assertTrue(contient(enClair, MOT_DE_PASSE.getBytes(StandardCharsets.UTF_8)));
        assertTrue(contient(enClair, bulletin.u().toByteArray()));
        assertTrue(contient(enClair, bulletin.v().toByteArray()));
    }

    private static Chiffre unBulletin() {
        return Elgamal.encrypt(GROUPE, Elgamal.keyGen(GROUPE).publique(), 1);
    }

    private static Message connexion() {
        return Message.newBuilder()
            .setDemandeConnexion(DemandeConnexion.newBuilder()
                .setIdentifiant(IDENTIFIANT)
                .setMotDePasse(MOT_DE_PASSE))
            .build();
    }

    private static Message depot(Chiffre bulletin) {
        return Message.newBuilder()
                .setDemandeDepot(DemandeDepot.newBuilder()
                        .setIdentifiant(IDENTIFIANT)
                        .setMotDePasse(MOT_DE_PASSE)
                        .setIdReferendum(ID_REFERENDUM)
                        .setU(ByteString.copyFrom(bulletin.u().toByteArray()))
                        .setV(ByteString.copyFrom(bulletin.v().toByteArray())))
                .build();
    }

    private static boolean contient(byte[] botte, byte[] aiguille) {
        for (int i = 0; i <= botte.length - aiguille.length; i++) {
            if (Arrays.equals(botte, i, i + aiguille.length, aiguille, 0, aiguille.length)) {
                return true;
            }
        }
        return false;
    }
}
