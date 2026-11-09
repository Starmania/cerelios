package fr.cerelios.gui.scrutateur;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.gui.electeur.UrneClient;
import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.messages.DemandePublicationCle;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponsePublicationCle;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Application du scrutateur : publication de sa part de clé, choix du
 * référendum, puis son espace.
 */
public class ScrutateurApp extends EspaceApp {

    private static final Logger JOURNAL = Logger.getLogger(ScrutateurApp.class.getName());

    private final ClientSocket client = ClientSocket.parDefaut();

    // Paire générée à l'accueil : le secret reste ici, seule la part publique part
    // à l'urne.
    private PaireDeCles paire;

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
                () -> UrneClient.lister(id, mdp));

        VBox page = new VBox(16, panneauPart(id, mdp), choix.getVue());
        page.setAlignment(Pos.CENTER);
        changerVue(Vues.avecEntete(page));
    }

    private Parent panneauPart(String id, String mdp) {
        Label titre = new Label("Ma part de clé");
        titre.getStyleClass().add("titre-page");
        Label statut = new Label("Publiez votre part avant que l'administrateur lance un référendum.");
        statut.getStyleClass().add("sous-titre");
        statut.setWrapText(true);

        Button publier = new Button("Générer et publier ma part");
        publier.getStyleClass().add("bouton-principal");
        publier.setOnAction(e -> {
            publier.setDisable(true);
            PaireDeCles nouvelle = Elgamal.keyGen(Groupe.RFC_3526);
            DemandePublicationCle demande = DemandePublicationCle.newBuilder()
                    .setIdentifiant(id)
                    .setMotDePasse(mdp)
                    .setPartPublique(ByteString.copyFrom(nouvelle.publique().toByteArray()))
                    .build();
            Thread fil = new Thread(() -> {
                String message;
                boolean ok = false;
                try {
                    Message rep = client.envoyer(Message.newBuilder().setDemandePublicationCle(demande).build());
                    ReponsePublicationCle r = rep.getReponsePublicationCle();
                    ok = rep.hasReponsePublicationCle() && r.getAcceptee();
                    message = ok ? "Part publiée, en attente du lancement." : "Refusé : " + r.getErreur();
                } catch (IOException ex) {
                    JOURNAL.log(Level.WARNING, "Publication de la part impossible", ex);
                    message = "Urne injoignable.";
                }
                final String texte = message;
                final boolean publiee = ok;
                Platform.runLater(() -> {
                    if (publiee) {
                        paire = nouvelle;
                        JOURNAL.info("Part publiée : scrutateur=" + id);
                    }
                    statut.setText(texte);
                    publier.setDisable(false);
                });
            });
            fil.setDaemon(true);
            fil.start();
        });

        VBox carte = new VBox(10, titre, statut, publier);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(460);
        carte.setMaxWidth(VBox.USE_PREF_SIZE);
        carte.setMaxHeight(VBox.USE_PREF_SIZE);
        return carte;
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
