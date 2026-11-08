package fr.cerelios.gui.scrutateur;

import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.gui.electeur.UrneClient;
import fr.cerelios.protocole.messages.RoleCompte;

/** Application du scrutateur : choix du référendum, puis son espace. */
public class ScrutateurApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_SCRUTATEUR;
    }

    @Override
    protected void afficherEspace() {
        final String id = identifiant();
        final String mdp = motDePasse();
        // Même liste que l'électeur, demandée à l'urne : vide => « Aucun référendum en
        // cours. »
        ChoixReferendumController choix = new ChoixReferendumController(
                id, this::deconnecter, this::afficherScrutateur,
                () -> UrneClient.lister(id, mdp));
        changerVue(Vues.avecEntete(choix.getVue()));
    }

    private void afficherScrutateur(ReferendumAffiche referendum) {
        EspaceScrutateurController scrutateur = new EspaceScrutateurController(
                identifiant(), referendum, this::afficherEspace);
        changerVue(Vues.avecEntete(scrutateur.getVue()));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
