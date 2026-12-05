package fr.cerelios.gui.administrateur;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.messages.DemandeClesPubliees;
import fr.cerelios.protocole.messages.DemandeLancement;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseLancement;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Écran de l'administrateur : lance un référendum (question, deux réponses,
 * durée, scrutateur). Le scrutateur se choisit parmi ceux qui ont publié une
 * clé, et la date de fin calculée s'affiche avant le lancement.
 * L'urne ne gardant pas de session, le mot de passe est redemandé à chaque
 * lancement ; il n'est
 * jamais conservé ni journalisé.
 */
public class AdminController {

    private static final Logger JOURNAL = Logger.getLogger(AdminController.class.getName());

    private final String identifiant;
    private final Runnable surDeconnexion;
    private final ClientSocket client = ClientSocket.parDefaut();

    private final TextField champQuestion = new TextField();
    private final TextField champReponse1 = new TextField("Non");
    private final TextField champReponse2 = new TextField("Oui");
    private final TextField champDuree = new TextField("60");
    private static final DateTimeFormatter FORMAT_FIN =
            DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH'h'mm", Locale.FRENCH);

    private final ComboBox<String> champScrutateur = new ComboBox<>();
    private final Label finPrevue = new Label();
    private final Label retour = new Label();
    private final Button boutonLancer = new Button("Lancer le référendum");

    private final String motDePasse;

    public AdminController(String identifiant, String motDePasse, Runnable surDeconnexion) {
        this.identifiant = identifiant;
        this.motDePasse = motDePasse;
        this.surDeconnexion = surDeconnexion;
    }

    public Parent getVue() {
        Label titre = new Label("Lancer un référendum");
        titre.getStyleClass().add("titre-page");
        Label connecte = new Label("Connecté en tant que " + identifiant);
        connecte.getStyleClass().add("sous-titre");

        champQuestion.setPromptText("Ex. : Êtes-vous favorable à … ?");
        champScrutateur.setPromptText("Aucun scrutateur n'a publié de clé");
        champScrutateur.setMaxWidth(Double.MAX_VALUE);
        // Liste rechargée à chaque ouverture : un scrutateur a pu publier sa clé entre-temps.
        champScrutateur.setOnShowing(e -> chargerScrutateurs());
        Button actualiser = new Button("Actualiser");
        actualiser.getStyleClass().add("bouton-secondaire");
        actualiser.setOnAction(e -> chargerScrutateurs());
        HBox choixScrutateur = new HBox(10, champScrutateur, actualiser);
        HBox.setHgrow(champScrutateur, javafx.scene.layout.Priority.ALWAYS);
        chargerScrutateurs();

        finPrevue.getStyleClass().add("sous-titre");
        finPrevue.setWrapText(true);
        champDuree.textProperty().addListener((o, avant, apres) -> majFinPrevue());
        majFinPrevue();

        HBox reponses = new HBox(10, champReponse1, champReponse2);
        HBox.setHgrow(champReponse1, javafx.scene.layout.Priority.ALWAYS);
        HBox.setHgrow(champReponse2, javafx.scene.layout.Priority.ALWAYS);

        retour.setWrapText(true);
        retour.managedProperty().bind(retour.visibleProperty());
        retour.setVisible(false);

        boutonLancer.getStyleClass().add("bouton-principal");
        boutonLancer.setDefaultButton(true);
        boutonLancer.setOnAction(e -> lancer());

        Button deconnexion = new Button("Déconnexion");
        deconnexion.getStyleClass().add("bouton-secondaire");
        deconnexion.setOnAction(e -> surDeconnexion.run());

        HBox boutons = new HBox(10, deconnexion, boutonLancer);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        VBox carte = new VBox(12,
                new VBox(4, titre, connecte),
                champ("Question", champQuestion),
                champ("Réponses (codées 0 et 1)", reponses),
                champ("Durée (minutes)", new VBox(4, champDuree, finPrevue)),
                champ("Scrutateur désigné (parmi ceux qui ont publié une clé)", choixScrutateur),
                retour,
                boutons);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(500);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        return carte;
    }

    private static VBox champ(String libelle, Node saisie) {
        Label etiquette = new Label(libelle);
        etiquette.getStyleClass().add("libelle-champ");
        return new VBox(4, etiquette, saisie);
    }

