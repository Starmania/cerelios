package fr.cerelios.gui.administrateur;

import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.protocole.messages.RoleCompte;

/** Application de l'administrateur : lancement d'un référendum. */
public class AdminApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_ADMINISTRATEUR;
    }

    @Override
    protected void afficherEspace() {
        AdminController admin = new AdminController(identifiant(), motDePasse(), this::deconnecter);
        changerVue(Vues.avecEntete(admin.getVue()));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
