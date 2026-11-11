package fr.cerelios.gui.commun;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLException;

import com.google.protobuf.InvalidProtocolBufferException;

import fr.cerelios.protocole.ClientSocket;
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
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Écran de connexion d'un espace (électeur, scrutateur, administrateur).
 *
 * <p>
 * Règle de sécurité principale : une connexion n'est acceptée que si le compte
 * est
 * authentifié ET possède le rôle de l'espace demandé ({@code roleAttendu}). Un
 * compte
 * valide sans ce rôle est refusé, avec un message distinct du mot de passe
 * incorrect.
 *
 * <p>
 * Si le serveur est injoignable, un mode local de secours (données de
 * démonstration)
 * applique les mêmes règles. Toute tentative refusée est journalisée.
 */
public class ConnexionController {

    private static final Logger JOURNAL = Logger.getLogger(ConnexionController.class.getName());
    private static final double LARGEUR_CARTE = 380;

    // Jeu de données local pour le mode secours
    private static final Map<String, String> JEU_MDP_LOCAL = Map.of(
            "electeur", "12345",
            "scrutateur", "12345",
            "admin", "12345");

    private static final Map<String, RoleCompte> JEU_ROLE_LOCAL = Map.of(
            "electeur", RoleCompte.ROLE_ELECTEUR,
            "scrutateur", RoleCompte.ROLE_SCRUTATEUR,
            "admin", RoleCompte.ROLE_ADMINISTRATEUR);

    private enum Resultat {
        ACCEPTE, IDENTIFIANTS_INVALIDES, ROLE_REFUSE, BLOQUE, ERREUR_PROTOCOLE, CONNEXION_NON_SURE
    }

    private volatile long secondesBlocage;
    private final RoleCompte roleAttendu;
    private final BiConsumer<String, String> onConnect;
    private final ClientSocket client = ClientSocket.parDefaut();
    private final StackPane vue;
    private final Button boutonValider;
    private final TextField champIdentifiant;
    private final PasswordField champMotDePasse;
    private final Label erreurLabel;

    public ConnexionController(RoleCompte roleAttendu, BiConsumer<String, String> onConnect) {
        this.roleAttendu = Objects.requireNonNull(roleAttendu, "roleAttendu");
        this.onConnect = Objects.requireNonNull(onConnect, "onConnect");

        Label titre = new Label("Connexion - " + EspaceApp.libelle(roleAttendu));
        titre.getStyleClass().add("titre-page");

        champIdentifiant = new TextField();
        champIdentifiant.setPromptText("Identifiant");
        champIdentifiant.setOnAction(e -> authentifier());

        champMotDePasse = new PasswordField();
        champMotDePasse.setPromptText("Mot de passe");
        champMotDePasse.setOnAction(e -> authentifier());

        erreurLabel = new Label();
        erreurLabel.getStyleClass().add("message-erreur");
        erreurLabel.setWrapText(true);
        erreurLabel.managedProperty().bind(erreurLabel.visibleProperty());
        erreurLabel.setVisible(false);

        boutonValider = new Button("Se connecter");
        boutonValider.getStyleClass().add("bouton-principal");
        boutonValider.setMaxWidth(Double.MAX_VALUE);
        boutonValider.setOnAction(e -> authentifier());

        VBox carte = new VBox(15, titre, champIdentifiant, champMotDePasse, erreurLabel, boutonValider);
        carte.setAlignment(Pos.CENTER);
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(LARGEUR_CARTE);
        carte.setMaxWidth(LARGEUR_CARTE);
        carte.setMaxHeight(VBox.USE_PREF_SIZE);

        vue = new StackPane(carte);
        vue.setAlignment(Pos.CENTER);
        vue.setMaxWidth(Double.MAX_VALUE);
        vue.setMaxHeight(Double.MAX_VALUE);
    }

    public Parent getVue() {
        return vue;
    }

