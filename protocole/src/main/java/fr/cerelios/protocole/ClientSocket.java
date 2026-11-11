package fr.cerelios.protocole;

import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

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
    private final SSLSocketFactory fabrique;

    public ClientSocket(String hote, int port) {
        this(hote, port, DELAI_PAR_DEFAUT_MS);
    }

    public ClientSocket(String hote, int port, int delaiMs) {
        this(hote, port, delaiMs, (SSLSocketFactory) SSLSocketFactory.getDefault());
    }

    /**
     * La connexion est en TLS : le certificat du serveur et son nom d'hôte sont vérifiés. Les
     * certificats de confiance viennent de {@code fabrique}, et par défaut des propriétés système
     * {@code javax.net.ssl.trustStore*}.
     */
    public ClientSocket(String hote, int port, int delaiMs, SSLSocketFactory fabrique) {
        this.hote = hote;
        this.port = port;
        this.delaiMs = delaiMs;
        this.fabrique = fabrique;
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
     *                     (dans ce dernier cas : InvalidProtocolBufferException).
     * @throws javax.net.ssl.SSLException si la connexion n'a pas pu être sécurisée : certificat
     *                     inconnu, mauvais nom d'hôte, serveur sans TLS
     */
    public Message envoyer(Message requete) throws IOException {
        try (Socket brute = new Socket()) {
            // Connexion d'abord : c'est le seul moyen d'appliquer le délai à l'établissement.
            brute.connect(new InetSocketAddress(hote, port), delaiMs);
            brute.setSoTimeout(delaiMs);

            SSLSocket socket = (SSLSocket) fabrique.createSocket(brute, hote, port, true);
            SSLParameters parametres = socket.getSSLParameters();
            parametres.setProtocols(Tls.PROTOCOLES);
            // Sans cela, Java accepte tout certificat de confiance, même émis pour un autre hôte.
            parametres.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parametres);
            socket.startHandshake();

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
