package fr.cerelios.gui.administrateur;

import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.messages.CompteInscrit;
import fr.cerelios.protocole.messages.DemandeInscription;
import fr.cerelios.protocole.messages.DemandeListeComptes;
import fr.cerelios.protocole.messages.DemandeNouveauMotDePasse;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseInscription;
import fr.cerelios.protocole.messages.ReponseListeComptes;
import fr.cerelios.protocole.messages.RoleCompte;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Comptes des salariés, vus par l'administrateur : inscription d'un salarié, liste des comptes et
 * envoi d'un nouveau mot de passe à qui a perdu le sien.
 * L'administrateur ne choisit ni ne voit aucun mot de passe : l'urne le tire et l'envoie elle-même
 * au salarié par mail.
 */
public class ComptesController {

    private static final Logger JOURNAL = Logger.getLogger(ComptesController.class.getName());

    private final String identifiant;
    private final String motDePasse;
    private final ClientSocket client = ClientSocket.parDefaut();

    private final TextField champCompte = new TextField();
    private final TextField champAdresse = new TextField();
    private final CheckBox electeur = new CheckBox("Électeur");
    private final CheckBox scrutateur = new CheckBox("Scrutateur");
    private final CheckBox administrateur = new CheckBox("Administrateur");
    private final Label retour = new Label();
    private final Button boutonInscrire = new Button("Inscrire");
    private final Button boutonNouveau = new Button("Envoyer un nouveau mot de passe");
    private final ListView<CompteInscrit> liste = new ListView<>();

    public ComptesController(String identifiant, String motDePasse) {
        this.identifiant = identifiant;
        this.motDePasse = motDePasse;
    }

    public Parent getVue() {
        Label titre = new Label("Comptes des salariés");
        titre.getStyleClass().add("titre-page");
        Label explication = new Label("Le mot de passe est tiré par l'urne et envoyé au salarié par mail :"
                + " vous ne le voyez jamais.");
        explication.getStyleClass().add("sous-titre");
        explication.setWrapText(true);

        champCompte.setPromptText("Identifiant");
        champAdresse.setPromptText("prenom.nom@entreprise.fr");
        electeur.setSelected(true);
        // L'administrateur et le scrutateur sont deux personnes distinctes.
        administrateur.selectedProperty().addListener((o, avant, coche) -> {
            if (coche) {
                scrutateur.setSelected(false);
            }
        });
        scrutateur.selectedProperty().addListener((o, avant, coche) -> {
            if (coche) {
                administrateur.setSelected(false);
            }
        });

        retour.setWrapText(true);
        retour.managedProperty().bind(retour.visibleProperty());
        retour.setVisible(false);

        boutonInscrire.getStyleClass().add("bouton-principal");
        boutonInscrire.setOnAction(e -> inscrire());
        HBox boutons = new HBox(10, boutonInscrire);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        liste.setPrefHeight(200);
        liste.setPlaceholder(new Label("Chargement…"));
        liste.setCellFactory(l -> new ListCell<>() {
            @Override
            protected void updateItem(CompteInscrit compte, boolean vide) {
                super.updateItem(compte, vide);
                setText(vide || compte == null ? null : decrire(compte));
            }
        });

        VBox carte = new VBox(12,
                new VBox(4, titre, explication),
                champ("Identifiant", champCompte),
                champ("Adresse mail", champAdresse),
                champ("Rôles", roles()),
                retour,
                boutons,
                champ("Comptes inscrits", liste),
                boutonsCompte());
        carte.getStyleClass().add("carte");
        carte.setPrefWidth(500);
        carte.setMaxWidth(Region.USE_PREF_SIZE);
        carte.setMaxHeight(Region.USE_PREF_SIZE);
        charger();
        return carte;
    }

    private HBox boutonsCompte() {
        boutonNouveau.getStyleClass().add("bouton-secondaire");
        boutonNouveau.disableProperty().bind(liste.getSelectionModel().selectedItemProperty().isNull());
        boutonNouveau.setOnAction(e -> nouveauMotDePasse());
        HBox boutons = new HBox(10, boutonNouveau);
        boutons.setAlignment(Pos.CENTER_RIGHT);
        return boutons;
    }

    /** L'ancien mot de passe cesse aussitôt de fonctionner ; le nouveau part par mail. */
    private void nouveauMotDePasse() {
        CompteInscrit compte = liste.getSelectionModel().getSelectedItem();
        if (compte == null) {
            return;
        }
        retour.setVisible(false);
        executer(() -> {
            Message rep = client.envoyer(Message.newBuilder().setDemandeNouveauMotDePasse(
                    DemandeNouveauMotDePasse.newBuilder()
                            .setIdentifiant(identifiant)
                            .setMotDePasse(motDePasse)
                            .setCompte(compte.getIdentifiant())).build());
            if (!rep.hasReponseNouveauMotDePasse()) {
                throw new IOException("Réponse inattendue de l'urne");
            }
            return rep.getReponseNouveauMotDePasse();
        }, r -> {
            if (r.getEnvoye()) {
                afficher("Nouveau mot de passe envoyé à " + compte.getIdentifiant()
                        + " ; l'ancien ne fonctionne plus.", false);
            } else {
                afficher("Nouveau mot de passe pour " + compte.getIdentifiant() + " : " + r.getErreur(), true);
            }
            charger();
        }, "Envoi impossible");
    }

