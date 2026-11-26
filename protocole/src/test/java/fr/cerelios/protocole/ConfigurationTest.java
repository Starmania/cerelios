package fr.cerelios.protocole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigurationTest {

    private static final String[] CLES = {
        "cerelios.config", "cerelios.test.port", "cerelios.test.hote", "cerelios.test.mdp"};

    @TempDir
    Path dossier;

    @AfterEach
    void oublier() {
        for (String cle : CLES) {
            System.clearProperty(cle);
        }
    }

    @Test
    void lesReglagesDuFichierDeviennentDesProprietesSysteme() throws Exception {
        Path fichier = ecrire("cerelios.test.port = 9090\n# commentaire\ncerelios.test.hote=urne.exemple.fr\n");

        assertEquals(Optional.of(fichier), Configuration.charger("absent.properties"));

        assertEquals("9090", System.getProperty("cerelios.test.port"));
        assertEquals("urne.exemple.fr", System.getProperty("cerelios.test.hote"));
    }

    @Test
    void uneOptionDeLaLigneDeCommandeLEmporteSurLeFichier() throws Exception {
        ecrire("cerelios.test.port = 9090\n");
        System.setProperty("cerelios.test.port", "7070");

        Configuration.charger("absent.properties");

        assertEquals("7070", System.getProperty("cerelios.test.port"));
    }

    @Test
    void sansFichierRienNeChange() {
        assertTrue(Configuration.charger(dossier.resolve("absent.properties").toString()).isEmpty());
    }

    @Test
    void unFichierDesigneMaisAbsentEstUneErreur() {
        System.setProperty("cerelios.config", dossier.resolve("absent.properties").toString());

        assertThrows(IllegalStateException.class, () -> Configuration.charger("x"));
    }

    @Test
    void unFichierAvecUnSecretLisibleParDAutresEstRefuse() throws Exception {
        Path fichier = ecrire("cerelios.test.mdp = secret\n");
        Files.setPosixFilePermissions(fichier, PosixFilePermissions.fromString("rw-r--r--"));

        IllegalStateException refus = assertThrows(IllegalStateException.class,
                () -> Configuration.charger("absent.properties"));

        assertTrue(refus.getMessage().contains("chmod 600"), refus.getMessage());
        assertEquals(null, System.getProperty("cerelios.test.mdp"));

        Files.setPosixFilePermissions(fichier, PosixFilePermissions.fromString("rw-------"));
        Configuration.charger("absent.properties");
        assertEquals("secret", System.getProperty("cerelios.test.mdp"));
    }

    private Path ecrire(String contenu) throws Exception {
        Path fichier = dossier.resolve("cerelios.properties");
        Files.writeString(fichier, contenu);
        System.setProperty("cerelios.config", fichier.toString());
        return fichier;
    }
}
