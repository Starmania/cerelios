package fr.cerelios.urne;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Groupe;

import java.io.IOException;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Point de lancement de l'urne : comptes de démonstration, organisateur et serveur TCP.
 * Le port se règle avec {@code -Dcerelios.port=...} (8080 par défaut).
 */
public final class UrneMain {

    private static final Logger JOURNAL = Logger.getLogger(UrneMain.class.getName());
    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final int PORT_PAR_DEFAUT = 8080;

    private UrneMain() {}

    public static void main(String[] args) throws IOException {
        int port = Integer.getInteger("cerelios.port", PORT_PAR_DEFAUT);

        // Comptes de démonstration, les mêmes que le mode local de l'interface.
        Authentification authentification = new Authentification();
        authentification.inscrire("electeur", "12345", Set.of(Role.ELECTEUR));
        authentification.inscrire("scrutateur", "12345", Set.of(Role.SCRUTATEUR));
        authentification.inscrire("admin", "12345", Set.of(Role.ADMINISTRATEUR));

        // Appelé une fois à la clôture de chaque référendum : pour l'instant, on journalise seulement.
        Referundum.Scrutateurs scrutateurs = (idReferendum, agregat) ->
                JOURNAL.info("Clôture du référendum " + idReferendum
                        + " : agrégat à déchiffrer par les scrutateurs");

        Organisateur organisateur = new Organisateur(GROUPE, scrutateurs);

        // DÉMO UNIQUEMENT : le compte "scrutateur" a déjà publié sa part de clé, pour qu'un
        // administrateur puisse lancer un référendum sans passer par l'espace scrutateur.
        // Une part ne sert qu'à un référendum : redémarre l'urne pour en lancer un autre.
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
}