    /** Les cases des rôles passent à la ligne plutôt que d'être tronquées dans une fenêtre étroite. */
    private FlowPane roles() {
        FlowPane roles = new FlowPane(14, 6, electeur, scrutateur, administrateur);
        for (CheckBox c : new CheckBox[] {electeur, scrutateur, administrateur}) {
            c.setMinWidth(Region.USE_PREF_SIZE);
        }
        return roles;
    }

    static String decrire(CompteInscrit compte) {
        String roles = compte.getRolesList().stream().map(ComptesController::libelle).collect(Collectors.joining(", "));
        return compte.getIdentifiant() + "  ·  " + roles + "  ·  " + compte.getAdresseMail()
                + (compte.getMotDePasseValide() ? "" : "  ·  sans mot de passe valide");
    }

    private static String libelle(RoleCompte role) {
        return switch (role) {
            case ROLE_ELECTEUR -> "électeur";
            case ROLE_SCRUTATEUR -> "scrutateur";
            case ROLE_ADMINISTRATEUR -> "administrateur";
            default -> role.name();
        };
    }

    private static VBox champ(String libelle, Node saisie) {
        Label etiquette = new Label(libelle);
        etiquette.getStyleClass().add("libelle-champ");
        return new VBox(4, etiquette, saisie);
    }

    private void inscrire() {
        retour.setVisible(false);
        String compte = champCompte.getText().trim();
        String adresse = champAdresse.getText().trim();
        if (compte.isEmpty() || adresse.isEmpty()) {
            afficher("Veuillez saisir l'identifiant et l'adresse mail.", true);
            return;
        }
        DemandeInscription.Builder demande = DemandeInscription.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setCompte(compte)
                .setAdresseMail(adresse);
        if (electeur.isSelected()) {
            demande.addRoles(RoleCompte.ROLE_ELECTEUR);
        }
        if (scrutateur.isSelected()) {
            demande.addRoles(RoleCompte.ROLE_SCRUTATEUR);
        }
        if (administrateur.isSelected()) {
            demande.addRoles(RoleCompte.ROLE_ADMINISTRATEUR);
        }
        if (demande.getRolesCount() == 0) {
            afficher("Choisissez au moins un rôle.", true);
            return;
        }
        boutonInscrire.setDisable(true);
        executer(() -> {
            Message rep = client.envoyer(Message.newBuilder().setDemandeInscription(demande).build());
            if (!rep.hasReponseInscription()) {
                throw new IOException("Réponse inattendue de l'urne");
            }
            return rep.getReponseInscription();
        }, r -> {
            boutonInscrire.setDisable(false);
            surInscription(compte, r);
        }, "Inscription impossible");
    }

    private void surInscription(String compte, ReponseInscription reponse) {
        if (!reponse.getAcceptee()) {
            afficher("Inscription refusée : " + reponse.getErreur(), true);
        } else if (!reponse.getMailEnvoye()) {
            afficher("Compte " + compte + " créé, mais " + reponse.getAvertissement() + ".", true);
        } else {
            afficher("Compte " + compte + " créé : son mot de passe lui a été envoyé par mail.", false);
            champCompte.clear();
            champAdresse.clear();
        }
        charger();
    }

    private void charger() {
        executer(() -> {
            Message rep = client.envoyer(Message.newBuilder().setDemandeListeComptes(DemandeListeComptes.newBuilder()
                    .setIdentifiant(identifiant)
                    .setMotDePasse(motDePasse)).build());
            ReponseListeComptes r = rep.getReponseListeComptes();
            if (!r.getErreur().isEmpty()) {
                throw new IOException(r.getErreur());
            }
            return List.copyOf(r.getComptesList());
        }, comptes -> {
            liste.setPlaceholder(new Label("Aucun compte."));
            liste.setItems(FXCollections.observableArrayList(comptes));
        }, "Liste des comptes indisponible");
    }

    private void afficher(String message, boolean erreur) {
        retour.getStyleClass().setAll("label", erreur ? "message-erreur" : "sous-titre");
        retour.setText(message);
        retour.setVisible(true);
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
            boutonInscrire.setDisable(false);
            Throwable cause = tache.getException();
            JOURNAL.log(Level.WARNING, echec, cause);
            afficher(echec + " : " + (cause.getMessage() != null ? cause.getMessage() : "erreur inattendue"), true);
        });
        Thread fil = new Thread(tache, "comptes");
        fil.setDaemon(true);
        fil.start();
    }
}
