package fr.cerelios.gui.electeur;

import java.util.function.IntConsumer;

import fr.cerelios.gui.ReferendumAffiche;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Page de vote : la question, deux réponses (Non = 0, Oui = 1) et un bouton
 * Voter.
 */
public class VoteController {

    private final ReferendumAffiche referendum;
    private final Runnable surRetour;
    private final IntConsumer surVote;

    public VoteController(ReferendumAffiche referendum, Runnable surRetour, IntConsumer surVote) {
        this.referendum = referendum;
        this.surRetour = surRetour;
        this.surVote = surVote;
    }

    public Parent getVue() {
        Label surtitre = new Label(referendum.titre().toUpperCase());
        surtitre.getStyleClass().add("surtitre");
        Label question = new Label(referendum.question());
        question.getStyleClass().add("question");
        question.setWrapText(true);
        Label consigne = new Label("Votre réponse");
        consigne.getStyleClass().add("libelle-champ");

        ToggleGroup groupe = new ToggleGroup();
        RadioButton reponse0 = choix(referendum.reponses().get(0), 0, groupe);
        RadioButton reponse1 = choix(referendum.reponses().get(1), 1, groupe);

        Button voter = new Button("Voter");
        voter.getStyleClass().add("bouton-principal");
        voter.setDefaultButton(true);
        voter.disableProperty().bind(groupe.selectedToggleProperty().isNull());
        voter.setOnAction(e -> {
            int valeur = (Integer) groupe.getSelectedToggle().getUserData();
            // Le bulletin est chiffré sur ce poste puis déposé dans l'urne (ElecteurApp.voter).
            surVote.accept(valeur);
        });

        Button retour = new Button("Retour");
        retour.getStyleClass().add("bouton-secondaire");
        retour.setOnAction(e -> surRetour.run());

        HBox boutons = new HBox(10, retour, voter);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        VBox carte = new VBox(14, new VBox(6, surtitre, question), consigne, reponse0, reponse1, boutons);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(460);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        return carte;
    }

    private RadioButton choix(String texte, int valeur, ToggleGroup groupe) {
        RadioButton b = new RadioButton(texte);
        b.setUserData(valeur);
        b.setToggleGroup(groupe);
        b.getStyleClass().add("choix-vote");
        b.setMaxWidth(Double.MAX_VALUE);
        return b;
    }
}
