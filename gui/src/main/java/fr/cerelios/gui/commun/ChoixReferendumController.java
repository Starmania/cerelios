package fr.cerelios.gui.commun;

import java.util.List;
import java.util.function.Consumer;

import fr.cerelios.gui.ReferendumAffiche;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Écran de choix du référendum, commun aux espaces qui portent sur un
 * référendum.
 */
public class ChoixReferendumController {

    /**
     * mettre à true pour tester l'affichage quand aucun référendum n'est en cours.
     */
    private static final boolean TEST_LISTE_VIDE = false;

    private final String identifiant;
    private final Runnable surDeconnexion;
    private final Consumer<ReferendumAffiche> surChoix;
    private final ListView<ReferendumAffiche> liste = new ListView<>();

    public ChoixReferendumController(String identifiant, Runnable surDeconnexion,
            Consumer<ReferendumAffiche> surChoix) {
        this.identifiant = identifiant;
        this.surDeconnexion = surDeconnexion;
        this.surChoix = surChoix;
    }

    public Parent getVue() {
        Label titre = new Label("Référendums en cours");
        titre.getStyleClass().add("titre-page");
        Label connecte = new Label("Connecté en tant que " + identifiant);
        connecte.getStyleClass().add("sous-titre");

        liste.setItems(FXCollections.observableArrayList(chargerReferendums()));
        Label vide = new Label("Aucun référendum en cours.");
        vide.getStyleClass().add("vide");
        liste.setPlaceholder(vide);
        liste.setPrefHeight(220);

        // Double-clic sur un référendum = le choisir
        liste.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                choisir();
            }
        });

        Button choisir = new Button("Choisir");
        choisir.getStyleClass().add("bouton-principal");
        choisir.setDefaultButton(true);
        choisir.disableProperty().bind(liste.getSelectionModel().selectedItemProperty().isNull());
        choisir.setOnAction(e -> choisir());

        Button deconnexion = new Button("Déconnexion");
        deconnexion.getStyleClass().add("bouton-secondaire");
        deconnexion.setOnAction(e -> surDeconnexion.run());

        HBox boutons = new HBox(10, deconnexion, choisir);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        VBox carte = new VBox(14, new VBox(4, titre, connecte), liste, boutons);
        VBox.setVgrow(liste, Priority.ALWAYS);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(460);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        return carte;
    }

    private List<ReferendumAffiche> chargerReferendums() {
        if (TEST_LISTE_VIDE) {
            return List.of();
        }
        // TODO : remplacer par la vraie liste récupérée auprès de l'urne
        return List.of(
                new ReferendumAffiche("Référendum 1", "Êtes-vous favorable à la question 1 ?"),
                new ReferendumAffiche("Référendum 2", "Êtes-vous favorable à la question 2 ?"),
                new ReferendumAffiche("Référendum 3", "Êtes-vous favorable à la question 3 ?"));
    }

    private void choisir() {
        ReferendumAffiche r = liste.getSelectionModel().getSelectedItem();
        if (r != null) {
            surChoix.accept(r);
        }
    }
}
