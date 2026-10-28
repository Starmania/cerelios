package fr.cerelios.gui.scrutateur;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.scrutateur.ScrutinDemo.Part;
import java.util.List;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Espace du scrutateur : génération de sa part de clé et clé du référendum qui en résulte. */
public class EspaceScrutateurController {

    private final String identifiant;
    private final ReferendumAffiche referendum;
    private final Runnable surRetour;
    private final ScrutinDemo scrutin;

    private final Button generer = new Button("Générer ma part de clé");
    private final Label partPublique = new Label("Aucune part générée pour ce référendum.");
    private final VBox parts = new VBox(5);
    private final Label cleReferendum = new Label();

    // Reste dans ce programme : seule la part publique part vers l'urne.
    private PaireDeCles cles;

    public EspaceScrutateurController(String identifiant, ReferendumAffiche referendum, Runnable surRetour) {
        this.identifiant = identifiant;
        this.referendum = referendum;
        this.surRetour = surRetour;
        this.scrutin = new ScrutinDemo(referendum.titre());
    }

    public Parent getVue() {
        generer.setDefaultButton(true);
        generer.setOnAction(e -> genererPart());
        partPublique.setWrapText(true);
        cleReferendum.setWrapText(true);

        Button retour = new Button("Retour");
        retour.setOnAction(e -> surRetour.run());
        HBox boutons = new HBox(10, retour);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        VBox racine = new VBox(10,
                new Label("Espace scrutateur : " + referendum.titre()),
                new Label("Connecté : " + identifiant),
                generer, partPublique,
                new Label("Parts reçues par l'urne :"), parts,
                cleReferendum, boutons);
        racine.setPadding(new Insets(20));
        ScrollPane defilement = new ScrollPane(racine);
        defilement.setFitToWidth(true);
        return defilement;
    }

    private void genererPart() {
        cles = Elgamal.keyGen(ScrutinDemo.GROUPE);
        generer.setDisable(true);
        partPublique.setText("Votre part publique : h = " + ScrutinDemo.abreger(cles.publique())
                + "\nVotre part secrète ne quitte pas cet ordinateur.");

        List<Part> recues = scrutin.parts(identifiant, cles.publique(),
                Preuves.prouverConnaissance(ScrutinDemo.GROUPE, cles, scrutin.contexte(identifiant)));
        parts.getChildren().setAll(recues.stream().map(EspaceScrutateurController::ligne).toList());
        cleReferendum.setText("Clé du référendum : h = h₁ × h₂ × h₃ mod p = "
                + ScrutinDemo.abreger(ScrutinDemo.cle(recues)));
    }

    private static Label ligne(Part part) {
        String verdict = part.preuveValide() ? "✔ preuve vérifiée" : "✘ preuve refusée";
        return new Label(part.scrutateur() + " : " + ScrutinDemo.abreger(part.publique()) + "  " + verdict);
    }
}
