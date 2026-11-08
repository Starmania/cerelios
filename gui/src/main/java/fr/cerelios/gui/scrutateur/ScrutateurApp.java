package fr.cerelios.gui.scrutateur;

import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.gui.electeur.UrneClient;
import fr.cerelios.protocole.messages.RoleCompte;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Application du scrutateur : choix du référendum, puis son espace. */
public class ScrutateurApp extends EspaceApp {

    private static final Logger JOURNAL = Logger.getLogger(ScrutateurApp.class.getName());

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_SCRUTATEUR;
    }

    @Override
    protected void afficherEspace() {
        final String id = identifiant();
        final String mdp = motDePasse();
        ChoixReferendumController choix = new ChoixReferendumController(
                id, this::deconnecter, this::afficherScrutateur,
                () -> chargerReferendums(id, mdp));
        changerVue(Vues.avecEntete(choix.getVue()));
    }

    /** Référendums de l'urne d'abord, puis ceux de démonstration. */
    private List<ReferendumAffiche> chargerReferendums(String id, String mdp) {
        List<ReferendumAffiche> tous = new ArrayList<>();
        try {
            tous.addAll(UrneClient.lister(id, mdp));
        } catch (IOException e) {
            JOURNAL.log(Level.WARNING, "Urne indisponible : seuls les référendums de démonstration sont affichés", e);
        }
        tous.addAll(ChoixReferendumController.referendumsDemo());
        return tous;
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
