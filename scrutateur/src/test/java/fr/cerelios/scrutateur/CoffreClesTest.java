package fr.cerelios.scrutateur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoffreClesTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final String MOT_DE_PASSE = "k3m9px-4twa2c-8hqd7e";

    @TempDir
    Path racine;

    @Test
    void laCleRangeeSeRetrouveApresAvoirFermeLApplication() throws Exception {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        new CoffreCles(racine, "carole", GROUPE).ranger(cles, MOT_DE_PASSE);

        // Une nouvelle instance, comme après un redémarrage du poste.
        Optional<PaireDeCles> relue = new CoffreCles(racine, "carole", GROUPE).ouvrir(cles.publique(), MOT_DE_PASSE);

        assertEquals(Optional.of(cles), relue);
    }

    @Test
    void laCleRelueDechiffreLAgregat() throws Exception {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        CoffreCles coffre = new CoffreCles(racine, "carole", GROUPE);
        coffre.ranger(cles, MOT_DE_PASSE);
        Chiffre agregat = Elgamal.agrege(GROUPE, Elgamal.encrypt(GROUPE, cles.publique(), 1),
                Elgamal.encrypt(GROUPE, cles.publique(), 1));

        PaireDeCles relue = coffre.ouvrir(cles.publique(), MOT_DE_PASSE).orElseThrow();

        assertEquals(2, Elgamal.decrypt(GROUPE, agregat, relue.secrete(), 2));
    }

    @Test
    void uneCleJamaisRangeeEstAbsente() throws Exception {
        assertEquals(Optional.empty(),
                new CoffreCles(racine, "carole", GROUPE).ouvrir(Elgamal.keyGen(GROUPE).publique(), MOT_DE_PASSE));
    }

    @Test
    void sansLeMotDePasseLeFichierNeDonneRien() throws Exception {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        CoffreCles coffre = new CoffreCles(racine, "carole", GROUPE);
        coffre.ranger(cles, MOT_DE_PASSE);

        assertThrows(CoffreCles.CleIllisibleException.class, () -> coffre.ouvrir(cles.publique(), "mauvais"));
        // La clé secrète n'est pas écrite en clair, ni en décimal ni en hexadécimal.
        String contenu = new String(Files.readAllBytes(coffre.fichier(cles.publique())), StandardCharsets.ISO_8859_1);
        assertFalse(contenu.contains(cles.secrete().toString()));
        assertFalse(contenu.contains(cles.secrete().toString(16)));
        byte[] brut = Files.readAllBytes(coffre.fichier(cles.publique()));
        byte[] secret = cles.secrete().toByteArray();
        assertFalse(new String(brut, StandardCharsets.ISO_8859_1)
                .contains(new String(secret, StandardCharsets.ISO_8859_1)));
    }

    @Test
    void unFichierModifieEstDetecteEtRefuse() throws Exception {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        CoffreCles coffre = new CoffreCles(racine, "carole", GROUPE);
        coffre.ranger(cles, MOT_DE_PASSE);
        Path fichier = coffre.fichier(cles.publique());
        byte[] contenu = Files.readAllBytes(fichier);

        for (int position : new int[] {20, 40, contenu.length - 1}) {
            byte[] modifie = contenu.clone();
            modifie[position] ^= 1;
            Files.write(fichier, modifie);
            assertThrows(CoffreCles.CleIllisibleException.class, () -> coffre.ouvrir(cles.publique(), MOT_DE_PASSE),
                    "octet " + position);
        }
        Files.write(fichier, new byte[] {1, 2, 3});
        assertThrows(CoffreCles.CleIllisibleException.class, () -> coffre.ouvrir(cles.publique(), MOT_DE_PASSE));
    }

    @Test
    void leFichierDUnAutreScrutateurOuDUneAutreCleEstRefuse() throws Exception {
        PaireDeCles carole = Elgamal.keyGen(GROUPE);
        PaireDeCles autre = Elgamal.keyGen(GROUPE);
        CoffreCles coffreCarole = new CoffreCles(racine, "carole", GROUPE);
        CoffreCles coffreDavid = new CoffreCles(racine, "david", GROUPE);
        coffreCarole.ranger(carole, MOT_DE_PASSE);

        // Copié dans le dossier de david, avec le même mot de passe.
        Files.createDirectories(coffreDavid.fichier(carole.publique()).getParent());
        Files.copy(coffreCarole.fichier(carole.publique()), coffreDavid.fichier(carole.publique()));
        assertThrows(CoffreCles.CleIllisibleException.class,
                () -> coffreDavid.ouvrir(carole.publique(), MOT_DE_PASSE));

        // Renommé pour passer pour une autre clé publique.
        Files.copy(coffreCarole.fichier(carole.publique()), coffreCarole.fichier(autre.publique()));
        assertThrows(CoffreCles.CleIllisibleException.class,
                () -> coffreCarole.ouvrir(autre.publique(), MOT_DE_PASSE));
    }

    @Test
    void seulLeProprietaireLitLeFichier() throws Exception {
        PaireDeCles cles = Elgamal.keyGen(GROUPE);
        CoffreCles coffre = new CoffreCles(racine, "carole", GROUPE);
        coffre.ranger(cles, MOT_DE_PASSE);

        Set<PosixFilePermission> droits = Files.getPosixFilePermissions(coffre.fichier(cles.publique()));
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), droits);
    }

    @Test
    void unIdentifiantQuiSortiraitDuDossierEstRefuse() {
        assertThrows(IllegalArgumentException.class, () -> new CoffreCles(racine, "../eve", GROUPE));
        assertThrows(IllegalArgumentException.class, () -> new CoffreCles(racine, "..", GROUPE));
        assertTrue(Files.notExists(racine.resolve("eve")));
    }
}
