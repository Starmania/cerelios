package fr.cerelios.gui;

import fr.cerelios.gui.commun.AccueilController;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.ConnexionController;
import fr.cerelios.gui.electeur.VoteController;
import fr.cerelios.protocole.messages.RoleCompte;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class MainApp extends Application {

    private Stage stage;
    // Compte connecté : chaque espace n'est ouvert qu'aux rôles qui y ont droit.
    private String identifiant;
    private Set<RoleCompte> roles = Set.of();

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setTitle("Cerelios - Référendum");
        afficherConnexion();
        stage.show();
    }

    private void afficherConnexion() {
        identifiant = null;
        roles = Set.of();
        ConnexionController connexion = new ConnexionController(this::connecter);
        changerVue(connexion.getVue());
    }

    private void connecter(String identifiant, Set<RoleCompte> roles) {
        this.identifiant = identifiant;
        this.roles = Set.copyOf(roles);
        afficherAccueil();
    }

    /** Espaces ouverts au compte connecté, dans l'ordre d'affichage. */
    private Map<RoleCompte, Runnable> espaces() {
        Map<RoleCompte, Runnable> espaces = new LinkedHashMap<>();
        if (roles.contains(RoleCompte.ROLE_ELECTEUR)) {
            espaces.put(RoleCompte.ROLE_ELECTEUR, this::afficherEspaceElecteur);
        }
        return espaces;
    }

    private void afficherAccueil() {
        AccueilController accueil = new AccueilController(identifiant, espaces(), this::afficherConnexion);
        changerVue(accueil.getVue());
    }

    private void afficherEspaceElecteur() {
        ChoixReferendumController choix = new ChoixReferendumController(
                identifiant, this::afficherAccueil, this::afficherVote);
        changerVue(choix.getVue());
    }

    private void afficherVote(ReferendumAffiche referendum) {
        VoteController vote = new VoteController(
                referendum,
                this::afficherEspaceElecteur,   // Retour
                choix -> afficherEspaceElecteur()); // Voter -> retour au choix du référendum
        changerVue(vote.getVue());
    }

    private void changerVue(Parent vue) {
        if(stage.getScene() == null) {
            stage.setScene(new Scene(vue, 450, 350));
        } else {
            stage.getScene().setRoot(vue);
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
