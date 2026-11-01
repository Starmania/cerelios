package fr.cerelios.gui.commun;

import fr.cerelios.gui.Vues;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Application d'un rôle : chaque rôle se lance à part, dans sa propre fenêtre.
 * Après la connexion, seul un compte qui a le rôle de l'application entre dans son espace.
 */
public abstract class EspaceApp extends Application {

    private static final String FEUILLE_STYLE =
            EspaceApp.class.getResource("/fr/cerelios/gui/style.css").toExternalForm();

    private Stage stage;
    // Compte connecté, null tant que personne ne l'est.
    private String identifiant;

    /** Rôle qu'un compte doit avoir pour entrer dans cet espace. */
    protected abstract RoleCompte role();

    /** Premier écran de l'espace, une fois le compte connecté. */
    protected abstract void afficherEspace();

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setTitle("Cerelios - " + libelle(role()));
        stage.setMinWidth(560);
        stage.setMinHeight(500);
        deconnecter();
        stage.show();
    }

    protected String identifiant() {
        return identifiant;
    }

    /** Revient à l'écran de connexion. */
    protected void deconnecter() {
        identifiant = null;
        ConnexionController connexion = new ConnexionController(role(), this::connecter);
        changerVue(Vues.centre(connexion.getVue()));
    }

    private void connecter(String identifiant) {
        this.identifiant = identifiant;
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
