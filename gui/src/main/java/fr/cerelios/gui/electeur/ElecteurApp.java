package fr.cerelios.gui.electeur;

import java.io.IOException;

import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.gui.commun.ResultatController;
import fr.cerelios.protocole.messages.ReponseResultat;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Application de l'électeur : choix du référendum, vote, puis reçu ; résultat une fois publié. */
public class ElecteurApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_ELECTEUR;
    }

    @Override
    protected void afficherEspace() {
        final String id = identifiant();
        final String mdp = motDePasse();
        ChoixReferendumController choix = new ChoixReferendumController(
                id, this::deconnecter, this::afficherVote,
                () -> UrneClient.lister(id, mdp));
        changerVue(Vues.avecEntete(choix.getVue()));
    }

    private void afficherVote(ReferendumAffiche referendum) {
        if (referendum.clos()) {
            afficherResultat(referendum);
            return;
        }
        VoteController vote = new VoteController(
                referendum,
                this::afficherEspace,
                choix -> voter(referendum, choix));
        changerVue(Vues.avecEntete(vote.getVue()));
    }

    /**
     * Chiffre le vote sur ce poste avec la clé du référendum, puis le dépose dans l'urne : il ne
     * circule jamais en clair. Le chiffrement se fait hors du fil JavaFX, pour ne pas figer
     * l'écran, et la page de vote est remplacée tout de suite, pour qu'on ne puisse pas voter
     * deux fois en cliquant de nouveau.
     */
    private void voter(ReferendumAffiche referendum, int choix) {
        final String id = identifiant();
        final String mdp = motDePasse();
        changerVue(Vues.avecEntete(new Label("Chiffrement de votre bulletin…")));
        Task<String> tache = new Task<>() {
            @Override
            protected String call() throws IOException {
                return UrneClient.voter(id, mdp, referendum, choix);
            }
        };
        tache.setOnSucceeded(e -> afficherRecu(tache.getValue(), referendum));
        tache.setOnFailed(e -> afficherEchec(tache.getException()));
        Thread fil = new Thread(tache, "vote");
        fil.setDaemon(true);
        fil.start();
    }

    /** Sans reçu, le vote n'est pas enregistré : l'électeur voit pourquoi (déjà voté, clos…). */
    private void afficherEchec(Throwable cause) {
        String motif = cause instanceof IOException && cause.getMessage() != null
                ? cause.getMessage()
                : "erreur inattendue, vous pouvez réessayer";
        Button retour = new Button("Retour à l'accueil");
        retour.setOnAction(e -> afficherEspace());
        Label message = new Label("Votre vote n'a pas été enregistré : " + motif + ".");
        message.setWrapText(true);
        VBox vue = new VBox(10, message, retour);
        vue.setPadding(new Insets(20));
        changerVue(Vues.avecEntete(vue));
    }

    /** Résultat d'un référendum clos (US-19), demandé à l'urne hors du fil JavaFX. */
    private void afficherResultat(ReferendumAffiche referendum) {
        final String id = identifiant();
        final String mdp = motDePasse();
        changerVue(Vues.avecEntete(new Label("Chargement du résultat…")));
        Task<ReponseResultat> tache = new Task<>() {
            @Override
            protected ReponseResultat call() throws IOException {
                return UrneClient.resultat(id, mdp, referendum.id());
            }
        };
        tache.setOnSucceeded(e -> changerVue(Vues.avecEntete(
                new ResultatController(tache.getValue(), this::afficherEspace).getVue())));
        tache.setOnFailed(e -> changerVue(Vues.avecEntete(
                ResultatController.indisponible(tache.getException(), this::afficherEspace))));
        Thread fil = new Thread(tache, "resultat");
        fil.setDaemon(true);
        fil.start();
    }

    private void afficherRecu(String recu, ReferendumAffiche referendum) {
        RecuController vue = new RecuController(recu, referendum.dateFin(), this::afficherEspace);
        changerVue(Vues.avecEntete(vue.getVue()));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
