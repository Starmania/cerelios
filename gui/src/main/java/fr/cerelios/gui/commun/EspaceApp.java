package fr.cerelios.gui.commun;

import java.util.logging.Logger;

import fr.cerelios.gui.Vues;
import fr.cerelios.protocole.Configuration;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Application d'un rôle : chaque rôle se lance à part, dans sa propre fenêtre.
 * Après la connexion, seul un compte qui a le rôle de l'application entre dans
 * son espace.
 */
public abstract class EspaceApp extends Application {

    private static final Logger JOURNAL = Logger.getLogger(EspaceApp.class.getName());

    private static final String FEUILLE_STYLE = EspaceApp.class.getResource("/fr/cerelios/gui/style.css")
            .toExternalForm();

    private Stage stage;
    private String identifiant;
    private String motDePasse;

    protected abstract RoleCompte role();

    protected abstract void afficherEspace();

    // Lu au chargement de la classe, avant les champs des applications : certaines créent leur
    // client réseau dès leur construction, avec l'adresse de l'urne lue dans ce fichier.
    static {
        Configuration.charger(Configuration.CLIENT);
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setTitle("Cerelios - " + libelle(role()));
        stage.setMinWidth(560);
        stage.setMinHeight(500);

        stage.setMaximized(true);

        JOURNAL.info("Démarrage de l'espace " + libelle(role()));
        deconnecter();
        stage.show();
    }

    protected String identifiant() {
        return identifiant;
    }

    protected String motDePasse() {
        return motDePasse;
    }

    protected void deconnecter() {
        if (identifiant != null) {
            JOURNAL.info("Déconnexion : identifiant=" + identifiant + ", espace=" + libelle(role()));
        }
        identifiant = null;
        motDePasse = null;
        ConnexionController connexion = new ConnexionController(role(), this::connecter);
        changerVue(Vues.centre(connexion.getVue()));
    }

    private void connecter(String identifiant, String motDePasse) {
        this.identifiant = identifiant;
        this.motDePasse = motDePasse;
        JOURNAL.info("Connexion réussie : identifiant=" + identifiant + ", espace=" + libelle(role()));
        afficherEspace();
    }

    protected void changerVue(Parent vue) {
        if (stage.getScene() == null) {
            Scene scene = new Scene(vue, 640, 560);
            scene.getStylesheets().add(FEUILLE_STYLE);
            stage.setScene(scene);
        } else {
            stage.getScene().setRoot(vue);
        }
    }

    /** Nom du rôle, tel qu'affiché dans le titre de la fenêtre et les messages. */
    public static String libelle(RoleCompte role) {
        return switch (role) {
            case ROLE_ELECTEUR -> "Électeur";
            case ROLE_SCRUTATEUR -> "Scrutateur";
            case ROLE_ADMINISTRATEUR -> "Administrateur";
            default -> role.name();
        };
    }
}
