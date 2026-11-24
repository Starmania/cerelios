package fr.cerelios.protocole;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Réglages des programmes lus dans un fichier {@code .properties} (une ligne {@code clé = valeur}
 * par réglage, {@code #} pour les commentaires), pour ne pas tout passer en {@code -D} à chaque
 * lancement.
 *
 * <p>Le fichier est {@link #URNE} ou {@link #CLIENT} dans le dossier de lancement, ou celui que
 * désigne {@code -Dcerelios.config=...}. L'urne et les clients ont chacun le leur : celui de l'urne
 * contient des secrets qui ne doivent pas être copiés sur les postes des salariés. Ses clés sont les noms des propriétés système ({@code
 * cerelios.port}, {@code cerelios.smtp.hote}…) : une propriété passée en {@code -D} l'emporte sur le
 * fichier.
 *
 * <p>Un fichier qui contient un secret (une clé qui finit par {@code .mdp}) doit n'être lisible que
 * par son propriétaire, comme une clé SSH : sinon il est refusé.
 */
public final class Configuration {

    /** Fichier de l'urne, lu quand {@code cerelios.config} n'est pas donnée. */
    public static final String URNE = "cerelios.properties";
    /** Fichier des applications des salariés, lu quand {@code cerelios.config} n'est pas donnée. */
    public static final String CLIENT = "cerelios-client.properties";

    private static final Logger JOURNAL = Logger.getLogger(Configuration.class.getName());
    private static final Set<PosixFilePermission> LISIBLE_PAR_D_AUTRES = EnumSet.of(
            PosixFilePermission.GROUP_READ, PosixFilePermission.OTHERS_READ);

    private Configuration() {
    }

    /**
     * Charge le fichier de configuration dans les propriétés système, sans écraser celles qui sont
     * déjà définies. Sans fichier, ne fait rien : les {@code -D} et les valeurs par défaut suffisent.
     *
     * @return le fichier lu, s'il existe
     * @throws IllegalStateException si {@code cerelios.config} désigne un fichier absent, si le
     *     fichier est illisible, ou s'il contient un secret et que d'autres peuvent le lire
     */
    public static Optional<Path> charger(String fichierParDefaut) {
        String designe = System.getProperty("cerelios.config");
        Path fichier = Path.of(designe != null ? designe : fichierParDefaut);
        if (!Files.exists(fichier)) {
            if (designe != null) {
                throw new IllegalStateException("Fichier de configuration introuvable : " + fichier.toAbsolutePath());
            }
            return Optional.empty();
        }
        Properties lues = lire(fichier);
        verifierLesDroits(fichier, lues);
        int ajoutees = 0;
        for (String cle : lues.stringPropertyNames()) {
            if (System.getProperty(cle) == null) {
                System.setProperty(cle, lues.getProperty(cle).trim());
                ajoutees++;
            }
        }
        JOURNAL.info("Configuration lue dans " + fichier.toAbsolutePath() + " : " + ajoutees + " réglage(s)");
        return Optional.of(fichier);
    }

    static Properties lire(Path fichier) {
        Properties lues = new Properties();
        try (Reader lecteur = Files.newBufferedReader(fichier, StandardCharsets.UTF_8)) {
            lues.load(lecteur);
        } catch (IOException e) {
            throw new IllegalStateException("Fichier de configuration illisible : " + fichier.toAbsolutePath(), e);
        }
        return lues;
    }

    /** Clés secrètes présentes dans {@code lues} : celles qui finissent par {@code .mdp}. */
    static List<String> secrets(Properties lues) {
        return lues.stringPropertyNames().stream().filter(c -> c.endsWith(".mdp")).sorted().toList();
    }

    private static void verifierLesDroits(Path fichier, Properties lues) {
        List<String> secrets = secrets(lues);
        if (secrets.isEmpty()) {
            return;
        }
        Set<PosixFilePermission> droits;
        try {
            droits = Files.getPosixFilePermissions(fichier);
        } catch (UnsupportedOperationException e) {
            // Windows : pas de droits POSIX à vérifier.
            return;
        } catch (IOException e) {
            throw new IllegalStateException("Droits du fichier de configuration illisibles : " + fichier, e);
        }
        if (droits.stream().anyMatch(LISIBLE_PAR_D_AUTRES::contains)) {
            throw new IllegalStateException("Le fichier " + fichier.toAbsolutePath() + " contient "
                    + String.join(", ", secrets) + " et d'autres utilisateurs peuvent le lire : chmod 600 "
                    + fichier);
        }
    }
}
