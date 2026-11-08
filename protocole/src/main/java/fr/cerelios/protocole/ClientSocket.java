package fr.cerelios.protocole;

import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

import fr.cerelios.protocole.messages.Message;

/**
 * Client TCP du protocole Cerelios : une requête, une réponse (messages
 * protobuf délimités).
 * L'hôte et le port sont configurables ; par défaut ils viennent des propriétés
 * système
 * {@code cerelios.host} et {@code cerelios.port}, puis de localhost:8080.
 */
public class ClientSocket {

    public static final String HOTE_PAR_DEFAUT = "localhost";
    public static final int PORT_PAR_DEFAUT = 8080;
    public static final int DELAI_PAR_DEFAUT_MS = 5000;

    private final String hote;
    private final int port;
    private final int delaiMs;

    public ClientSocket(String hote, int port) {
        this(hote, port, DELAI_PAR_DEFAUT_MS);
    }

    public ClientSocket(String hote, int port, int delaiMs) {
        this.hote = hote;
        this.port = port;
        this.delaiMs = delaiMs;
    }

    public static ClientSocket parDefaut() {
        String hote = System.getProperty("cerelios.host", HOTE_PAR_DEFAUT);
        int port = Integer.getInteger("cerelios.port", PORT_PAR_DEFAUT);
        return new ClientSocket(hote, port);
    }

    /**
     * Envoie une requête et attend la réponse.
     *
     * @throws IOException si le serveur est injoignable, ne répond pas à temps,
     *                     ferme la connexion ou renvoie un message illisible
     *                     (dans ce dernier cas : InvalidProtocolBufferException)
     */
    public Message envoyer(Message requete) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(hote, port), delaiMs);
            socket.setSoTimeout(delaiMs);

            OutputStream out = socket.getOutputStream();
            requete.writeDelimitedTo(out);
            out.flush();

            Message reponse = Message.parseDelimitedFrom(socket.getInputStream());
            if (reponse == null) {
                throw new EOFException("Le serveur a fermé la connexion sans répondre");
            }
            return reponse;
        }
    }
}
