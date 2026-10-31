package fr.cerelios.gui.electeur;

import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.protocole.messages.RoleCompte;

/** Application de l'électeur : choix du référendum, puis vote. */
public class ElecteurApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_ELECTEUR;
    }

    @Override
    protected void afficherEspace() {
        ChoixReferendumController choix = new ChoixReferendumController(
                identifiant(), this::deconnecter, this::afficherVote);
        changerVue(Vues.avecEntete(choix.getVue()));
    }

    private void afficherVote(ReferendumAffiche referendum) {
        VoteController vote = new VoteController(
                referendum,
                this::afficherEspace,   // Retour
                choix -> afficherEspace()); // Voter -> retour au choix du référendum
        changerVue(Vues.avecEntete(vote.getVue()));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
