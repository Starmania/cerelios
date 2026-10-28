package fr.cerelios.gui;

import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.ConnexionController;
import fr.cerelios.gui.commun.VoteController;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class MainApp extends Application {

    private static final String FEUILLE_STYLE =
            MainApp.class.getResource("/fr/cerelios/gui/style.css").toExternalForm();

    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setTitle("Cerelios - Vote électronique");
        stage.setMinWidth(560);
        stage.setMinHeight(500);
        afficherConnexion();
        stage.show();
    }

    private void afficherConnexion() {
        ConnexionController connexion = new ConnexionController(this::afficherChoix);
        changerVue(Vues.centre(connexion.getVue()));
    }

    private void afficherChoix(String identifiant) {
        ChoixReferendumController choix = new ChoixReferendumController(
                identifiant, this::afficherConnexion, r -> afficherVote(identifiant, r));
        changerVue(Vues.avecEntete(choix.getVue()));
    }

    private void afficherVote(String identifiant, ReferendumAffiche referendum) {
        VoteController vote = new VoteController(
                referendum,
                () -> afficherChoix(identifiant),    // Retour
                choix -> afficherChoix(identifiant)); // Voter -> retour à l'accueil
        changerVue(Vues.avecEntete(vote.getVue()));
    }

    private void changerVue(Parent vue) {
        Scene scene = new Scene(vue, 640, 560);
        scene.getStylesheets().add(FEUILLE_STYLE);
        stage.setScene(scene);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