    private void authentifier() {
        erreurLabel.setVisible(false);
        final String identifiant = champIdentifiant.getText().trim();
        final String motDePasse = champMotDePasse.getText();

        if (identifiant.isEmpty() || motDePasse.isEmpty()) {
            afficherErreur("Veuillez remplir tous les champs.");
            return;
        }

        boutonValider.setDisable(true);

        Thread threadConnexion = new Thread(() -> {
            boolean modeLocal = false;
            Resultat resultat;

            try {
                resultat = interrogerServeur(identifiant, motDePasse);
            } catch (InvalidProtocolBufferException e) {
                JOURNAL.log(Level.SEVERE, "Réponse illisible du serveur", e);
                resultat = Resultat.ERREUR_PROTOCOLE;
            } catch (SSLException e) {
                // Certificat inconnu : peut-être un faux serveur.
                JOURNAL.log(Level.SEVERE, "Connexion non sécurisée refusée", e);
                resultat = Resultat.CONNEXION_NON_SURE;
            } catch (IOException e) {
                JOURNAL.log(Level.WARNING, "Serveur injoignable ou muet, passage en mode local", e);
                modeLocal = true;
                resultat = verifierEnLocal(identifiant, motDePasse);
            } catch (RuntimeException e) {
                JOURNAL.log(Level.SEVERE, "Erreur inattendue lors de la connexion", e);
                resultat = Resultat.ERREUR_PROTOCOLE;
            }

            if (resultat != Resultat.ACCEPTE) {
                JOURNAL.log(Level.WARNING,
                        "Tentative de connexion refusée : identifiant={0}, espace={1}, motif={2}, mode={3}",
                        new Object[] { identifiant, roleAttendu, resultat, modeLocal ? "local" : "serveur" });
            }

            final Resultat finalResultat = resultat;
            final boolean finalModeLocal = modeLocal;

            Platform.runLater(() -> {
                if (finalResultat == Resultat.ACCEPTE) {
                    onConnect.accept(identifiant, motDePasse);
                } else {
                    afficherErreur(message(finalResultat, finalModeLocal));
                }
                boutonValider.setDisable(false);
            });
        });

        threadConnexion.setDaemon(true);
        threadConnexion.start();
    }

    private Resultat interrogerServeur(String identifiant, String motDePasse) throws IOException {
        DemandeConnexion demande = DemandeConnexion.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .build();

        Message requete = Message.newBuilder()
                .setDemandeConnexion(demande)
                .build();

        Message reponseMsg = client.envoyer(requete);

        if (!reponseMsg.hasReponseConnexion()) {
            return Resultat.ERREUR_PROTOCOLE;
        }
        ReponseConnexion reponse = reponseMsg.getReponseConnexion();
        if (!reponse.getAcceptee()) {
            if (reponse.getBloqueSecondes() > 0) {
                secondesBlocage = reponse.getBloqueSecondes();
                return Resultat.BLOQUE;
            }
            return Resultat.IDENTIFIANTS_INVALIDES;
        }
        return reponse.getRolesList().contains(roleAttendu)
                ? Resultat.ACCEPTE
                : Resultat.ROLE_REFUSE;
    }

    private Resultat verifierEnLocal(String identifiant, String motDePasse) {
        String cle = identifiant.toLowerCase(Locale.ROOT);
        String mdpAttendu = JEU_MDP_LOCAL.get(cle);
        if (mdpAttendu == null || !mdpAttendu.equals(motDePasse)) {
            return Resultat.IDENTIFIANTS_INVALIDES;
        }
        return JEU_ROLE_LOCAL.get(cle) == roleAttendu
                ? Resultat.ACCEPTE
                : Resultat.ROLE_REFUSE;
    }

    private String message(Resultat resultat, boolean modeLocal) {
        String suffixe = modeLocal ? " " : "";
        return switch (resultat) {
            case IDENTIFIANTS_INVALIDES -> "Identifiant ou mot de passe incorrect." + suffixe;
            case ROLE_REFUSE -> "Ce compte n'a pas accès à cet espace." + suffixe;
            case ERREUR_PROTOCOLE -> "Réponse inattendue du serveur. Réessayez plus tard.";
            case CONNEXION_NON_SURE -> "Connexion refusée : le certificat du serveur n'est pas reconnu.";
            case ACCEPTE -> "";
            case BLOQUE -> {
                long minutes = Math.max(1, (secondesBlocage + 59) / 60);
                yield "Compte bloqué après plusieurs échecs. Réessayez dans " + minutes + " minute"
                        + (minutes > 1 ? "s" : "") + ".";
            }
        };
    }

    private void afficherErreur(String message) {
        erreurLabel.setText(message);
        erreurLabel.setVisible(true);
        champMotDePasse.clear();
    }
}
