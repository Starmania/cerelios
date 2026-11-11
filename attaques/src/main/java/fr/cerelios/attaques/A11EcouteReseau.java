package fr.cerelios.attaques;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Attaque A11 : un attaquant placé sur le réseau relaie les échanges entre un client et l'urne, et
 * enregistre tout ce qui passe. La parade est TLS : il ne voit que du chiffré.
 */
public final class A11EcouteReseau implements AutoCloseable {

    private final String hoteCible;
    private final int portCible;
    private final ServerSocket ecoute = new ServerSocket(0);
    private final ByteArrayOutputStream capture = new ByteArrayOutputStream();

    public A11EcouteReseau(String hoteCible, int portCible) throws IOException {
        this.hoteCible = hoteCible;
        this.portCible = portCible;
        Thread boucle = new Thread(this::accepter, "A11 relais");
        boucle.setDaemon(true);
        boucle.start();
    }

    /** Port sur lequel le client se connecte, croyant joindre l'urne. */
    public int port() {
        return ecoute.getLocalPort();
    }

    /** Tout ce que l'attaquant a vu passer, dans les deux sens. */
    public byte[] capture() {
        synchronized (capture) {
            return capture.toByteArray();
        }
    }

    private void accepter() {
        try {
            while (!ecoute.isClosed()) {
                Socket client = ecoute.accept();
                Socket urne = new Socket(hoteCible, portCible);
                relayer(client, urne);
                relayer(urne, client);
            }
        } catch (IOException e) {
            if (!ecoute.isClosed()) {
                throw new IllegalStateException(e);
            }
        }
    }

    private void relayer(Socket source, Socket destination) {
        Thread fil = new Thread(() -> {
            try (source; destination) {
                InputStream entree = source.getInputStream();
                OutputStream sortie = destination.getOutputStream();
                byte[] tampon = new byte[8192];
                int lus;
                while ((lus = entree.read(tampon)) != -1) {
                    synchronized (capture) {
                        capture.write(tampon, 0, lus);
                    }
                    sortie.write(tampon, 0, lus);
                }
            } catch (IOException e) {
                // L'une des deux connexions a été coupée : le relais s'arrête.
            }
        }, "A11 relais d'un sens");
        fil.setDaemon(true);
        fil.start();
    }

    @Override
    public void close() throws IOException {
        ecoute.close();
    }
}
