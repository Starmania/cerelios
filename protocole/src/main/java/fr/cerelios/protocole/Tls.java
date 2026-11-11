package fr.cerelios.protocole;

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * TLS du protocole. En production, le serveur et les clients lisent leurs certificats dans les
 * propriétés système {@code javax.net.ssl.*}. Les contextes explicites servent aux tests, qui ont
 * besoin de plusieurs certificats dans une même JVM.
 */
public final class Tls {

    static final String[] PROTOCOLES = {"TLSv1.3"};

    private Tls() {}

    /**
     * Magasins d'un certificat : {@code magasin} contient la clé privée et reste sur le serveur,
     * {@code confiance} ne contient que le certificat et va chez les clients.
     */
    public record Certificats(Path magasin, Path confiance) {}

    /** Écoute TLS avec les certificats de {@code javax.net.ssl.keyStore}. */
    public static ServerSocket ecoute(int port) throws IOException {
        return ecoute((SSLServerSocketFactory) SSLServerSocketFactory.getDefault(), port);
    }

    /** Écoute TLS avec un contexte explicite. */
    public static ServerSocket ecoute(SSLContext contexte, int port) throws IOException {
        return ecoute(contexte.getServerSocketFactory(), port);
    }

    private static ServerSocket ecoute(SSLServerSocketFactory fabrique, int port) throws IOException {
        SSLServerSocket ecoute = (SSLServerSocket) fabrique.createServerSocket(port);
        ecoute.setEnabledProtocols(PROTOCOLES);
        return ecoute;
    }

    /**
     * Crée, s'ils n'existent pas, les magasins d'un certificat auto-signé pour {@code localhost},
     * avec l'outil {@code keytool} du JDK.
     */
    public static Certificats preparerCertificatLocal(Path dossier, String motDePasse)
            throws IOException, InterruptedException {
        Files.createDirectories(dossier);
        Path magasin = dossier.resolve("urne.p12");
        Path certificat = dossier.resolve("urne.cer");
        Path confiance = dossier.resolve("confiance.p12");
        if (!Files.exists(magasin)) {
            keytool("-genkeypair", "-alias", "urne", "-keyalg", "RSA", "-keysize", "2048", "-validity", "365",
                    "-dname", "CN=localhost", "-ext", "SAN=dns:localhost",
                    "-storetype", "PKCS12", "-keystore", magasin.toString(), "-storepass", motDePasse);
            keytool("-exportcert", "-alias", "urne", "-keystore", magasin.toString(), "-storepass", motDePasse,
                    "-file", certificat.toString());
            keytool("-importcert", "-noprompt", "-alias", "urne", "-file", certificat.toString(),
                    "-storetype", "PKCS12", "-keystore", confiance.toString(), "-storepass", motDePasse);
        }
        return new Certificats(magasin, confiance);
    }

    private static void keytool(String... arguments) throws IOException, InterruptedException {
        List<String> commande = new ArrayList<>();
        commande.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        commande.addAll(List.of(arguments));
        Process processus = new ProcessBuilder(commande).redirectErrorStream(true).start();
        String sortie = new String(processus.getInputStream().readAllBytes());
        if (processus.waitFor() != 0) {
            throw new IOException("keytool a échoué : " + sortie);
        }
    }

    /** Contexte d'un serveur qui présente le certificat de {@code magasin}. */
    public static SSLContext contexteServeur(Path magasin, String motDePasse)
            throws IOException, GeneralSecurityException {
        KeyManagerFactory cles = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        cles.init(charger(magasin, motDePasse), motDePasse.toCharArray());
        SSLContext contexte = SSLContext.getInstance("TLS");
        contexte.init(cles.getKeyManagers(), null, null);
        return contexte;
    }

    /** Contexte d'un client qui ne fait confiance qu'aux certificats de {@code confiance}. */
    public static SSLContext contexteClient(Path confiance, String motDePasse)
            throws IOException, GeneralSecurityException {
        TrustManagerFactory confiances = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        confiances.init(charger(confiance, motDePasse));
        SSLContext contexte = SSLContext.getInstance("TLS");
        contexte.init(null, confiances.getTrustManagers(), null);
        return contexte;
    }

    private static KeyStore charger(Path fichier, String motDePasse) throws IOException, GeneralSecurityException {
        KeyStore magasin = KeyStore.getInstance("PKCS12");
        try (InputStream entree = Files.newInputStream(fichier)) {
            magasin.load(entree, motDePasse.toCharArray());
        }
        return magasin;
    }
}
