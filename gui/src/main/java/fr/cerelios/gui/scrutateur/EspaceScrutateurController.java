package fr.cerelios.gui.scrutateur;

import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.scrutateur.DepouillementClient.Etat;
import fr.cerelios.gui.scrutateur.ScrutateurApp.RechercheCle;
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
 * Dépouillement d'un référendum par son scrutateur, auprès de l'urne : il y lit l'agrégat publié à
 * la clôture, le déchiffre sur ce poste avec la clé secrète de ce référendum, et renvoie à l'urne le
 * nombre de voix de la réponse 1, qu'elle publie. L'état est rechargé régulièrement, pour voir le
 * référendum se clore.
 */
public class EspaceScrutateurController {

    /** État lu auprès de l'urne, et la clé secrète cherchée sur ce poste. */
    private record Lecture(Etat etat, RechercheCle cle) {
    }

    private static final Logger JOURNAL = Logger.getLogger(EspaceScrutateurController.class.getName());
    private static final Duration PERIODE_RAFRAICHISSEMENT = Duration.seconds(3);

    private final String identifiant;
    private final String motDePasse;
    private final ReferendumAffiche referendum;
    private final Function<BigInteger, RechercheCle> clesConnues;
    private final Consumer<ReferendumAffiche> surResultat;
    private final Runnable surRetour;

    private final Label etat = new Label("Chargement…");
    private final Label agregat = new Label();
    private final Label cle = new Label();
    private final Label message = new Label();
    private final Button dechiffrer = new Button("Déchiffrer et publier le résultat");
    private final Button voirResultat = new Button("Voir le résultat");
    private VBox carte;
    private Etat dernier;
    private RechercheCle derniereCle;
    private boolean envoiEnCours;

    /**
     * {@code clesConnues} retrouve, à partir d'une clé publique, la paire de clés gardée sur ce
     * poste ; appelée hors du fil JavaFX, elle peut être lente.
     */
    public EspaceScrutateurController(String identifiant, String motDePasse, ReferendumAffiche referendum,
            Function<BigInteger, RechercheCle> clesConnues, Consumer<ReferendumAffiche> surResultat,
            Runnable surRetour) {
        this.identifiant = identifiant;
        this.motDePasse = motDePasse;
        this.referendum = referendum;
        this.clesConnues = clesConnues;
        this.surResultat = surResultat;
        this.surRetour = surRetour;
    }

    public Parent getVue() {
        Label surtitre = new Label("DÉPOUILLEMENT");
        surtitre.getStyleClass().add("surtitre");
        Label question = new Label(referendum.question());
        question.getStyleClass().add("question");
        question.setWrapText(true);
        for (Label l : new Label[] {etat, agregat, cle, message}) {
            l.setWrapText(true);
        }
        etat.getStyleClass().add("sous-titre");
        message.getStyleClass().add("message-erreur");
        message.managedProperty().bind(message.visibleProperty());
        message.setVisible(false);
        agregat.setStyle("-fx-font-family: monospace");
        cle.setStyle("-fx-font-family: monospace");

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

        carte = new VBox(12, new VBox(6, surtitre, question), etat, agregat, cle, message, boutons);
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
        executer(() -> {
            Etat etat = DepouillementClient.etat(identifiant, motDePasse, referendum.id());
            return new Lecture(etat, clesConnues.apply(etat.clePublique()));
        }, lu -> afficher(lu.etat(), lu.cle()), "État du dépouillement indisponible");
    }

    private void afficher(Etat nouvel, RechercheCle recherche) {
        dernier = nouvel;
        derniereCle = recherche;
        message.setVisible(false);
        PaireDeCles cles = recherche.cles();

        if (nouvel.resultatPublie()) {
            etat.setText("Le résultat est publié.");
        } else if (nouvel.enCours()) {
            etat.setText("Référendum en cours : l'agrégat sera publié à sa clôture, à la date de fin.");
        } else if (nouvel.agregat().isEmpty()) {
            etat.setText("Aucun bulletin : il n'y a rien à déchiffrer.");
        } else {
            int n = nouvel.nombreBulletins();
            String pluriel = n > 1 ? "s" : "";
            etat.setText("Référendum clos, " + n + " bulletin" + pluriel + " reçu" + pluriel
                    + " : déchiffrez leur agrégat pour publier le résultat.");
        }
        agregat.setText(nouvel.agregat()
                .map(a -> "Agrégat publié : u = " + DepouillementClient.abreger(a.u())
                        + "\n                 v = " + DepouillementClient.abreger(a.v()))
                .orElse(""));
        agregat.setVisible(nouvel.agregat().isPresent());
        cle.setText("Clé du référendum : y = " + DepouillementClient.abreger(nouvel.clePublique())
                + (cles != null
                        ? "\nClé secrète gardée sur ce poste, chiffrée avec votre mot de passe ; elle n'en sort pas."
                        : "\nImpossible de dépouiller : " + recherche.probleme() + "."));

        dechiffrer.setDisable(envoiEnCours || cles == null || nouvel.resultatPublie()
                || nouvel.enCours() || nouvel.agregat().isEmpty());
        voirResultat.setVisible(nouvel.resultatPublie() || !nouvel.enCours() && nouvel.agregat().isEmpty());
    }

    private void dechiffrer() {
        Etat courant = dernier;
        PaireDeCles cles = courant == null || derniereCle == null ? null : derniereCle.cles();
        if (cles == null || courant.agregat().isEmpty()) {
            return;
        }
        Chiffre a = courant.agregat().get();
        envoiEnCours = true;
        dechiffrer.setDisable(true);
        etat.setText("Déchiffrement de l'agrégat…");
        executer(() -> {
                    int voix = DepouillementClient.dechiffrer(cles, a, courant.nombreBulletins());
                    DepouillementClient.publier(identifiant, motDePasse, referendum.id(), voix);
                    return voix;
                },
                voix -> {
                    envoiEnCours = false;
                    JOURNAL.info("Résultat publié : référendum=" + referendum.id());
                    charger();
                },
                "Dépouillement impossible");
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
            if (dernier != null && derniereCle != null) {
                afficher(dernier, derniereCle);
                message.setVisible(true);
            }
        });
        Thread fil = new Thread(tache, "depouillement");
        fil.setDaemon(true);
        fil.start();
    }
}
