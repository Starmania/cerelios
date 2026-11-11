package fr.cerelios.protocole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.cerelios.protocole.Tls.Certificats;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.TestDemande;
import fr.cerelios.protocole.messages.TestReponse;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLServerSocket;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TlsTest {

    private static final String MDP = "test-tls";
    private static final Message DEMANDE =
            Message.newBuilder().setDemandeCle(TestDemande.getDefaultInstance()).build();

    @TempDir
    static Path dossier;

    private static SSLContext serveurLegitime;
    private static SSLContext serveurInconnu;
    private static SSLContext client;

    @BeforeAll
    static void creerLesCertificats() throws Exception {
        Certificats legitime = Tls.preparerCertificatLocal(dossier.resolve("legitime"), MDP);
        Certificats inconnu = Tls.preparerCertificatLocal(dossier.resolve("inconnu"), MDP);
        serveurLegitime = Tls.contexteServeur(legitime.magasin(), MDP);
        serveurInconnu = Tls.contexteServeur(inconnu.magasin(), MDP);
        client = Tls.contexteClient(legitime.confiance(), MDP);
    }

    private static ServeurSocket serveur(SSLContext contexte) {
        return new ServeurSocket(0) {
            @Override
            protected ServerSocket creerEcoute(int port) throws IOException {
                return Tls.ecoute(contexte, port);
            }

            @Override
            protected Message traiterMessage(Message requete) {
                return Message.newBuilder().setReponseCle(TestReponse.newBuilder().setReponse("ok")).build();
            }
        };
    }

    private static int demarrer(ServeurSocket serveur) throws IOException {
        int port = serveur.ouvrir();
        Thread boucle = new Thread(serveur::demarrer, "serveur TLS de test");
        boucle.setDaemon(true);
        boucle.start();
        return port;
    }

    private static ClientSocket clientVers(String hote, int port) {
        return new ClientSocket(hote, port, 5_000, client.getSocketFactory());
    }

    @Test
    void lesEchangesPassentParTls() throws Exception {
        ServeurSocket parDefaut = new ServeurSocket(0) {
            @Override
            protected Message traiterMessage(Message requete) {
                return null;
            }
        };
        try (ServerSocket ecoute = parDefaut.creerEcoute(0)) {
            assertInstanceOf(SSLServerSocket.class, ecoute);
        }
        try (ServeurSocket serveur = serveur(serveurLegitime)) {
            Message reponse = clientVers("localhost", demarrer(serveur)).envoyer(DEMANDE);

            assertEquals("ok", reponse.getReponseCle().getReponse());
        }
    }

    @Test
    void unCertificatInconnuEstRefuse() throws Exception {
        try (ServeurSocket imposteur = serveur(serveurInconnu)) {
            ClientSocket socket = clientVers("localhost", demarrer(imposteur));

            assertThrows(SSLHandshakeException.class, () -> socket.envoyer(DEMANDE));
        }
    }

    @Test
    void unMauvaisNomDHoteEstRefuse() throws Exception {
        try (ServeurSocket serveur = serveur(serveurLegitime)) {
            ClientSocket socket = clientVers("127.0.0.1", demarrer(serveur));

            assertThrows(SSLHandshakeException.class, () -> socket.envoyer(DEMANDE));
        }
    }

    @Test
    void unClientEnClairEstRejete() throws Exception {
        try (ServeurSocket serveur = serveur(serveurLegitime)) {
            int port = demarrer(serveur);

            try (Socket enClair = new Socket("localhost", port)) {
                enClair.setSoTimeout(5_000);
                DEMANDE.writeDelimitedTo(enClair.getOutputStream());
                assertThrows(IOException.class, () -> {
                    Message reponse = Message.parseDelimitedFrom(enClair.getInputStream());
                    if (reponse == null || !reponse.hasReponseCle()) {
                        throw new IOException("Aucune réponse du protocole");
                    }
                });
            }
            assertEquals("ok", clientVers("localhost", port).envoyer(DEMANDE).getReponseCle().getReponse());
        }
    }
}
