package fr.cerelios.gui.commun;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import fr.cerelios.gui.ReferendumAffiche;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import java.util.Objects;

/**
 * Écran de choix du référendum, commun aux espaces qui portent sur un
 * référendum. La liste est rechargée régulièrement.
 */
public class ChoixReferendumController {

    private static final Logger JOURNAL = Logger.getLogger(ChoixReferendumController.class.getName());

    /**
     * mettre à true pour tester l'affichage quand aucun référendum n'est en cours
     * (démo).
     */
    private static final boolean TEST_LISTE_VIDE = false;

    private static final Duration PERIODE_RAFRAICHISSEMENT = Duration.seconds(3);

    private final String identifiant;
    private final Runnable surDeconnexion;
    private final Consumer<ReferendumAffiche> surChoix;
    private final Callable<List<ReferendumAffiche>> chargeur;
    private final ListView<ReferendumAffiche> liste = new ListView<>();
    private final Label vide = new Label("Chargement…");
    private boolean chargementEnCours;
    private VBox carte;

    /**
     * Liste de démonstration (espace scrutateur, en attendant son branchement sur
     * l'urne).
     */
    public ChoixReferendumController(String identifiant, Runnable surDeconnexion,
            Consumer<ReferendumAffiche> surChoix) {
        this(identifiant, surDeconnexion, surChoix, ChoixReferendumController::referendumsDemo);
    }

    public ChoixReferendumController(String identifiant, Runnable surDeconnexion,
            Consumer<ReferendumAffiche> surChoix, Callable<List<ReferendumAffiche>> chargeur) {
        this.identifiant = Objects.requireNonNull(identifiant, "identifiant");
        this.surDeconnexion = Objects.requireNonNull(surDeconnexion, "surDeconnexion");
        this.surChoix = Objects.requireNonNull(surChoix, "surChoix");
        this.chargeur = Objects.requireNonNull(chargeur, "chargeur");
    }

    public Parent getVue() {
        Label titre = new Label("Choix du référendum");
        titre.getStyleClass().add("titre-page");
        Label connecte = new Label("Connecté en tant que " + identifiant);
        connecte.getStyleClass().add("sous-titre");

        liste.setPlaceholder(vide);

        Button choisir = new Button("Voter");

        vide.getStyleClass().add("vide");
        liste.setPrefHeight(220);

        // Double-clic sur un référendum = le choisir
        liste.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                choisir();
            }
        });

        choisir.getStyleClass().add("bouton-principal");
        choisir.setDefaultButton(true);
        choisir.disableProperty().bind(liste.getSelectionModel().selectedItemProperty().isNull());
        choisir.setOnAction(e -> choisir());

        Button actualiser = new Button("Actualiser");
        actualiser.getStyleClass().add("bouton-secondaire");
        actualiser.setOnAction(e -> charger());

        Button deconnexion = new Button("Déconnexion");
        deconnexion.getStyleClass().add("bouton-secondaire");
        deconnexion.setOnAction(e -> surDeconnexion.run());

        HBox boutons = new HBox(10, deconnexion, actualiser, choisir);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        carte = new VBox(14, new VBox(4, titre, connecte), liste, boutons);
        VBox.setVgrow(liste, Priority.ALWAYS);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(460);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);

        charger();
        demarrerRafraichissement();
        return carte;
    }

    /**
     * Recharge la liste toutes les 3 s, et s'arrête dès que l'écran n'est plus
     * affiché.
     */
    private void demarrerRafraichissement() {
        Timeline minuterie = new Timeline();
        minuterie.getKeyFrames().add(new KeyFrame(PERIODE_RAFRAICHISSEMENT, e -> {
            if (carte.getScene() == null || carte.getScene().getRoot() == null
                    || !estAffiche()) {
                minuterie.stop();
            } else {
                charger();
            }
        }));
        minuterie.setCycleCount(Animation.INDEFINITE);
        minuterie.play();
    }

    private boolean estAffiche() {
        // L'écran est remplacé par changerVue : sa carte n'a alors plus de scène.
        return carte.getScene() != null && carte.getParent() != null;
    }

    private void charger() {
        if (chargementEnCours) {
            return;
        }
        chargementEnCours = true;
        Task<List<ReferendumAffiche>> tache = new Task<>() {
            @Override
            protected List<ReferendumAffiche> call() throws Exception {
                return chargeur.call();
            }
        };
        tache.setOnSucceeded(e -> {
            chargementEnCours = false;
            majListe(tache.getValue());
        });
        tache.setOnFailed(e -> {
            chargementEnCours = false;
            JOURNAL.log(Level.WARNING, "Liste des référendums indisponible", tache.getException());
            if (liste.getItems().isEmpty()) {
                vide.setText("Impossible de joindre l'urne.");
            }
        });
        Thread fil = new Thread(tache, "liste-referendums");
        fil.setDaemon(true);
        fil.start();
    }

    /** Met la liste à jour en gardant la sélection de l'utilisateur. */
    private void majListe(List<ReferendumAffiche> nouveaux) {
        ReferendumAffiche selection = liste.getSelectionModel().getSelectedItem();
        String idSelection = selection == null ? null : selection.id();

        vide.setText("Aucun référendum en cours.");
        liste.setItems(FXCollections.observableArrayList(nouveaux));

        if (idSelection != null) {
            nouveaux.stream()
                    .filter(r -> idSelection.equals(r.id()))
                    .findFirst()
                    .ifPresent(r -> liste.getSelectionModel().select(r));
        }
    }

    public static List<ReferendumAffiche> referendumsDemo() {
        if (TEST_LISTE_VIDE) {
            return List.of();
        }
        return List.of(
                new ReferendumAffiche("Référendum 1", "Êtes-vous favorable à la question 1 ?"),
                new ReferendumAffiche("Référendum 2", "Êtes-vous favorable à la question 2 ?"),
                new ReferendumAffiche("Référendum 3", "Êtes-vous favorable à la question 3 ?"));
    }

    private void choisir() {
        ReferendumAffiche r = liste.getSelectionModel().getSelectedItem();
        if (r != null) {
            surChoix.accept(r);
        }
    }
}
