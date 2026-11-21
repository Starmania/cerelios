package fr.cerelios.urne;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.Tls;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javax.net.ssl.SSLContext;

/**
 * Point de lancement de l'urne : comptes lus dans un fichier, organisateur et
 * serveur TCP.
 */
public final class UrneMain {

    private static final Logger JOURNAL = Logger.getLogger(UrneMain.class.getName());
    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final int PORT_PAR_DEFAUT = 8080;
    private static final String FICHIER_COMPTES_PAR_DEFAUT = "comptes.txt";

    private UrneMain() {
    }

    public static void main(String[] args) throws IOException, InterruptedException, GeneralSecurityException {
        int port = Integer.getInteger("cerelios.port", PORT_PAR_DEFAUT);
        Path fichierComptes = Path.of(System.getProperty("cerelios.comptes", FICHIER_COMPTES_PAR_DEFAUT));

        Authentification authentification = new Authentification();
        int nombre = chargerComptes(authentification, fichierComptes);
        JOURNAL.info(nombre + " compte(s) chargé(s) depuis " + fichierComptes.toAbsolutePath());
        SSLContext tls = contexteTls();

        // Le scrutateur vient chercher l'agrégat et renvoie le résultat qu'il a déchiffré
        // (DemandeAgregat, DemandeDechiffrement) : l'urne n'a qu'à noter la clôture.
        Referundum.Scrutateurs scrutateurs = (idReferendum, agregat) -> JOURNAL
                .info("Clôture du référendum " + idReferendum
                        + " : agrégat publié, en attente du dépouillement par le scrutateur");

        Organisateur organisateur = new Organisateur(GROUPE, scrutateurs);

        ServeurUrne serveur = new ServeurUrne(port, authentification, organisateur) {
            @Override
            protected ServerSocket creerEcoute(int port) throws IOException {
                return Tls.ecoute(tls, port);
            }
        };
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                serveur.close();
            } catch (IOException e) {
                JOURNAL.warning("Fermeture du serveur : " + e.getMessage());
            }
        }));

        JOURNAL.info("Urne démarrée sur le port " + serveur.ouvrir());
        serveur.demarrer();
    }

    /**
     * Contexte TLS de l'urne, avec le certificat auto-signé pour localhost de {@code certificats/},
     * créé au premier lancement. L'interface doit être lancée avec {@code certificats/confiance.p12}
     * comme magasin de confiance. Un contexte explicite plutôt que {@code javax.net.ssl.keyStore} :
     * sous {@code exec:java}, Maven a déjà initialisé le contexte par défaut de la JVM.
     */
    private static SSLContext contexteTls() throws IOException, InterruptedException, GeneralSecurityException {
        String motDePasse = System.getProperty("cerelios.tls.mdp", "");
        // keytool refuse les mots de passe de moins de 6 caractères.
        if (motDePasse.length() < 6) {
            throw new IllegalStateException(
                    "Mot de passe TLS manquant : -Dcerelios.tls.mdp=... (6 caractères au moins)");
        }
        Tls.Certificats certificats = Tls.preparerCertificatLocal(Path.of("certificats"), motDePasse);
        JOURNAL.info("Magasin de confiance des clients : " + certificats.confiance().toAbsolutePath());
        return Tls.contexteServeur(certificats.magasin(), motDePasse);
    }

    /**
     * Inscrit les comptes du fichier, une ligne par compte :
     * {@code identifiant:motdepasse:ROLE1,ROLE2}.
     * Les lignes vides et celles qui commencent par # sont ignorées.
     *
     * @return le nombre de comptes inscrits
     * @throws IllegalArgumentException si une ligne est invalide (le numéro de
     *                                  ligne est indiqué)
     */
    private static int chargerComptes(Authentification authentification, Path fichier) throws IOException {
        if (!Files.isReadable(fichier)) {
            throw new IllegalArgumentException("Fichier des comptes introuvable : " + fichier.toAbsolutePath()
                    + " (lance l'urne depuis la racine du projet ou utilise -Dcerelios.comptes=...)");
        }
        int nombre = 0;
        int numero = 0;
        for (String brute : Files.readAllLines(fichier)) {
            numero++;
            String ligne = brute.trim();
            if (ligne.isEmpty() || ligne.startsWith("#")) {
                continue;
            }
            String[] parties = ligne.split(":", 3);
            if (parties.length != 3 || parties[0].isBlank() || parties[1].isEmpty()) {
                throw new IllegalArgumentException(
                        "Ligne " + numero + " invalide (attendu identifiant:motdepasse:ROLES)");
            }
            try {
                Set<Role> roles = Arrays.stream(parties[2].split(","))
                        .map(String::trim)
                        .map(Role::valueOf)
                        .collect(Collectors.toSet());
                authentification.inscrire(parties[0].trim(), parties[1], roles);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Ligne " + numero + " : " + e.getMessage(), e);
            }
            nombre++;
        }
        return nombre;
    }

}
