package fr.cerelios.gui.scrutateur;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.gui.commun.ResultatController;
import fr.cerelios.gui.electeur.UrneClient;
import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.messages.DemandePublicationCle;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponsePublicationCle;
import fr.cerelios.protocole.messages.ReponseResultat;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Application du scrutateur : publication de sa clé, choix du référendum, puis
 * son dépouillement auprès de l'urne.
 */
public class ScrutateurApp extends EspaceApp {

    private static final Logger JOURNAL = Logger.getLogger(ScrutateurApp.class.getName());

    private final ClientSocket client = ClientSocket.parDefaut();

    private static final String INVITE = "Publiez votre clé avant que l'administrateur lance un référendum.";

    // Paires publiées depuis ce poste, par clé publique. Le secret reste ici, seule la clé publique
    // part à l'urne ; pour dépouiller, l'urne dit quelle clé ce référendum utilise.
    private final Map<BigInteger, PaireDeCles> clesPubliees = new HashMap<>();
    // Survit aux changements d'écran, pour que l'accueil dise toujours où en est la clé.
    private String etatCle = INVITE;
    private Label statut;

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

        VBox page = new VBox(16, panneauCle(id, mdp), choix.getVue());
        page.setAlignment(Pos.CENTER);
        changerVue(Vues.avecEntete(page));
    }

    private Parent panneauCle(String id, String mdp) {
        Label titre = new Label("Ma clé");
        titre.getStyleClass().add("titre-page");
        Label statut;
        synchronized (this) {
            statut = new Label(etatCle);
            this.statut = statut;
        }
        statut.getStyleClass().add("sous-titre");
        statut.setWrapText(true);

        Button publier = new Button("Générer et publier ma clé");
        publier.getStyleClass().add("bouton-principal");
        publier.setOnAction(e -> {
            publier.setDisable(true);
            PaireDeCles nouvelle = Elgamal.keyGen(Groupe.RFC_3526);
            // Seule la clé publique part : la clé secrète reste ici.
            DemandePublicationCle demande = DemandePublicationCle.newBuilder()
                    .setIdentifiant(id)
                    .setMotDePasse(mdp)
                    .setClePublique(ByteString.copyFrom(nouvelle.publique().toByteArray()))
                    .build();
            Thread fil = new Thread(() -> {
                String message;
                boolean ok = false;
                try {
                    Message rep = client.envoyer(Message.newBuilder().setDemandePublicationCle(demande).build());
                    ReponsePublicationCle r = rep.getReponsePublicationCle();
                    ok = rep.hasReponsePublicationCle() && r.getAcceptee();
                    message = ok ? null : "Refusé : " + r.getErreur();
                } catch (IOException ex) {
                    JOURNAL.log(Level.WARNING, "Publication de la clé impossible", ex);
                    message = "Urne injoignable.";
                }
                final String texte = message;
                final boolean publiee = ok;
                Platform.runLater(() -> {
                    if (publiee) {
                        publiee(nouvelle);
                        JOURNAL.info("Clé publiée : scrutateur=" + id);
                    } else {
                        statut.setText(texte);
                    }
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

    private synchronized void publiee(PaireDeCles paire) {
        clesPubliees.put(paire.publique(), paire);
        changerEtat("Clé publiée : elle servira au prochain référendum qui vous désigne.");
    }

    private synchronized PaireDeCles clePubliee(BigInteger publique) {
        return clesPubliees.get(publique);
    }

    private synchronized void changerEtat(String texte) {
        etatCle = texte;
        Label affiche = statut;
        if (affiche != null) {
            Platform.runLater(() -> affiche.setText(texte));
        }
    }

    @Override
    protected void deconnecter() {
        synchronized (this) {
            clesPubliees.clear();
            etatCle = INVITE;
            statut = null;
        }
        super.deconnecter();
    }

    private void afficherScrutateur(ReferendumAffiche referendum) {
        EspaceScrutateurController scrutateur = new EspaceScrutateurController(
                identifiant(), motDePasse(), referendum, this::clePubliee, this::afficherResultat,
                this::afficherEspace);
        changerVue(Vues.avecEntete(scrutateur.getVue()));
    }

    private void afficherResultat(ReferendumAffiche referendum) {
        final String id = identifiant();
        final String mdp = motDePasse();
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

    public static void main(String[] args) {
        launch(args);
    }
}
