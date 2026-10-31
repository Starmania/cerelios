package fr.cerelios.gui.commun;

import fr.cerelios.protocole.messages.RoleCompte;
import java.util.Set;
import java.util.function.Consumer;

import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** page d'accueil = titre de l'application, identifiant, mot de passe et bouton de connexion. */
public class ConnexionController {

    private final TextField identifiant = new TextField();
    private final PasswordField motDePasse = new PasswordField();
    private final Label message = new Label();
    private final RoleCompte roleRequis;
    private final Consumer<String> surConnexionReussie;

    /** Seul un compte qui a {@code roleRequis} passe la connexion. */
    public ConnexionController(RoleCompte roleRequis, Consumer<String> surConnexionReussie) {
        this.roleRequis = roleRequis;
        this.surConnexionReussie = surConnexionReussie;
    }

    public Parent getVue() {
        Label titre = new Label("Cerelios");
        titre.getStyleClass().add("titre-marque");
        Label sousTitre = new Label("Plateforme de vote électronique");
        sousTitre.getStyleClass().add("sous-titre");
        VBox entete = new VBox(4, titre, sousTitre);
        entete.setAlignment(Pos.CENTER);

        identifiant.setPromptText("Votre identifiant");
        motDePasse.setPromptText("Votre mot de passe");

        Button connecter = new Button("Se connecter");
        connecter.getStyleClass().add("bouton-principal");
        connecter.setDefaultButton(true);
        connecter.setMaxWidth(Double.MAX_VALUE);
        connecter.setOnAction(e -> valider());

        message.getStyleClass().add("message-erreur");
        message.setWrapText(true);
        message.managedProperty().bind(message.textProperty().isNotEmpty()); // pas de vide si pas d'erreur

        VBox carte = new VBox(18, entete,
                champ("Identifiant", identifiant),
                champ("Mot de passe", motDePasse),
                connecter, message);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(380);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        return carte;
    }

    /** libellé en petites capitales au-dessus d'un champ */
    private VBox champ(String libelle, Control champ) {
        Label l = new Label(libelle);
        l.getStyleClass().add("libelle-champ");
        return new VBox(6, l, champ);
    }

    private void valider() {
        String id = identifiant.getText().trim();
        if (id.isEmpty() || motDePasse.getText().isEmpty()) {
            message.setText("Merci de remplir les deux champs.");
            return;
        }
        // TODO : vérifier les identifiants auprès du serveur (module protocole)
        // En attendant la réponse de l'urne (ReponseConnexion), le compte a les rôles de la démonstration.
        Set<RoleCompte> roles = Set.of(RoleCompte.ROLE_ELECTEUR, RoleCompte.ROLE_SCRUTATEUR);
        if (!roles.contains(roleRequis)) {
            message.setText("Ce compte n'a pas le rôle " + EspaceApp.libelle(roleRequis) + ".");
            return;
        }
        surConnexionReussie.accept(id);
    }
}
