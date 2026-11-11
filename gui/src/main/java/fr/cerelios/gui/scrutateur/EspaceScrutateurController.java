package fr.cerelios.gui.scrutateur;

import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.scrutateur.DepouillementClient.Etat;
import java.math.BigInteger;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Dépouillement d'un référendum par le scrutateur (US-25), auprès de l'urne : il y lit l'agrégat
 * publié à la clôture, calcule sur ce poste son déchiffrement partiel avec la part secrète de ce
 * référendum, et l'envoie avec sa preuve. Le résultat est publié quand tous les scrutateurs l'ont
 * fait. L'état est rechargé régulièrement, pour voir les autres scrutateurs avancer.
 */
public class EspaceScrutateurController {

    private static final Logger JOURNAL = Logger.getLogger(EspaceScrutateurController.class.getName());
    private static final Duration PERIODE_RAFRAICHISSEMENT = Duration.seconds(3);

    private final String identifiant;
    private final String motDePasse;
    private final ReferendumAffiche referendum;
    private final Function<BigInteger, PaireDeCles> partsConnues;
    private final Consumer<ReferendumAffiche> surResultat;
    private final Runnable surRetour;

    private final Label etat = new Label("Chargement…");
    private final Label agregat = new Label();
    private final Label part = new Label();
    private final VBox scrutateurs = new VBox(4);
    private final Label message = new Label();
    private final Button dechiffrer = new Button("Déchiffrer ma part");
    private final Button voirResultat = new Button("Voir le résultat");
    private VBox carte;
    private Etat dernier;
    private boolean envoiEnCours;

    /**
     * {@code partsConnues} retrouve, à partir d'une part publique, la paire de clés publiée depuis
     * ce poste ; nulle si elle n'y est pas.
     */
    public EspaceScrutateurController(String identifiant, String motDePasse, ReferendumAffiche referendum,
            Function<BigInteger, PaireDeCles> partsConnues, Consumer<ReferendumAffiche> surResultat,
            Runnable surRetour) {
        this.identifiant = identifiant;
        this.motDePasse = motDePasse;
        this.referendum = referendum;
        this.partsConnues = partsConnues;
        this.surResultat = surResultat;
        this.surRetour = surRetour;
    }

    public Parent getVue() {
        Label surtitre = new Label("DÉPOUILLEMENT");
        surtitre.getStyleClass().add("surtitre");
        Label question = new Label(referendum.question());
        question.getStyleClass().add("question");
        question.setWrapText(true);
        for (Label l : new Label[] {etat, agregat, part, message}) {
            l.setWrapText(true);
        }
        etat.getStyleClass().add("sous-titre");
        message.getStyleClass().add("message-erreur");
        message.managedProperty().bind(message.visibleProperty());
        message.setVisible(false);
        agregat.setStyle("-fx-font-family: monospace");
        part.setStyle("-fx-font-family: monospace");

        dechiffrer.getStyleClass().add("bouton-principal");
        dechiffrer.setDisable(true);
        dechiffrer.setOnAction(e -> dechiffrer());
        voirResultat.getStyleClass().add("bouton-principal");
        voirResultat.managedProperty().bind(voirResultat.visibleProperty());
        voirResultat.setVisible(false);
        voirResultat.setOnAction(e -> surResultat.accept(referendum));
        Button retour = new Button("Retour");
        retour.getStyleClass().add("bouton-secondaire");
        retour.setOnAction(e -> surRetour.run());
        HBox boutons = new HBox(10, retour, voirResultat, dechiffrer);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        Label titreScrutateurs = new Label("Scrutateurs du référendum");
        titreScrutateurs.getStyleClass().add("libelle-champ");
        carte = new VBox(12, new VBox(6, surtitre, question), etat, agregat, part,
                titreScrutateurs, scrutateurs, message, boutons);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(520);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);

