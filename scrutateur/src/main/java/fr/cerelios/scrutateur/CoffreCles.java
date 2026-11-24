package fr.cerelios.scrutateur;

import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Clés secrètes d'un scrutateur, gardées sur son poste entre la publication de la clé publique et
 * le dépouillement, chiffrées avec une clé dérivée de son mot de passe.
 *
 * <p>Un fichier par clé, nommé d'après l'empreinte de la clé publique. Il contient un sel et un nonce
 * tirés au hasard, puis la clé secrète chiffrée en AES-256-GCM avec une clé dérivée du mot de passe
 * par PBKDF2-HMAC-SHA256. GCM authentifie le contenu : un fichier modifié est refusé. L'identifiant
 * du scrutateur et la clé publique sont authentifiés avec lui : le fichier d'un autre scrutateur, ou
 * renommé pour passer pour une autre clé, est refusé aussi.
 *
 * <p>Copié sans le mot de passe, le fichier ne révèle rien : il faut retrouver le mot de passe, et
 * chaque essai coûte 600 000 itérations de PBKDF2.
 */
public final class CoffreCles {

    /** Erreur de lecture d'un fichier de clé : mauvais mot de passe, ou fichier modifié. */
    public static final class CleIllisibleException extends Exception {
        CleIllisibleException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final byte[] ENTETE = "cerelios-cle-1".getBytes(StandardCharsets.US_ASCII);
    private static final int ITERATIONS = 600_000;
    private static final int OCTETS_SEL = 16;
    private static final int OCTETS_NONCE = 12;
    private static final int BITS_ETIQUETTE = 128;
    private static final String EXTENSION = ".cle";
    private static final SecureRandom ALEA = new SecureRandom();

    private final Path dossier;
    private final String identifiant;
    private final Groupe groupe;

    /** Clés de {@code identifiant}, rangées dans {@code racine/identifiant/}. */
    public CoffreCles(Path racine, String identifiant, Groupe groupe) {
        this.identifiant = Objects.requireNonNull(identifiant, "identifiant");
        if (!identifiant.matches("[A-Za-z0-9._-]{1,64}") || identifiant.startsWith(".")) {
            throw new IllegalArgumentException("Identifiant impropre à un nom de dossier : " + identifiant);
        }
        this.dossier = Objects.requireNonNull(racine, "racine").resolve(identifiant);
        this.groupe = Objects.requireNonNull(groupe, "groupe");
    }

    /**
     * Dossier par défaut : {@code cerelios.cles}, sinon {@code .cerelios/cles} dans le dossier
     * personnel de l'utilisateur.
     */
    public static Path racineParDefaut() {
        return Path.of(System.getProperty("cerelios.cles",
                Path.of(System.getProperty("user.home"), ".cerelios", "cles").toString()));
    }

