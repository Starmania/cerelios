package fr.cerelios.gui.commun;

import fr.cerelios.protocole.messages.ReponseResultat;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Résultat publié d'un référendum (US-19) : les voix de chaque réponse et le verdict. */
public class ResultatController {

    private final ReponseResultat resultat;
    private final Runnable surRetour;

    public ResultatController(ReponseResultat resultat, Runnable surRetour) {
        this.resultat = resultat;
        this.surRetour = surRetour;
    }

    public Parent getVue() {
        Label surtitre = new Label("RÉSULTAT");
        surtitre.getStyleClass().add("surtitre");
        Label question = new Label(resultat.getQuestion());
        question.getStyleClass().add("question");
        question.setWrapText(true);

        VBox voix = new VBox(10);
        int total = resultat.getNombreBulletins();
        for (int i = 0; i < resultat.getReponsesCount(); i++) {
            int nombre = resultat.getVoix(i);
            Label libelle = new Label(resultat.getReponses(i));
            Region espace = new Region();
            HBox.setHgrow(espace, Priority.ALWAYS);
            String part = total == 0 ? "" : " (" + Math.round(100.0 * nombre / total) + " %)";
            Label compte = new Label(nombre + " voix" + part);
            ProgressBar barre = new ProgressBar(total == 0 ? 0 : (double) nombre / total);
            barre.setMaxWidth(Double.MAX_VALUE);
            voix.getChildren().add(new VBox(4, new HBox(libelle, espace, compte), barre));
        }

        String pluriel = total > 1 ? "s" : "";
        Label bulletins = new Label(total + " bulletin" + pluriel + " dépouillé" + pluriel);
        bulletins.getStyleClass().add("sous-titre");
        Label verdict = new Label(resultat.getMessage());
        verdict.setWrapText(true);
        verdict.setStyle("-fx-font-weight: bold");

        return carte(new VBox(6, surtitre, question), voix, bulletins, verdict, boutonRetour(surRetour));
    }

    /** Page affichée quand le résultat ne peut pas être obtenu. */
    public static Parent indisponible(Throwable cause, Runnable surRetour) {
        Label message = new Label("Résultat indisponible : "
                + (cause != null && cause.getMessage() != null ? cause.getMessage() : "erreur inattendue") + ".");
        message.setWrapText(true);
        return carte(message, boutonRetour(surRetour));
    }

    private static HBox boutonRetour(Runnable surRetour) {
        Button retour = new Button("Retour à l'accueil");
        retour.getStyleClass().add("bouton-principal");
        retour.setDefaultButton(true);
        retour.setOnAction(e -> surRetour.run());
        HBox boutons = new HBox(retour);
        boutons.setAlignment(Pos.CENTER_RIGHT);
        return boutons;
    }

    private static VBox carte(Node... contenu) {
        VBox carte = new VBox(14, contenu);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(460);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        return carte;
    }
}
