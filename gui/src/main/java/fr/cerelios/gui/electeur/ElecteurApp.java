package fr.cerelios.gui.electeur;

import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Application de l'électeur : choix du référendum, vote, puis reçu. */
public class ElecteurApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_ELECTEUR;
    }

    @Override
    protected void afficherEspace() {
        final String id = identifiant();
        final String mdp = motDePasse();
        // Liste réelle, demandée à l'urne : plus aucun référendum de démonstration.
        ChoixReferendumController choix = new ChoixReferendumController(
                id, this::deconnecter, this::afficherVote,
                () -> UrneClient.lister(id, mdp));
        changerVue(Vues.avecEntete(choix.getVue()));
    }

    private void afficherVote(ReferendumAffiche referendum) {
        VoteController vote = new VoteController(
                referendum,
                this::afficherEspace, // Retour
                this::voter); // Voter -> reçu
        changerVue(Vues.avecEntete(vote.getVue()));
    }

    /**
     * Chiffre le vote hors du fil JavaFX : le chiffrement, et la génération de la
     * clé au premier
     * vote, figeraient l'écran. La page de vote est remplacée tout de suite, pour
     * qu'on ne puisse
     * pas voter deux fois en cliquant de nouveau.
     */
    private void voter(int choix) {
        changerVue(Vues.avecEntete(new Label("Chiffrement de votre bulletin…")));
        Task<String> tache = new Task<>() {
            @Override
            protected String call() {
                return UrneDemo.voter(choix);
            }
        };
        tache.setOnSucceeded(e -> afficherRecu(tache.getValue()));
        tache.setOnFailed(e -> afficherEchec());
        Thread fil = new Thread(tache, "vote");
        fil.setDaemon(true);
        fil.start();
    }

    private void afficherEchec() {
        Button retour = new Button("Retour à l'accueil");
        retour.setOnAction(e -> afficherEspace());
        VBox vue = new VBox(10, new Label("Votre vote n'a pas été enregistré. Vous pouvez réessayer."), retour);
        vue.setPadding(new Insets(20));
        changerVue(Vues.avecEntete(vue));
    }

    private void afficherRecu(String recu) {
        RecuController vue = new RecuController(recu, this::afficherEspace);
        changerVue(Vues.avecEntete(vue.getVue()));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
