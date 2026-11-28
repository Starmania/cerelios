package fr.cerelios.gui.electeur;

import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.gui.Vues;
import java.time.Instant;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Écran affiché après le vote : le reçu, à conserver pour retrouver son bulletin. */
public class RecuController {

    private final String recu;
    private final Instant dateFin;
    private final Runnable surRetour;
    private final Label message = new Label();

    public RecuController(String recu, Instant dateFin, Runnable surRetour) {
        this.recu = recu;
        this.dateFin = dateFin;
        this.surRetour = surRetour;
    }

    public Parent getVue() {
        // Sélectionnable mais pas modifiable, pour qu'on puisse le copier à la main.
        // Retour à la ligne automatique : un saut de ligne inséré serait copié avec le reçu.
        TextArea champ = new TextArea(recu);
        champ.setEditable(false);
        champ.setWrapText(true);
        champ.setPrefRowCount(2);
        champ.setStyle("-fx-font-family: monospace");

        Label explication = new Label("Ce reçu est l'empreinte de votre bulletin chiffré : il ne révèle pas "
                + "votre vote. Conservez-le pour vérifier ensuite que votre bulletin est dans l'urne.");
        explication.setWrapText(true);

        Label quand = new Label("Le résultat sera disponible après la date de fin, le "
                + ReferendumAffiche.date(dateFin) + " : revenez le consulter depuis la liste des référendums.");
        quand.setWrapText(true);

        Button copier = new Button("Copier le reçu");
        copier.getStyleClass().add("bouton-secondaire");
        copier.setOnAction(e -> {
            ClipboardContent contenu = new ClipboardContent();
            contenu.putString(recu);
            Clipboard.getSystemClipboard().setContent(contenu);
            message.setText("Reçu copié.");
        });

        Button retour = new Button("Retour à l'accueil");
        retour.getStyleClass().add("bouton-principal");
        retour.setDefaultButton(true);
        retour.setOnAction(e -> surRetour.run());

        HBox boutons = new HBox(10, copier, retour);
        boutons.setAlignment(Pos.CENTER_RIGHT);

        Label titre = new Label("Votre vote a été enregistré");
        titre.getStyleClass().add("titre-page");
        Label libelle = new Label("Votre reçu");
        libelle.getStyleClass().add("libelle-champ");
        explication.getStyleClass().add("sous-titre");
        message.getStyleClass().add("sous-titre");
        VBox racine = Vues.carte(titre, libelle,
                champ, explication, quand, boutons, message);
        return racine;
    }
}
