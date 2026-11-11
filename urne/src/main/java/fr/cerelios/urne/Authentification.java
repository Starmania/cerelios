package fr.cerelios.urne;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import org.jetbrains.annotations.TestOnly;

/**
 * Comptes des utilisateurs, avec leurs rôles, et vérification de leur mot de
 * passe. Seuls un sel
 * aléatoire et l'empreinte PBKDF2 du mot de passe sont conservés, jamais le mot
 * de passe lui-même.
 *
 * <p>
 * Après {@value #ECHECS_MAX} échecs consécutifs sur un identifiant, celui-ci
 * est bloqué 15
 * minutes : les tentatives suivantes sont refusées sans vérifier le mot de
 * passe (US-02).
 */
public class Authentification {

    // paramètres recommandés par l'OWASP pour PBKDF2-HMAC-SHA256.
    private static final int ITERATIONS = 600_000;
    private static final int OCTETS_SEL = 16;
    private static final int BITS_EMPREINTE = 256;

    private static final int ECHECS_MAX = 3;
    private static final Duration BLOCAGE = Duration.ofMinutes(15);
    // les nouveaux identifiants inconnus ne sont plus suivis (protection
    // mémoire).
    private static final int ECHECS_SUIVIS_MAX_PAR_DEFAUT = 10_000;

    private static final SecureRandom ALEA = new SecureRandom();
    private static final Logger JOURNAL = Logger.getLogger(Authentification.class.getName());
    // compte factice : le même coût PBKDF2 est payé pour un identifiant inconnu,
    // afin que le temps
    // de réponse ne dise pas si le compte existe.
    private static final byte[] SEL_FACTICE = new byte[OCTETS_SEL];
    private static final byte[] EMPREINTE_FACTICE;

    static {
        ALEA.nextBytes(SEL_FACTICE);
        EMPREINTE_FACTICE = empreinte("mot de passe factice", SEL_FACTICE);
    }

    private record Compte(byte[] sel, byte[] empreinte, Set<Role> roles) {
    }

    /**
     * Échecs consécutifs d'un identifiant ; {@code bloqueJusqua} est nul tant qu'il
     * n'est pas bloqué.
     */
    private record Echecs(int nombre, Instant dernier, Instant bloqueJusqua) {
    }

    // Plusieurs clients peuvent se connecter en même temps.
    private final Map<String, Compte> comptes = new ConcurrentHashMap<>();
    // Suivi par identifiant saisi, même inconnu : sinon le blocage dirait quels
    // comptes existent.
    private final Map<String, Echecs> echecs = new ConcurrentHashMap<>();
    private final Clock horloge;
    private final int echecsSuivisMax;

    public Authentification() {
        this(Clock.systemUTC());
    }

    @TestOnly
    Authentification(Clock horloge) {
        this(horloge, ECHECS_SUIVIS_MAX_PAR_DEFAUT);
    }

    /** {@code echecsSuivisMax} réduit permet de tester la table pleine sans 10 000 calculs PBKDF2. */
    @TestOnly
    Authentification(Clock horloge, int echecsSuivisMax) {
        this.horloge = Objects.requireNonNull(horloge, "horloge");
        if (echecsSuivisMax < 1) {
            throw new IllegalArgumentException("echecsSuivisMax doit être positif");
        }
        this.echecsSuivisMax = echecsSuivisMax;
    }

    /**
     * Crée le compte {@code identifiant} avec son mot de passe et ses rôles. Une
     * personne peut en
     * cumuler plusieurs, mais l'administrateur et le scrutateur sont deux personnes
     * distinctes
     * (dossier d'analyse, §6.9).
     */
    public void inscrire(String identifiant, String motDePasse, Set<Role> roles) {
        Objects.requireNonNull(identifiant, "identifiant");
        Objects.requireNonNull(motDePasse, "motDePasse");
        Set<Role> copie = Set.copyOf(Objects.requireNonNull(roles, "roles"));
        if (copie.isEmpty()) {
            throw new IllegalArgumentException("Un compte a au moins un rôle");
        }
        if (copie.contains(Role.ADMINISTRATEUR) && copie.contains(Role.SCRUTATEUR)) {
            throw new IllegalArgumentException("Un administrateur ne peut pas être scrutateur");
        }
        byte[] sel = new byte[OCTETS_SEL];
        ALEA.nextBytes(sel);
        if (comptes.putIfAbsent(identifiant, new Compte(sel, empreinte(motDePasse, sel), copie)) != null) {
            throw new IllegalArgumentException("Identifiant déjà inscrit : " + identifiant);
        }
    }

