package fr.cerelios.gui.scrutateur;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.scrutateur.ScrutinDemo.Part;
import fr.cerelios.gui.scrutateur.ScrutinDemo.Partiel;
import fr.cerelios.gui.scrutateur.ScrutinDemo.Resultat;
import java.util.List;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * Espace du scrutateur pour un référendum : sa part de clé, publiée depuis l'accueil, puis le
 * déchiffrement du résultat.
 */
public class EspaceScrutateurController {

    private final String identifiant;
    private final ReferendumAffiche referendum;
    private final Runnable surRetour;
    private final ScrutinDemo scrutin;

    private final Button generer = new Button("Générer ma part de clé");
    private final Label partPublique = new Label("Aucune part générée pour ce référendum.");
    private final VBox parts = new VBox(5);
    private final Label cleReferendum = new Label();
    private final Button dechiffrer = new Button("Clore et déchiffrer ma part");
    private final Label agregat = new Label();
    private final VBox partiels = new VBox(5);
    private final Label resultat = new Label();

    // Reste dans ce programme : seule la part publique part vers l'urne.
    private PaireDeCles cles;

    /**
     * {@code part} est la paire publiée depuis l'accueil et utilisée pour ce référendum ; nulle si
     * elle ne l'a pas été depuis cet écran, et le scrutateur peut alors en générer une.
     */
    public EspaceScrutateurController(String identifiant, ReferendumAffiche referendum, PaireDeCles part,
            Runnable surRetour) {
        this.identifiant = identifiant;
        this.referendum = referendum;
        this.cles = part;
        this.surRetour = surRetour;
        this.scrutin = new ScrutinDemo(referendum.titre());
    }

    public Parent getVue() {
        generer.setDefaultButton(true);
        generer.setOnAction(e -> genererPart());
        partPublique.setWrapText(true);
        cleReferendum.setWrapText(true);
        dechiffrer.setDisable(true);
        dechiffrer.setOnAction(e -> dechiffrerPart());
        agregat.setWrapText(true);
        resultat.setStyle("-fx-font-weight: bold");

        Button retour = new Button("Retour");
        retour.setOnAction(e -> surRetour.run());
        HBox boutons = new HBox(10, retour);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        VBox racine = new VBox(10,
                new Label("Espace scrutateur : " + referendum.titre()),
                new Label("Connecté : " + identifiant),
                generer, partPublique,
                new Label("Parts reçues par l'urne :"), parts,
                cleReferendum,
                dechiffrer, agregat, partiels, resultat, boutons);
        racine.setPadding(new Insets(20));
        if (cles != null) {
            // Déjà publiée depuis l'accueil : pas de seconde génération.
            generer.setVisible(false);
            generer.setManaged(false);
            afficherPart();
        }
        ScrollPane defilement = new ScrollPane(racine);
        defilement.setFitToWidth(true);
        return defilement;
    }

    private void genererPart() {
        cles = Elgamal.keyGen(ScrutinDemo.GROUPE);
        generer.setDisable(true);
        afficherPart();
    }

    private void afficherPart() {
        partPublique.setText("Votre part publique : h = " + ScrutinDemo.abreger(cles.publique())
                + "\nVotre part secrète ne quitte pas cet ordinateur.");

        List<Part> recues = scrutin.parts(identifiant, cles.publique(),
                Preuves.prouverConnaissance(ScrutinDemo.GROUPE, cles, scrutin.contexte(identifiant)));
        parts.getChildren().setAll(recues.stream().map(EspaceScrutateurController::ligne).toList());
        cleReferendum.setText("Clé du référendum : h = h₁ × h₂ × h₃ mod p = "
                + ScrutinDemo.abreger(ScrutinDemo.cle(recues)));
        dechiffrer.setDisable(false);
    }

    private void dechiffrerPart() {
        dechiffrer.setDisable(true);
        // Pour la démonstration, le référendum est clos dès que le scrutateur le demande.
        Chiffre publie = scrutin.cloturer();
        agregat.setText("Référendum clos. Agrégat des bulletins : (u, v) = ("
                + ScrutinDemo.abreger(publie.u()) + ", " + ScrutinDemo.abreger(publie.v()) + ")");

        List<Partiel> recus = scrutin.partiels(identifiant,
                Elgamal.dechiffrementPartiel(ScrutinDemo.GROUPE, publie, cles.secrete()),
                Preuves.prouverDechiffrement(ScrutinDemo.GROUPE, cles, publie, scrutin.contexte(identifiant)));
        partiels.getChildren().setAll(recus.stream().map(EspaceScrutateurController::ligne).toList());
        try {
            Resultat r = scrutin.depouiller(recus);
            resultat.setText("Résultat : " + r.oui() + " Oui, " + r.non() + " Non");
        } catch (DechiffrementImpossibleException ex) {
            resultat.setText("Déchiffrement impossible : " + ex.getMessage());
        }
    }

    private static Label ligne(Part part) {
        String verdict = part.preuveValide() ? "✔ preuve vérifiée" : "✘ preuve refusée";
        return new Label(part.scrutateur() + " : " + ScrutinDemo.abreger(part.publique()) + "  " + verdict);
    }

    private static Label ligne(Partiel partiel) {
        String verdict = partiel.preuveValide() ? "✔ preuve vérifiée" : "✘ preuve refusée";
        return new Label("d de " + partiel.scrutateur() + " : " + ScrutinDemo.abreger(partiel.valeur())
                + "  " + verdict);
    }
}
