package fr.cerelios.urne;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Base des comptes de l'urne, dans un fichier SQLite. Elle remplace {@code comptes.txt}, qui
 * contenait tous les mots de passe en clair : la table ne contient que l'identifiant, l'adresse
 * mail, les rôles, le sel et l'empreinte PBKDF2 de chaque compte.
 */
public final class BaseComptes implements DepotComptes, AutoCloseable {

    private static final String SCHEMA = """
            CREATE TABLE IF NOT EXISTS compte (
                identifiant TEXT PRIMARY KEY,
                adresse     TEXT NOT NULL,
                roles       TEXT NOT NULL,
                sel         BLOB,
                empreinte   BLOB
            )""";

    private final Connection connexion;

    /**
     * Ouvre la base {@code fichier}, et la crée si elle n'existe pas.
     *
     * @throws SQLException si le fichier n'est pas une base SQLite lisible
     */
    public BaseComptes(Path fichier) throws SQLException {
        Path dossier = fichier.toAbsolutePath().getParent();
        try {
            Files.createDirectories(dossier);
        } catch (IOException e) {
            throw new UncheckedIOException("Dossier de la base impossible à créer : " + dossier, e);
        }
        connexion = DriverManager.getConnection("jdbc:sqlite:" + fichier.toAbsolutePath());
        try (Statement creation = connexion.createStatement()) {
            creation.execute(SCHEMA);
        }
    }

    @Override
    public synchronized List<Enregistrement> tous() {
        try (Statement requete = connexion.createStatement();
                ResultSet lignes = requete.executeQuery(
                        "SELECT identifiant, adresse, roles, sel, empreinte FROM compte ORDER BY identifiant")) {
            List<Enregistrement> comptes = new ArrayList<>();
            while (lignes.next()) {
                comptes.add(new Enregistrement(
                        lignes.getString(1),
                        lignes.getString(2),
                        roles(lignes.getString(3)),
                        lignes.getBytes(4),
                        lignes.getBytes(5)));
            }
            return comptes;
        } catch (SQLException e) {
            throw new IllegalStateException("Lecture de la base des comptes impossible", e);
        }
    }

    @Override
    public synchronized void ajouter(Enregistrement compte) {
        try (PreparedStatement insertion = connexion.prepareStatement(
                "INSERT OR IGNORE INTO compte (identifiant, adresse, roles, sel, empreinte) VALUES (?, ?, ?, ?, ?)")) {
            insertion.setString(1, compte.identifiant());
            insertion.setString(2, compte.adresse());
            insertion.setString(3, compte.roles().stream().map(Role::name).sorted().collect(Collectors.joining(",")));
            insertion.setBytes(4, compte.sel());
            insertion.setBytes(5, compte.empreinte());
            if (insertion.executeUpdate() == 0) {
                throw new IllegalArgumentException("Identifiant déjà inscrit : " + compte.identifiant());
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Écriture dans la base des comptes impossible", e);
        }
    }

    @Override
    public synchronized void changerMotDePasse(String identifiant, byte[] sel, byte[] empreinte) {
        try (PreparedStatement modification = connexion.prepareStatement(
                "UPDATE compte SET sel = ?, empreinte = ? WHERE identifiant = ?")) {
            modification.setBytes(1, sel);
            modification.setBytes(2, empreinte);
            modification.setString(3, identifiant);
            modification.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Écriture dans la base des comptes impossible", e);
        }
    }

    @Override
    public synchronized void close() throws SQLException {
        connexion.close();
    }

    private static Set<Role> roles(String colonne) {
        return Arrays.stream(colonne.split(",")).map(Role::valueOf).collect(Collectors.toSet());
    }
}
