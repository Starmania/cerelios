package fr.cerelios.urne;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Groupe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Point de lancement de l'urne : comptes lus dans un fichier, organisateur et
 * serveur TCP.
 */
public final class UrneMain {

    private static final Logger JOURNAL = Logger.getLogger(UrneMain.class.getName());
    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final int PORT_PAR_DEFAUT = 8080;
    private static final String FICHIER_COMPTES_PAR_DEFAUT = "comptes.txt";

    private UrneMain() {
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.getInteger("cerelios.port", PORT_PAR_DEFAUT);
        Path fichierComptes = Path.of(System.getProperty("cerelios.comptes", FICHIER_COMPTES_PAR_DEFAUT));

        Authentification authentification = new Authentification();
        int nombre = chargerComptes(authentification, fichierComptes);
        JOURNAL.info(nombre + " compte(s) chargé(s) depuis " + fichierComptes.toAbsolutePath());

        // Appelé une fois à la clôture de chaque référendum : pour l'instant, on
        // journalise seulement.
        Referundum.Scrutateurs scrutateurs = (idReferendum, agregat) -> JOURNAL
                .info("Clôture du référendum " + idReferendum
                        + " : agrégat à déchiffrer par les scrutateurs");

        Organisateur organisateur = new Organisateur(GROUPE, scrutateurs);

        // DÉMO UNIQUEMENT : le compte "scrutateur" a déjà publié sa part de clé, pour
        // qu'un
        // administrateur puisse lancer un référendum sans passer par l'espace
        // scrutateur.
        // Une part ne sert qu'à un référendum : redémarre l'urne pour en lancer un
        // autre.
        organisateur.publierPart("scrutateur", Elgamal.keyGen(GROUPE).publique());

        ServeurUrne serveur = new ServeurUrne(port, authentification, organisateur);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                serveur.close();
            } catch (IOException e) {
                JOURNAL.warning("Fermeture du serveur : " + e.getMessage());
            }
        }));

        JOURNAL.info("Urne démarrée sur le port " + serveur.ouvrir());
        serveur.demarrer(); // bloque tant que le serveur tourne
    }

    /**
     * Inscrit les comptes du fichier, une ligne par compte :
     * {@code identifiant:motdepasse:ROLE1,ROLE2}.
     * Les lignes vides et celles qui commencent par # sont ignorées.
     *
     * @return le nombre de comptes inscrits
     * @throws IllegalArgumentException si une ligne est invalide (le numéro de
     *                                  ligne est indiqué)
     */
    private static int chargerComptes(Authentification authentification, Path fichier) throws IOException {
        if (!Files.isReadable(fichier)) {
            JOURNAL.warning("Fichier des comptes introuvable (" + fichier.toAbsolutePath()
                    + "). Création d'un administrateur par défaut (admin/admin).");
            authentification.inscrire("admin", "admin", Set.of(Role.ADMINISTRATEUR));
            return 1;
        }

        int nombre = 0;
        int numero = 0;
        for (String brute : Files.readAllLines(fichier)) {
            numero++;
            String ligne = brute.trim();
            if (ligne.isEmpty() || ligne.startsWith("#")) {
                continue;
            }
            String[] parties = ligne.split(":", 3);
            if (parties.length != 3 || parties[0].isBlank() || parties[1].isEmpty()) {
                throw new IllegalArgumentException(
                        "Ligne " + numero + " invalide (attendu identifiant:motdepasse:ROLES)");
            }
            try {
                Set<Role> roles = Arrays.stream(parties[2].split(","))
                        .map(String::trim)
                        .map(Role::valueOf)
                        .collect(Collectors.toSet());
                authentification.inscrire(parties[0].trim(), parties[1], roles);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Ligne " + numero + " : " + e.getMessage(), e);
            }
            nombre++;
        }
        return nombre;
    }
}