    /**
     * Rôles du compte {@code identifiant} si le mot de passe est le bon, vide
     * sinon. Chaque échec est
     * journalisé avec l'identifiant, jamais avec le mot de passe. Un identifiant
     * bloqué est refusé
     * sans vérification du mot de passe, même s'il est le bon.
     */
    public Optional<Set<Role>> authentifier(String identifiant, String motDePasse) {
        Objects.requireNonNull(identifiant, "identifiant");
        Objects.requireNonNull(motDePasse, "motDePasse");
        Instant maintenant = horloge.instant();
        // L'identifiant vient du réseau : sans ses caractères de contrôle, il ne peut
        // pas forger de ligne.
        String sur = identifiant.replaceAll("\\p{Cntrl}", "?");

        if (estBloque(identifiant, maintenant)) {
            long minutes = blocageRestant(identifiant).map(d -> (d.toSeconds() + 59) / 60).orElse(0L);
            JOURNAL.warning("Tentative refusée, identifiant bloqué : " + sur
                    + " (encore " + minutes + " min)");
            return Optional.empty();
        }

        Compte compte = comptes.get(identifiant);
        // calcul PBKDF2, même pour un compte inconnu : durée identique dans
        // les deux cas.
        byte[] sel = compte != null ? compte.sel() : SEL_FACTICE;
        byte[] attendue = compte != null ? compte.empreinte() : EMPREINTE_FACTICE;
        boolean empreinteJuste = MessageDigest.isEqual(attendue, empreinte(motDePasse, sel));
        if (compte != null && empreinteJuste) {
            echecs.remove(identifiant);
            return Optional.of(compte.roles());
        }
        boolean bloque = enregistrerEchec(identifiant, maintenant);
        JOURNAL.warning("Échec d'authentification pour l'identifiant " + sur
                + (bloque ? " : identifiant bloqué " + BLOCAGE.toMinutes() + " minutes" : ""));
        return Optional.empty();
    }

    private boolean estBloque(String identifiant, Instant maintenant) {
        Echecs e = echecs.get(identifiant);
        return e != null && e.bloqueJusqua() != null && maintenant.isBefore(e.bloqueJusqua());
    }

    /** Compte un échec ; renvoie vrai si l'identifiant devient bloqué. */
    private boolean enregistrerEchec(String identifiant, Instant maintenant) {
        if (echecs.size() >= echecsSuivisMax && !echecs.containsKey(identifiant)) {
            purger(maintenant);
            if (echecs.size() >= echecsSuivisMax) {
                if (!comptes.containsKey(identifiant)) {
                    JOURNAL.warning("Table des échecs pleine : identifiant inconnu non suivi");
                    return false;
                }
            }
        }
        Echecs apres = echecs.compute(identifiant, (cle, e) -> {
            boolean perime = e == null || !maintenant.isBefore(e.dernier().plus(BLOCAGE));
            int nombre = (perime ? 0 : e.nombre()) + 1;
            return new Echecs(nombre, maintenant, nombre >= ECHECS_MAX ? maintenant.plus(BLOCAGE) : null);
        });
        return apres.bloqueJusqua() != null;
    }

    /** Supprime les entrées dont le délai est écoulé. */
    private void purger(Instant maintenant) {
        echecs.entrySet().removeIf(e -> !maintenant.isBefore(e.getValue().dernier().plus(BLOCAGE)));
    }

    private static byte[] empreinte(String motDePasse, byte[] sel) {
        PBEKeySpec spec = new PBEKeySpec(motDePasse.toCharArray(), sel, ITERATIONS, BITS_EMPREINTE);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec)
                    .getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 indisponible dans ce JDK", e);
        } finally {
            spec.clearPassword();
        }
    }

    /**
     * Durée de blocage restante pour cet identifiant, vide s'il n'est pas bloqué.
     */
    public Optional<Duration> blocageRestant(String identifiant) {
        Echecs e = echecs.get(Objects.requireNonNull(identifiant, "identifiant"));
        Instant maintenant = horloge.instant();
        if (e == null || e.bloqueJusqua() == null || !maintenant.isBefore(e.bloqueJusqua())) {
            return Optional.empty();
        }
        return Optional.of(Duration.between(maintenant, e.bloqueJusqua()));
    }
}
