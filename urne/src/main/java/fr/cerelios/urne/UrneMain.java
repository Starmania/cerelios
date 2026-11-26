package fr.cerelios.urne;

import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.Configuration;
import fr.cerelios.protocole.Tls;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.util.logging.Logger;
import javax.net.ssl.SSLContext;

/**
 * Point de lancement de l'urne : base des comptes, messagerie, organisateur et serveur TCP.
 *
 * <p>Réglages, dans {@code cerelios.properties} (voir {@link Configuration}) ou par propriétés
 * système, qui l'emportent :
 *
 * <ul>
 *   <li>{@code cerelios.port} : port d'écoute (8080) ;
 *   <li>{@code cerelios.base} : fichier SQLite des comptes ({@code donnees/comptes.db}) ;
 *   <li>{@code cerelios.admin.identifiant} et {@code cerelios.admin.mail} : administrateur créé au
 *       premier lancement ({@code admin}, et l'adresse est obligatoire tant qu'aucun compte n'existe) ;
 *   <li>{@code cerelios.smtp.*} : serveur de mail, voir
 *       {@link MessagerieSmtp.Reglages#depuisLesProprietes()} ;
 *   <li>{@code cerelios.tls.mdp} : mot de passe des magasins de certificats.
 * </ul>
 */
public final class UrneMain {

    private static final Logger JOURNAL = Logger.getLogger(UrneMain.class.getName());
    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final int PORT_PAR_DEFAUT = 8080;
    private static final String BASE_PAR_DEFAUT = "donnees/comptes.db";

    private UrneMain() {
    }

    public static void main(String[] args)
            throws IOException, InterruptedException, GeneralSecurityException, SQLException {
        Configuration.charger(Configuration.URNE);
        int port = Integer.getInteger("cerelios.port", PORT_PAR_DEFAUT);
        Path fichierBase = Path.of(System.getProperty("cerelios.base", BASE_PAR_DEFAUT));
        SSLContext tls = contexteTls();

        MessagerieSmtp.Reglages reglages = MessagerieSmtp.Reglages.depuisLesProprietes();
        JOURNAL.info("Serveur de mail : " + reglages);
        BaseComptes base = new BaseComptes(fichierBase);
        Authentification authentification = new Authentification(base);
        JOURNAL.info(authentification.comptes().size() + " compte(s) dans " + fichierBase.toAbsolutePath());

        // Le scrutateur vient chercher l'agrégat et renvoie le résultat qu'il a déchiffré
        // (DemandeAgregat, DemandeDechiffrement) : l'urne n'a qu'à noter la clôture.
        Referundum.Scrutateurs scrutateurs = (idReferendum, agregat) -> JOURNAL
                .info("Clôture du référendum " + idReferendum
                        + " : agrégat publié, en attente du dépouillement par le scrutateur");

        Organisateur organisateur = new Organisateur(GROUPE, scrutateurs);
        Inscriptions inscriptions =
                new Inscriptions(authentification, new MessagerieSmtp(reglages), organisateur::aBesoinDeSaCle);
        initialiserAdministrateur(authentification, inscriptions);

        ServeurUrne serveur = new ServeurUrne(port, authentification, organisateur, inscriptions) {
            @Override
            protected ServerSocket creerEcoute(int port) throws IOException {
                return Tls.ecoute(tls, port);
            }
        };
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                serveur.close();
                base.close();
            } catch (IOException | SQLException e) {
                JOURNAL.warning("Fermeture du serveur : " + e.getMessage());
            }
        }));

        JOURNAL.info("Urne démarrée sur le port " + serveur.ouvrir());
        serveur.demarrer();
    }

    /**
     * Au premier lancement, crée l'administrateur et lui envoie son mot de passe.
     *
     * @throws IllegalStateException si aucun compte n'existe et que l'adresse manque, ou si le mail
     *     de l'administrateur n'a pas pu partir : sans lui, personne ne pourrait inscrire de compte
     */
    private static void initialiserAdministrateur(Authentification authentification, Inscriptions inscriptions) {
        String identifiant = System.getProperty("cerelios.admin.identifiant", "admin");
        String adresse = System.getProperty("cerelios.admin.mail", "");
        if (authentification.aucunCompte() && adresse.isBlank()) {
            throw new IllegalStateException("Premier lancement : aucun compte. Donnez l'adresse de l'administrateur"
                    + " avec -Dcerelios.admin.mail=... pour lui envoyer son mot de passe.");
        }
        inscriptions.initialiserAdministrateur(identifiant, adresse).ifPresent(envoi -> {
            if (!envoi.envoye()) {
                throw new IllegalStateException("Administrateur " + identifiant + " : " + envoi.erreur());
            }
            JOURNAL.info("Administrateur " + identifiant + " : mot de passe envoyé par mail");
        });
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

}
