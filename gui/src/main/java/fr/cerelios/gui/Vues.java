package fr.cerelios.gui;

import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/** Habillage commun des pages : fond gris clair, carte centrée et bandeau de marque. */
public final class Vues {

    private Vues() {
    }

    /** Centre la carte sur le fond (utilisé seul pour la page d'accueil). */
    public static Parent centre(Parent carte) {
        StackPane fond = new StackPane(carte);
        fond.getStyleClass().add("fond");
        return fond;
    }

    /** Même chose, avec le bandeau « CERELIOS » en haut (pages après connexion). */
    public static Parent avecEntete(Parent carte) {
        Label marque = new Label("CERELIOS");
        marque.getStyleClass().add("entete-marque");
        Label sousTitre = new Label("Vote électronique");
        sousTitre.getStyleClass().add("entete-sous");

        Region espace = new Region();
        HBox.setHgrow(espace, Priority.ALWAYS);

        HBox entete = new HBox(marque, espace, sousTitre);
        entete.getStyleClass().add("entete");
        entete.setAlignment(Pos.CENTER_LEFT);

        BorderPane racine = new BorderPane(centre(carte));
        racine.setTop(entete);
        return racine;
    }
}
