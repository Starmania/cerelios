package fr.cerelios.gui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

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

        sansCoupure(carte);
        BorderPane racine = new BorderPane(centre(carte));
        racine.setTop(entete);
        return racine;
    }

    /** Carte d'un message court, pendant un chargement : « Chiffrement de votre bulletin… ». */
    public static Parent attente(String texte) {
        Label message = new Label(texte);
        message.getStyleClass().add("sous-titre");
        return carte(message);
    }

    /** Carte d'un message d'erreur, avec un bouton de retour à l'accueil. */
    public static Parent erreur(String texte, Runnable surRetour) {
        Label message = new Label(texte);
        message.getStyleClass().add("message-erreur");
        message.setWrapText(true);
        Button retour = new Button("Retour à l'accueil");
        retour.getStyleClass().add("bouton-principal");
        retour.setDefaultButton(true);
        retour.setOnAction(e -> surRetour.run());
        HBox boutons = new HBox(retour);
        boutons.setAlignment(Pos.CENTER_RIGHT);
        return carte(message, boutons);
    }

    /** Carte blanche centrée, de la largeur des autres pages. */
    public static VBox carte(Node... contenu) {
        VBox carte = new VBox(14, contenu);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(460);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        return carte;
    }

    /**
     * Un texte qui passe à la ligne garde la hauteur de toutes ses lignes. Sans cela, JavaFX le
     * réduit à une ligne terminée par « … » dès que la fenêtre est petite.
     */
    static void sansCoupure(Node noeud) {
        if (noeud instanceof Label texte && texte.isWrapText()) {
            texte.setMinHeight(Region.USE_PREF_SIZE);
        }
        if (noeud instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(Vues::sansCoupure);
        }
    }
}
