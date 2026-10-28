package fr.cerelios.gui.scrutateur;

import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Application du scrutateur. Ses écrans (clé, déchiffrement) restent à faire. */
public class ScrutateurApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_SCRUTATEUR;
    }

    @Override
    protected void afficherEspace() {
        Button deconnexion = new Button("Déconnexion");
        deconnexion.setOnAction(e -> deconnecter());
        HBox boutons = new HBox(10, deconnexion);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        VBox racine = new VBox(10, new Label("Connecté : " + identifiant()),
                new Label("L'espace scrutateur n'est pas encore disponible."), boutons);
        racine.setPadding(new Insets(20));
        changerVue(racine);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