        charger();
        Timeline minuterie = new Timeline();
        minuterie.getKeyFrames().add(new KeyFrame(PERIODE_RAFRAICHISSEMENT, e -> {
            if (carte.getScene() == null || carte.getParent() == null) {
                minuterie.stop();
            } else {
                charger();
            }
        }));
        minuterie.setCycleCount(Animation.INDEFINITE);
        minuterie.play();
        return carte;
    }

    private void charger() {
        if (envoiEnCours) {
            return;
        }
        executer(() -> DepouillementClient.etat(identifiant, motDePasse, referendum.id()), this::afficher,
                "État du dépouillement indisponible");
    }

    private void afficher(Etat nouvel) {
        dernier = nouvel;
        message.setVisible(false);
        PaireDeCles cles = partsConnues.apply(nouvel.partPublique());
        boolean aDechiffre = nouvel.ontDechiffre().contains(identifiant);

        if (nouvel.resultatPublie()) {
            etat.setText("Tous les scrutateurs ont déchiffré : le résultat est publié.");
        } else if (nouvel.enCours()) {
            etat.setText("Référendum en cours : l'agrégat sera publié à sa clôture, à la date de fin.");
        } else if (nouvel.agregat().isEmpty()) {
            etat.setText("Aucun bulletin : il n'y a rien à déchiffrer.");
        } else if (aDechiffre) {
            etat.setText("Votre déchiffrement partiel a été accepté. En attente des autres scrutateurs.");
        } else {
            etat.setText("Référendum clos : déchiffrez votre part de l'agrégat.");
        }
        agregat.setText(nouvel.agregat()
                .map(a -> "Agrégat publié : u = " + DepouillementClient.abreger(a.u())
                        + "\n                 v = " + DepouillementClient.abreger(a.v()))
                .orElse(""));
        agregat.setVisible(nouvel.agregat().isPresent());
        part.setText("Votre part pour ce référendum : h = " + DepouillementClient.abreger(nouvel.partPublique())
                + (cles != null
                        ? "\nPart secrète présente sur ce poste ; elle n'en sort pas."
                        : "\nPart secrète absente de ce poste : elle n'existe que dans la session qui l'a publiée."));

        scrutateurs.getChildren().setAll(nouvel.scrutateurs().stream()
                .map(s -> new Label((nouvel.ontDechiffre().contains(s) ? "✔ " : "… ") + s
                        + (s.equals(identifiant) ? " (vous)" : "")
                        + (nouvel.ontDechiffre().contains(s) ? " : déchiffrement partiel vérifié" : " : en attente")))
                .toList());

        dechiffrer.setDisable(envoiEnCours || cles == null || aDechiffre || nouvel.resultatPublie()
                || nouvel.enCours() || nouvel.agregat().isEmpty());
        voirResultat.setVisible(nouvel.resultatPublie() || !nouvel.enCours() && nouvel.agregat().isEmpty());
    }

    private void dechiffrer() {
        Etat courant = dernier;
        PaireDeCles cles = courant == null ? null : partsConnues.apply(courant.partPublique());
        if (cles == null || courant.agregat().isEmpty()) {
            return;
        }
        Chiffre a = courant.agregat().get();
        envoiEnCours = true;
        dechiffrer.setDisable(true);
        etat.setText("Calcul du déchiffrement partiel et de sa preuve…");
        executer(() -> DepouillementClient.dechiffrer(identifiant, motDePasse, referendum.id(), cles, a),
                publie -> {
                    envoiEnCours = false;
                    JOURNAL.info("Déchiffrement partiel accepté : référendum=" + referendum.id());
                    charger();
                },
                "Déchiffrement partiel refusé");
    }

    private <T> void executer(Callable<T> appel, Consumer<T> succes, String echec) {
        Task<T> tache = new Task<>() {
            @Override
            protected T call() throws Exception {
                return appel.call();
            }
        };
        tache.setOnSucceeded(e -> succes.accept(tache.getValue()));
        tache.setOnFailed(e -> {
            envoiEnCours = false;
            Throwable cause = tache.getException();
            JOURNAL.log(Level.WARNING, echec, cause);
            message.setText(echec + " : " + (cause.getMessage() != null ? cause.getMessage() : "erreur inattendue"));
            message.setVisible(true);
            if (dernier != null) {
                afficher(dernier);
                message.setVisible(true);
            }
        });
        Thread fil = new Thread(tache, "depouillement");
        fil.setDaemon(true);
        fil.start();
    }
}
