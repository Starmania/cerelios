package fr.cerelios.gui.commun;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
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

    private final RoleCompte roleAttendu;
    private final Consumer<String> onConnect;
    private final VBox vue;
    private final TextField champIdentifiant;
    private final PasswordField champMotDePasse;
    private final Label erreurLabel;

    public ConnexionController(RoleCompte roleAttendu, Consumer<String> onConnect) {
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

        vue = new VBox(15, titre, champIdentifiant, champMotDePasse, erreurLabel, boutonValider);
        vue.setAlignment(Pos.CENTER);
        vue.getStyleClass().add("carte");
        vue.setMaxWidth(300);
    }

    public Parent getVue() {
        return vue;
    }

    private void authentifier() {
        erreurLabel.setVisible(false);
        String identifiant = champIdentifiant.getText();
        String motDePasse = champMotDePasse.getText();

        if (identifiant.isBlank() || motDePasse.isBlank()) {
            afficherErreur("Veuillez remplir tous les champs.");
            return;
        }

        boutonActif(false);

        new Thread(() -> {
            try (Socket socket = new Socket("localhost", 8080)) {
                socket.setSoTimeout(5000);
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

                    Platform.runLater(() -> {
                        if (reponseMsg != null && reponseMsg.hasReponseConnexion()) {
                            ReponseConnexion reponse = reponseMsg.getReponseConnexion();
                            if (reponse.getAcceptee()) {
                                if (reponse.getRolesList().contains(roleAttendu)) {
                                    onConnect.accept(identifiant);
                                } else {
                                    afficherErreur("Compte non autorisé pour cet espace.");
                                }
                            } else {
                                afficherErreur("Identifiant ou mot de passe incorrect.");
                            }
                        } else {
                            afficherErreur("Réponse invalide du serveur.");
                        }
                        boutonActif(true);
                    });
                }
            } catch (Exception e) {
                Platform.runLater(() -> {
                    afficherErreur("Impossible de joindre le serveur de l'urne.");
                    boutonActif(true);
                });
            }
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
