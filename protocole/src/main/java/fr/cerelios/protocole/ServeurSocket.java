package fr.cerelios.protocole;

import fr.cerelios.protocole.messages.Message;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Serveur Socket réseau gérant la réception et l'aiguillage des messages du protocole.
 */
public abstract class ServeurSocket implements AutoCloseable {

    // Plus long que le délai du client (5 s)
    public static final int DELAI_LECTURE_PAR_DEFAUT_MS = 10_000;

    private final int delaiLectureMs;
    private final ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor();
    private ServerSocket ecoute;
    private int port;

    public ServeurSocket(int port) {
        this(port, DELAI_LECTURE_PAR_DEFAUT_MS);
    }

    public ServeurSocket(int port, int delaiLectureMs) {
        this.port = port;
        this.delaiLectureMs = delaiLectureMs;
    }

    /**
     * Réserve le port sans encore accepter de client, et le renvoie.
     *
     * @return int
     */
    public synchronized int ouvrir() throws IOException {
        if (ecoute == null) {
            ecoute = creerEcoute(port);
            port = ecoute.getLocalPort();
        }
        return port;
    }

    /**
     * Crée le socket d'écoute, en TLS. Les tests le redéfinissent pour choisir leur certificat.
     *
     * @return ServerSocket
     */
    protected ServerSocket creerEcoute(int port) throws IOException {
        return Tls.ecoute(port);
    }

    public void demarrer() {
        try {
            ouvrir();
            while (!ecoute.isClosed()) {
                Socket socket = ecoute.accept();
                clients.submit(() -> traiterClient(socket));
            }
        } catch (IOException e) {
            if (ecoute == null || !ecoute.isClosed()) {
                System.err.println("Erreur serveur : " + e.getMessage());
            }
        }
    }

    public void traiterClient(Socket socket) {
        try (
            Socket connexion = socket;
            InputStream in = connexion.getInputStream();
            OutputStream out = connexion.getOutputStream()
        ) {
            // Un client qui n'envoie rien ne doit pas garder son fil indéfiniment.
            connexion.setSoTimeout(delaiLectureMs);

            Message requete = Message.parseDelimitedFrom(in);
            if (requete == null) return;

            Message reponse = traiterMessage(requete);
            if (reponse != null) reponse.writeDelimitedTo(out);

        } catch (Exception e) {
            System.err.println("Erreur traitement client : " + e.getMessage());
        }
    }

    /**
     * Traite un message Protobuf reçu et retourne le message de réponse correspondant.
     *
     * @param requete le message Protobuf reçu du client
     * @return le message Protobuf de réponse, ou {@code null} si aucune réponse n'est requise
     */
    protected abstract Message traiterMessage(Message requete);

    public int getPort() {
        return port;
    }

    /**
     * Arrête d'accepter des clients et interrompt ceux en cours.
     */
    @Override
    public synchronized void close() throws IOException {
        try {
            if (ecoute != null) {
                ecoute.close();
            }
        } finally {
            // Même si la fermeture de l'écoute échoue, les clients en cours sont arrêtés.
            clients.shutdownNow();
        }
    }
}
