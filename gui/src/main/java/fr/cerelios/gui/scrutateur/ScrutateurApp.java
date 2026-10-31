package fr.cerelios.gui.scrutateur;

import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Application du scrutateur. Ses écrans (clé, déchiffrement) restent à faire. */
public class ScrutateurApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_SCRUTATEUR;
    }

    @Override
    protected void afficherEspace() {
        Label titre = new Label("Espace scrutateur");
        titre.getStyleClass().add("titre-page");
        Label connecte = new Label("Connecté en tant que " + identifiant());
        connecte.getStyleClass().add("sous-titre");
        Label indisponible = new Label("L'espace scrutateur n'est pas encore disponible.");
        indisponible.getStyleClass().add("vide");

        Button deconnexion = new Button("Déconnexion");
        deconnexion.getStyleClass().add("bouton-secondaire");
        deconnexion.setOnAction(e -> deconnecter());
        HBox boutons = new HBox(10, deconnexion);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        VBox carte = new VBox(14, new VBox(4, titre, connecte), indisponible, boutons);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(460);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        changerVue(Vues.avecEntete(carte));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