    /**
     * Range {@code cles} sur ce poste, chiffrée avec {@code motDePasse}. À appeler avant d'envoyer la
     * clé publique à l'urne : une clé publiée dont le secret serait perdu rendrait le référendum
     * indépouillable.
     *
     * @throws IOException si le fichier ne peut pas être écrit
     */
    public void ranger(PaireDeCles cles, String motDePasse) throws IOException {
        Objects.requireNonNull(cles, "cles");
        Objects.requireNonNull(motDePasse, "motDePasse");
        byte[] sel = new byte[OCTETS_SEL];
        byte[] nonce = new byte[OCTETS_NONCE];
        ALEA.nextBytes(sel);
        ALEA.nextBytes(nonce);
        byte[] secret = cles.secrete().toByteArray();
        byte[] chiffre;
        try {
            Cipher aes = aes(Cipher.ENCRYPT_MODE, motDePasse, sel, nonce, cles.publique());
            chiffre = aes.doFinal(secret);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM indisponible dans ce JDK", e);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
        byte[] contenu = ByteBuffer.allocate(ENTETE.length + OCTETS_SEL + OCTETS_NONCE + chiffre.length)
                .put(ENTETE).put(sel).put(nonce).put(chiffre).array();

        Files.createDirectories(dossier);
        restreindre(dossier, "rwx------");
        Path fichier = fichier(cles.publique());
        // Écrit à côté puis renommé : un arrêt pendant l'écriture ne laisse pas de fichier tronqué.
        Path provisoire = Files.createTempFile(dossier, "cle", ".tmp");
        try {
            restreindre(provisoire, "rw-------");
            Files.write(provisoire, contenu);
            try {
                Files.move(provisoire, fichier, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(provisoire, fichier, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(provisoire);
        }
    }

    /**
     * La paire de clés dont la clé publique est {@code publique}, si elle a été rangée sur ce poste.
     *
     * @throws CleIllisibleException si le mot de passe n'est pas le bon, ou si le fichier a été
     *     modifié, remplacé ou renommé
     * @throws IOException si le fichier existe mais ne peut pas être lu
     */
    public Optional<PaireDeCles> ouvrir(BigInteger publique, String motDePasse)
            throws IOException, CleIllisibleException {
        Objects.requireNonNull(publique, "publique");
        Objects.requireNonNull(motDePasse, "motDePasse");
        Path fichier = fichier(publique);
        if (!Files.exists(fichier)) {
            return Optional.empty();
        }
        byte[] contenu = Files.readAllBytes(fichier);
        int debut = ENTETE.length + OCTETS_SEL + OCTETS_NONCE;
        if (contenu.length <= debut + BITS_ETIQUETTE / 8
                || !Arrays.equals(Arrays.copyOf(contenu, ENTETE.length), ENTETE)) {
            throw new CleIllisibleException("Fichier de clé abîmé : " + fichier, null);
        }
        byte[] sel = Arrays.copyOfRange(contenu, ENTETE.length, ENTETE.length + OCTETS_SEL);
        byte[] nonce = Arrays.copyOfRange(contenu, ENTETE.length + OCTETS_SEL, debut);
        byte[] secret;
        try {
            secret = aes(Cipher.DECRYPT_MODE, motDePasse, sel, nonce, publique)
                    .doFinal(contenu, debut, contenu.length - debut);
        } catch (AEADBadTagException e) {
            throw new CleIllisibleException(
                    "Clé secrète illisible : mot de passe différent de celui de la publication, ou fichier modifié", e);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM indisponible dans ce JDK", e);
        }
        BigInteger x = new BigInteger(1, secret);
        Arrays.fill(secret, (byte) 0);
        // Ne peut pas arriver avec GCM, sauf erreur de programmation : on vérifie quand même.
        if (!groupe.g().modPow(x, groupe.p()).equals(publique)) {
            throw new CleIllisibleException("La clé secrète ne correspond pas à la clé publique", null);
        }
        return Optional.of(new PaireDeCles(x, publique));
    }

    /** Fichier de la clé {@code publique} : l'empreinte SHA-256 de la clé publique, en hexadécimal. */
    Path fichier(BigInteger publique) {
        try {
            byte[] empreinte = MessageDigest.getInstance("SHA-256").digest(publique.toByteArray());
            return dossier.resolve(HexFormat.of().formatHex(empreinte) + EXTENSION);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible dans ce JDK", e);
        }
    }

    private Cipher aes(int mode, String motDePasse, byte[] sel, byte[] nonce, BigInteger publique)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(motDePasse.toCharArray(), sel, ITERATIONS, 256);
        byte[] cle;
        try {
            cle = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(mode, new SecretKeySpec(cle, "AES"), new GCMParameterSpec(BITS_ETIQUETTE, nonce));
        Arrays.fill(cle, (byte) 0);
        // Données authentifiées : le fichier ne vaut que pour ce scrutateur et cette clé publique.
        aes.updateAAD(("cerelios-cle/" + identifiant + "/").getBytes(StandardCharsets.UTF_8));
        aes.updateAAD(publique.toByteArray());
        return aes;
    }

    private static void restreindre(Path chemin, String droits) throws IOException {
        try {
            Files.setPosixFilePermissions(chemin, PosixFilePermissions.fromString(droits));
        } catch (UnsupportedOperationException e) {
            // Windows : le dossier personnel de l'utilisateur est déjà privé.
        }
    }
}
