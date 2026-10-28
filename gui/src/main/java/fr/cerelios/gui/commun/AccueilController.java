package fr.cerelios.gui.commun;

import fr.cerelios.protocole.messages.RoleCompte;
import java.util.Map;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Écran d'accueil après connexion : un bouton par espace auquel les rôles du compte donnent accès. */
public class AccueilController {

    private final String identifiant;
    private final Map<RoleCompte, Runnable> espaces;
    private final Runnable surDeconnexion;

    /** {@code espaces} ne contient que les espaces des rôles du compte, dans l'ordre d'affichage. */
    public AccueilController(String identifiant, Map<RoleCompte, Runnable> espaces, Runnable surDeconnexion) {
        this.identifiant = identifiant;
        this.espaces = espaces;
        this.surDeconnexion = surDeconnexion;
    }

    public Parent getVue() {
        VBox boutonsEspaces = new VBox(10);
        espaces.forEach((role, ouvrir) -> {
            Button espace = new Button(libelle(role));
            espace.setMaxWidth(Double.MAX_VALUE);
            espace.setOnAction(e -> ouvrir.run());
            boutonsEspaces.getChildren().add(espace);
        });

        Button deconnexion = new Button("Déconnexion");
        deconnexion.setOnAction(e -> surDeconnexion.run());
        HBox boutons = new HBox(10, deconnexion);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        Label invite = new Label(espaces.isEmpty()
                ? "Aucun espace n'est encore disponible pour votre compte."
                : "Choisissez votre espace :");
        VBox racine = new VBox(10, new Label("Connecté : " + identifiant), invite, boutonsEspaces, boutons);
        racine.setPadding(new Insets(20));
        return racine;
    }

    /** Nom de l'espace d'un rôle, tel qu'affiché sur son bouton. */
    public static String libelle(RoleCompte role) {
        return switch (role) {
            case ROLE_ELECTEUR -> "Espace électeur";
            case ROLE_SCRUTATEUR -> "Espace scrutateur";
            case ROLE_ADMINISTRATEUR -> "Espace administrateur";
            default -> role.name();
        };
    }
}
