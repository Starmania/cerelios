package fr.cerelios.gui.administrateur;

import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.geometry.Pos;
import javafx.scene.layout.HBox;

/** Application de l'administrateur : lancement d'un référendum et comptes des salariés. */
public class AdminApp extends EspaceApp {

    @Override
    protected RoleCompte role() {
        return RoleCompte.ROLE_ADMINISTRATEUR;
    }

    @Override
    protected void afficherEspace() {
        AdminController admin = new AdminController(identifiant(), motDePasse(), this::deconnecter);
        ComptesController comptes = new ComptesController(identifiant(), motDePasse());
        HBox page = new HBox(16, admin.getVue(), comptes.getVue());
        page.setAlignment(Pos.CENTER);
        changerVue(Vues.avecEntete(page));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