    private void lancer() {
        retour.setVisible(false);

        String question = champQuestion.getText().trim();
        String reponse1 = champReponse1.getText().trim();
        String reponse2 = champReponse2.getText().trim();
        String scrutateur = champScrutateur.getValue() == null ? "" : champScrutateur.getValue();

        if (question.isEmpty() || reponse1.isEmpty() || reponse2.isEmpty()) {
            afficherErreur("Veuillez remplir la question et les deux réponses.");
            return;
        }
        if (scrutateur.isEmpty()) {
            afficherErreur("Choisissez un scrutateur. S'il n'y en a aucun, demandez à un scrutateur de publier sa clé.");
            return;
        }
        long minutes = minutes();
        if (minutes <= 0) {
            afficherErreur("La durée doit être un nombre de minutes strictement positif.");
            return;
        }

        DemandeLancement demande = DemandeLancement.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setQuestion(question)
                .addReponses(reponse1)
                .addReponses(reponse2)
                .setDateFin(Instant.now().plusSeconds(minutes * 60).getEpochSecond())
                .setScrutateur(scrutateur)
                .build();
        Message requete = Message.newBuilder().setDemandeLancement(demande).build();

        boutonLancer.setDisable(true);

        Thread fil = new Thread(() -> {
            String erreur = null;
            ReponseLancement reponse = null;
            try {
                Message msg = client.envoyer(requete);
                if (msg.hasReponseLancement()) {
                    reponse = msg.getReponseLancement();
                } else {
                    erreur = "Réponse inattendue du serveur.";
                }
            } catch (IOException e) {
                JOURNAL.log(Level.WARNING, "Lancement impossible : serveur injoignable ou réponse illisible", e);
                erreur = "Serveur injoignable. Le lancement nécessite l'urne.";
            } catch (RuntimeException e) {
                JOURNAL.log(Level.SEVERE, "Erreur inattendue lors du lancement", e);
                erreur = "Erreur inattendue lors du lancement.";
            }

            final String erreurFinale = erreur;
            final ReponseLancement reponseFinale = reponse;
            Platform.runLater(() -> {
                if (reponseFinale != null && reponseFinale.getAccepte()) {
                    JOURNAL.info("Référendum lancé : administrateur=" + identifiant
                            + ", id=" + reponseFinale.getIdReferendum());
                    afficherSucces("Référendum lancé.\nIdentifiant : " + reponseFinale.getIdReferendum()
                            + "\nEmpreinte de la clé : " + reponseFinale.getEmpreinteCle());
                    champQuestion.clear();
                    champDuree.setText("60");
                    chargerScrutateurs();
                } else if (reponseFinale != null) {
                    JOURNAL.warning("Lancement refusé : administrateur=" + identifiant
                            + ", motif=" + reponseFinale.getErreur());
                    afficherErreur("Lancement refusé : " + reponseFinale.getErreur());
                } else {
                    afficherErreur(erreurFinale);
                }
                boutonLancer.setDisable(false);
            });
        });
        fil.setDaemon(true);
        fil.start();
    }

    /** Minutes saisies, ou 0 si la saisie n'est pas un nombre strictement positif. */
    private long minutes() {
        try {
            return Math.max(0, Long.parseLong(champDuree.getText().trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void majFinPrevue() {
        long minutes = minutes();
        finPrevue.setText(minutes <= 0 ? "" : "Fin du vote si lancé maintenant : le "
                + FORMAT_FIN.format(Instant.now().plusSeconds(minutes * 60).atZone(ZoneId.systemDefault())));
    }

    private void chargerScrutateurs() {
        Thread fil = new Thread(() -> {
            List<String> prets;
            try {
                Message rep = client.envoyer(Message.newBuilder().setDemandeClesPubliees(DemandeClesPubliees.newBuilder()
                        .setIdentifiant(identifiant)
                        .setMotDePasse(motDePasse)).build());
                prets = List.copyOf(rep.getReponseClesPubliees().getScrutateursList());
            } catch (IOException e) {
                JOURNAL.log(Level.WARNING, "Liste des scrutateurs indisponible", e);
                return;
            }
            Platform.runLater(() -> {
                String choisi = champScrutateur.getValue();
                champScrutateur.setItems(FXCollections.observableArrayList(prets));
                if (choisi != null && prets.contains(choisi)) {
                    champScrutateur.setValue(choisi);
                } else if (prets.size() == 1) {
                    champScrutateur.setValue(prets.get(0));
                }
            });
        }, "scrutateurs-prets");
        fil.setDaemon(true);
        fil.start();
    }

    private void afficherErreur(String message) {
        retour.getStyleClass().setAll("label", "message-erreur");
        retour.setText(message);
        retour.setVisible(true);
    }

    private void afficherSucces(String message) {
        retour.getStyleClass().setAll("label", "sous-titre");
        retour.setText(message);
        retour.setVisible(true);
    }

}
