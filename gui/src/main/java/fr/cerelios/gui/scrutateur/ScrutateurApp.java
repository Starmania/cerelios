package fr.cerelios.gui.scrutateur;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import fr.cerelios.gui.commun.ChoixReferendumController;
import fr.cerelios.gui.commun.EspaceApp;
import fr.cerelios.gui.electeur.UrneClient;
import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.Contextes;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Application du scrutateur : publication de sa part de clé, choix du
 * référendum, puis son espace.
 */
public class ScrutateurApp extends EspaceApp {

    private static final Logger JOURNAL = Logger.getLogger(ScrutateurApp.class.getName());

    private final ClientSocket client = ClientSocket.parDefaut();

    private static final String INVITE = "Publiez votre part avant que l'administrateur lance un référendum.";

    // Part publiée mais pas encore utilisée par un lancement. Le secret reste ici, seule la part
    // publique part à l'urne.
    private PaireDeCles partEnAttente;
    // Part utilisée par chaque référendum, pour son déchiffrement.
    private final Map<String, PaireDeCles> partsParReferendum = new HashMap<>();
    // Référendums déjà vus dans la liste : seul un nouveau peut avoir utilisé la part en attente.
    private final Set<String> referendumsVus = new HashSet<>();
    // Survit aux changements d'écran, pour que l'accueil dise toujours où en est la part.
    private String etatPart = INVITE;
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
                () -> noterNouveaux(UrneClient.lister(id, mdp)));

        VBox page = new VBox(16, panneauPart(id, mdp), choix.getVue());
        page.setAlignment(Pos.CENTER);
        changerVue(Vues.avecEntete(page));
    }

    private Parent panneauPart(String id, String mdp) {
        Label titre = new Label("Ma part de clé");
        titre.getStyleClass().add("titre-page");
        Label statut;
        synchronized (this) {
            statut = new Label(etatPart);
            this.statut = statut;
        }
        statut.getStyleClass().add("sous-titre");
        statut.setWrapText(true);

        Button publier = new Button("Générer et publier ma part");
        publier.getStyleClass().add("bouton-principal");
        publier.setOnAction(e -> {
            publier.setDisable(true);
            PaireDeCles nouvelle = Elgamal.keyGen(Groupe.RFC_3526);
            // Seules la part publique et la preuve partent : la clé secrète reste ici.
            PreuveSchnorr preuve = Preuves.prouverConnaissance(
                    Groupe.RFC_3526, nouvelle, Contextes.publicationPart(id));
            DemandePublicationCle demande = DemandePublicationCle.newBuilder()
                    .setIdentifiant(id)
                    .setMotDePasse(mdp)
                    .setPartPublique(ByteString.copyFrom(nouvelle.publique().toByteArray()))
                    .setPreuveDefi(ByteString.copyFrom(preuve.defi().toByteArray()))
                    .setPreuveReponse(ByteString.copyFrom(preuve.reponse().toByteArray()))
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
                    JOURNAL.log(Level.WARNING, "Publication de la part impossible", ex);
                    message = "Urne injoignable.";
                }
                final String texte = message;
                final boolean publiee = ok;
                Platform.runLater(() -> {
                    if (publiee) {
                        publiee(nouvelle);
                        JOURNAL.info("Part publiée : scrutateur=" + id);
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
        partEnAttente = paire;
        changerEtat("Part publiée, en attente du lancement.");
    }

    /**
     * L'urne consomme la part au lancement : le premier référendum apparu dans la liste après la
     * publication est celui qu'elle a servi à lancer.
     */
    private synchronized List<ReferendumAffiche> noterNouveaux(List<ReferendumAffiche> ouverts) {
        for (ReferendumAffiche r : ouverts) {
            if (referendumsVus.add(r.id()) && partEnAttente != null) {
                partsParReferendum.put(r.id(), partEnAttente);
                partEnAttente = null;
                changerEtat("Part utilisée pour « " + r.question()
                        + " ». Publiez-en une nouvelle pour le prochain référendum.");
            }
        }
        return ouverts;
    }

    private synchronized void changerEtat(String texte) {
        etatPart = texte;
        Label affiche = statut;
        if (affiche != null) {
            Platform.runLater(() -> affiche.setText(texte));
        }
    }

    @Override
    protected void deconnecter() {
        synchronized (this) {
            partEnAttente = null;
            partsParReferendum.clear();
            referendumsVus.clear();
            etatPart = INVITE;
            statut = null;
        }
        super.deconnecter();
    }

    private void afficherScrutateur(ReferendumAffiche referendum) {
        PaireDeCles part;
        synchronized (this) {
            part = partsParReferendum.get(referendum.id());
        }
        EspaceScrutateurController scrutateur = new EspaceScrutateurController(
                identifiant(), referendum, part, this::afficherEspace);
        changerVue(Vues.avecEntete(scrutateur.getVue()));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
