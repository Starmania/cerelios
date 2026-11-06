package fr.cerelios.gui.commun;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.RoleCompte;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

public class ConnexionController {

    // Jeu de données local fake it until u make it
    private static final Map<String, String> JEU_MDP_LOCAL = Map.of(
            "electeur", "12345",
            "scrutateur", "12345",
            "admin", "12345");

    private final RoleCompte roleAttendu;
    private final Consumer<String> onConnect;
    private final VBox vue;
    private final TextField champIdentifiant;
    private final PasswordField champMotDePasse;
    private final Label erreurLabel;

    public ConnexionController(RoleCompte roleAttendu, Consumer<String> onConnect) {
        //vérification immédiate que les paramètres ne sont pas nulls
        this.roleAttendu = Objects.requireNonNull(roleAttendu, "roleAttendu");
        this.onConnect = Objects.requireNonNull(onConnect, "onConnect");

        Label titre = new Label("Connexion - " + EspaceApp.libelle(roleAttendu));
        titre.getStyleClass().add("titre-page");

        champIdentifiant = new TextField();
        champIdentifiant.setPromptText("Identifiant");

        champMotDePasse = new PasswordField();
        champMotDePasse.setPromptText("Mot de passe");

        erreurLabel = new Label();
        erreurLabel.getStyleClass().add("message-erreur");
        erreurLabel.managedProperty().bind(erreurLabel.visibleProperty());
        erreurLabel.setVisible(false);

        Button boutonValider = new Button("Se connecter");
        boutonValider.getStyleClass().add("bouton-principal");
        boutonValider.setOnAction(e -> authentifier());

        // suppression  éviter que la carte ne se rétrécisse quand le message d'erreur apparaît
        vue = new VBox(15, titre, champIdentifiant, champMotDePasse, erreurLabel, boutonValider);
        vue.setAlignment(Pos.CENTER);
        vue.getStyleClass().add("carte");
    }

    public Parent getVue() {
        return vue;
    }

    private void authentifier() {
        erreurLabel.setVisible(false);
        String identifiant = champIdentifiant.getText();
        String motDePasse = champMotDePasse.getText();

        // Utilisation de isBlank() pour rejeter les mots de passe composés uniquement
        // d'espaces
        if (identifiant.isBlank() || motDePasse.isBlank()) {
            afficherErreur("Veuillez remplir tous les champs.");
            return;
        }

        boutonActif(false);

        new Thread(() -> {
            boolean connecteAuServeur = false;
            boolean accesAccepte = false;

            try (Socket socket = new Socket("localhost", 8080)) {
                // Ajout d'un timeout de 5 secondes pour éviter un blocage indéfini si le
                // serveur ne répond rien
                socket.setSoTimeout(5000);
                connecteAuServeur = true;
                try (OutputStream out = socket.getOutputStream();
                        InputStream in = socket.getInputStream()) {

                    DemandeConnexion demande = DemandeConnexion.newBuilder()
                            .setIdentifiant(identifiant)
                            .setMotDePasse(motDePasse)
                            .build();

                    Message requete = Message.newBuilder()
                            .setDemandeConnexion(demande)
                            .build();

                    requete.writeDelimitedTo(out);

                    Message reponseMsg = Message.parseDelimitedFrom(in);

                    if (reponseMsg != null && reponseMsg.hasReponseConnexion()) {
                        ReponseConnexion reponse = reponseMsg.getReponseConnexion();
                        if (reponse.getAcceptee()) {
                            // Distinction du message d'erreur si le compte est valide mais n'a pas le bon
                            // rôle
                            if (reponse.getRolesList().contains(roleAttendu)) {
                                accesAccepte = true;
                            }
                        }
                    }
                }
            } catch (Exception e) {
                // Si impossible de joindre le serveur, passage en mode local (fake it until u
                // make it)
                connecteAuServeur = false;
            }

            final boolean finalConnecteAuServeur = connecteAuServeur;
            final boolean finalAccesAccepte = accesAccepte;

            Platform.runLater(() -> {
                if (finalConnecteAuServeur) {
                    if (finalAccesAccepte) {
                        onConnect.accept(identifiant);
                    } else {
                        // Message adapté si l'accès est refusé par le serveur
                        afficherErreur("Identifiant, mot de passe ou rôle incorrect.");
                    }
                } else {
                    // Vérification sur le jeu de mots de passe local mis à jour ("12345") si le
                    // serveur est injoignable
                    String mdpAttendu = JEU_MDP_LOCAL.get(identifiant);
                    if (mdpAttendu != null && mdpAttendu.equals(motDePasse)) {
                        onConnect.accept(identifiant);
                    } else {
                        afficherErreur("Identifiant ou mot de passe incorrect (Mode Local).");
                    }
                }
                boutonActif(true);
            });
        }).start();
    }

    private void afficherErreur(String message) {
        erreurLabel.setText(message);
        erreurLabel.setVisible(true);
        champMotDePasse.clear();
    }

    private void boutonActif(boolean actif) {
        vue.getChildren().forEach(noeud -> {
            if (noeud instanceof Button btn) {
                btn.setDisable(!actif);
            }
        });
    }
}
