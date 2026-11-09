package fr.cerelios.gui.electeur;

import java.util.HashSet;
import java.util.Set;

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

    private final Set<String> dejaVotes = new HashSet<>();

    @Override
    protected void afficherEspace() {
        final String id = identifiant();
        final String mdp = motDePasse();
        ChoixReferendumController choix = new ChoixReferendumController(
                id, this::deconnecter, this::afficherVote,
                () -> UrneClient.lister(id, mdp).stream()
                        .filter(r -> !dejaVotes.contains(id + "/" + r.id()))
                        .toList());
        changerVue(Vues.avecEntete(choix.getVue()));
    }

    private void afficherVote(ReferendumAffiche referendum) {
        VoteController vote = new VoteController(
                referendum,
                this::afficherEspace,
                choix -> voter(referendum, choix));
        changerVue(Vues.avecEntete(vote.getVue()));
    }

    private void voter(ReferendumAffiche referendum, int choix) {
        changerVue(Vues.avecEntete(new Label("Chiffrement de votre bulletin…")));
        Task<String> tache = new Task<>() {
            @Override
            protected String call() {
                return UrneDemo.voter(choix);
            }
        };
        tache.setOnSucceeded(e -> {
            dejaVotes.add(identifiant() + "/" + referendum.id());
            afficherRecu(tache.getValue());
        });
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
