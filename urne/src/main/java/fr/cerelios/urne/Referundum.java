package fr.cerelios.urne;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Groupe;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.TestOnly;

/**
 * Urne d'un référendum : recueille les bulletins chiffrés jusqu'à la date de fin, puis se clôt
 * d'elle-même. Aucune fonction ne permet de l'arrêter plus tôt (dossier d'analyse, §4.7).
 *
 * <p>Chaque électeur ne vote qu'une fois : la liste d'émargement, tenue à part des bulletins,
 * refuse un second dépôt.
 *
 * <p>À la clôture, la liste définitive des bulletins, mélangée, et leur agrégat sont publiés, et les
 * le scrutateur est sollicité pour déchiffrer l'agrégat. Avant, l'agrégat n'existe pas : rien ne
 * peut être déchiffré (attaque A9).
 */
public class Referundum {

    /**
     * Prévenu une seule fois, à la clôture, que l'agrégat est à déchiffrer. Chaque référendum a sa
     * propre clé : son identifiant dit au scrutateur quelle clé secrète utiliser.
     */
    public interface Scrutateurs {
        void depouiller(String idReferendum, Chiffre agregat);
    }

    /**
     * Question posée aux électeurs. Elle a exactement deux réponses, codées 0 et 1 selon leur place
     * dans la liste, et pas de vote blanc.
     */
    public record Question(String intitule, List<String> reponses) {

        public Question {
            Objects.requireNonNull(intitule, "intitule");
            reponses = List.copyOf(Objects.requireNonNull(reponses, "reponses"));
            if (intitule.isBlank()) {
                throw new IllegalArgumentException("La question est vide");
            }
            if (reponses.size() != 2
                    || reponses.stream().anyMatch(String::isBlank)
                    || reponses.get(0).equals(reponses.get(1))) {
                throw new IllegalArgumentException("Il faut exactement deux réponses, différentes et non vides");
            }
        }
    }

    /** Résultat publié : le nombre de bulletins et les voix de chaque réponse, selon sa place. */
    public record Resultat(int nombreBulletins, int voixReponse0, int voixReponse1) {

        /**
         * Place de la réponse ayant la majorité absolue, vide en cas d'égalité. Avec deux réponses et
         * sans vote blanc, avoir plus de voix que l'autre réponse, c'est avoir plus de la moitié.
         */
        public Optional<Integer> majorite() {
            if (voixReponse0 == voixReponse1) {
                return Optional.empty();
            }
            return Optional.of(voixReponse1 > voixReponse0 ? 1 : 0);
        }
    }

    private static final Logger JOURNAL = Logger.getLogger(Referundum.class.getName());
    private static final SecureRandom ALEA = new SecureRandom();

    // Un seul fil, partagé par tous les référendums, qui les clôt à leur date de fin.
    private static final ScheduledExecutorService MINUTERIE =
            Executors.newSingleThreadScheduledExecutor(
                    tache -> {
                        Thread fil = new Thread(tache, "clôture des référendums");
                        fil.setDaemon(true);
                        return fil;
                    });

    private final String id = UUID.randomUUID().toString();
    private final Groupe groupe;
    private final Question question;
    private final BigInteger cle;
    private final Instant dateFin;
    private final Clock horloge;
    private final Scrutateurs scrutateurs;

    private final List<Chiffre> bulletins = new ArrayList<>();
    // Qui a voté, jamais pour quoi. Un ensemble sans ordre, séparé des bulletins : on ne peut pas
    // rapprocher un électeur de son bulletin.
    private final Set<String> emargement = new HashSet<>();
    // Empreintes des bulletins reçus : un même chiffré déposé deux fois donnerait deux fois le même
    // reçu, et un électeur pourrait recopier le bulletin d'un autre.
    private final Set<String> recus = new HashSet<>();
    private boolean clos;
    // Calculé à la clôture seulement ; reste nul si aucun bulletin n'a été reçu.
    private Chiffre agregat;
    // Nul tant que le résultat n'est pas publié.
    private Resultat resultat;

    /**
     * Ouvre le référendum jusqu'à {@code dateFin}, où il sera clos automatiquement. Les bulletins
     * sont chiffrés avec {@code cle}.
     *
     * @throws IllegalArgumentException si {@code dateFin} est déjà passée ou si {@code cle} n'est pas
     *     une clé valide
     */
    public Referundum(
            Groupe groupe, Question question, BigInteger cle, Instant dateFin, Scrutateurs scrutateurs) {
        this(groupe, question, cle, dateFin, scrutateurs, Clock.systemUTC());
        programmerCloture();
    }

    @TestOnly
    Referundum(
            Groupe groupe,
            Question question,
            BigInteger cle,
            Instant dateFin,
            Scrutateurs scrutateurs,
            Clock horloge) {
        this.groupe = Objects.requireNonNull(groupe, "groupe");
        this.question = Objects.requireNonNull(question, "question");
        this.cle = Objects.requireNonNull(cle, "cle");
        this.dateFin = Objects.requireNonNull(dateFin, "dateFin");
        this.scrutateurs = Objects.requireNonNull(scrutateurs, "scrutateurs");
        this.horloge = Objects.requireNonNull(horloge, "horloge");
        Elgamal.verifieCle(groupe, cle);
        if (!dateFin.isAfter(horloge.instant())) {
            throw new IllegalArgumentException("La date de fin est déjà passée");
        }
    }

    public String id() {
        return id;
    }

    public Question question() {
        return question;
    }

    public BigInteger cle() {
        return cle;
    }

    /** Date de fin : le vote est ouvert jusqu'à elle, le résultat n'existe qu'après. */
    public Instant dateFin() {
        return dateFin;
    }

    /** Empreinte SHA-256 de la clé, affichée pour que chacun vérifie qu'il chiffre avec la bonne. */
    public String empreinteCle() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cle.toByteArray()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible dans ce JDK", e);
        }
    }

    /** Programme la clôture à la date de fin, selon l'horloge du référendum. */
    void programmerCloture() {
        // Une milliseconde de plus : la clôture a lieu strictement après la date de fin.
        long delai = Math.max(0, Duration.between(horloge.instant(), dateFin).toMillis() + 1);
        MINUTERIE.schedule(this::cloturerALaDateDeFin, delai, TimeUnit.MILLISECONDS);
    }

    private void cloturerALaDateDeFin() {
        try {
            if (!verifFini()) {
                // L'horloge a été reculée depuis la programmation : on attend le temps restant.
                programmerCloture();
            }
        } catch (RuntimeException e) {
            // Sans quoi la minuterie l'avalerait sans rien dire.
            JOURNAL.log(Level.SEVERE, "Échec du dépouillement à la clôture du référendum " + id, e);
        }
    }

    /**
     * Vrai une fois la date de fin passée ; clôt le référendum si ce n'est pas encore fait.
     *
     * @throws RuntimeException ce que lèvent les scrutateurs, si cet appel les a sollicités : le
     *     référendum reste clos
     */
    public boolean verifFini() {
        Chiffre aDepouiller;
        synchronized (this) {
            if (clos || !finAtteinte()) {
                return clos;
            }
            aDepouiller = cloturer();
        }
        // Hors du verrou : des scrutateurs lents ne bloquent ni l'urne ni la minuterie.
        if (aDepouiller != null) {
            scrutateurs.depouiller(id, aDepouiller);
        }
        return true;
    }

    /** Vrai si {@code identifiant} a déjà déposé un bulletin dans ce référendum. */
    public synchronized boolean aEmarge(String identifiant) {
        return emargement.contains(identifiant);
    }

    /**
     * Dépose le bulletin chiffré de l'électeur {@code identifiant}, l'émarge et renvoie son reçu :
     * l'empreinte du bulletin, qui ne révèle pas le vote. Sans reçu, le bulletin n'a pas été
     * enregistré. Le bulletin et l'émargement sont enregistrés ensemble ou pas du tout : après un
     * dépôt refusé ou interrompu, l'électeur peut recommencer. Un vote enregistré est définitif.
     *
     * @throws IllegalStateException si le référendum est clos : le bulletin n'est pas enregistré
     * @throws DejaEmargeException si l'électeur a déjà voté : seul son premier bulletin compte
     * @throws IllegalArgumentException si le bulletin est hors du sous-groupe d'ordre q, ou si ce
     *     même chiffré est déjà dans l'urne
     */
    public synchronized String deposer(String identifiant, Chiffre bulletin) {
        Objects.requireNonNull(identifiant, "identifiant");
        // Refusé dès la date de fin, même si la clôture n'a pas encore eu lieu.
        if (clos || finAtteinte()) {
            throw new IllegalStateException("Référendum clos : bulletin refusé");
        }
        if (emargement.contains(identifiant)) {
            throw new DejaEmargeException(identifiant);
        }
        // Vérifié dès le dépôt, pour qu'un bulletin invalide ne fasse pas échouer l'agrégation.
        if (!groupe.contient(bulletin.u()) || !groupe.contient(bulletin.v())) {
            throw new IllegalArgumentException("Bulletin hors du sous-groupe d'ordre q");
        }
        // Calculé avant l'enregistrement : pas de bulletin enregistré sans reçu.
        String recu = bulletin.empreinte();
        if (recus.contains(recu)) {
            throw new IllegalArgumentException("Bulletin déjà présent dans l'urne");
        }
        bulletins.add(bulletin);
        emargement.add(identifiant);
        recus.add(recu);
        return recu;
    }

    /**
     * Liste définitive des bulletins chiffrés, publiée à la clôture dans un ordre aléatoire, sans
     * lien avec l'ordre de dépôt.
     *
     * @throws IllegalStateException tant que le référendum n'est pas clos
     */
    public List<Chiffre> bulletins() {
        exigerClos();
        synchronized (this) {
            return List.copyOf(bulletins);
        }
    }

    /**
     * Agrégat des bulletins, publié à la clôture ; vide si aucun bulletin n'a été reçu.
     *
     * @throws IllegalStateException tant que le référendum n'est pas clos
     */
    public Optional<Chiffre> agregat() {
        exigerClos();
        synchronized (this) {
            return Optional.ofNullable(agregat);
        }
    }

    /**
     * Publie le résultat : {@code voixReponse1} voix pour la réponse 1, les autres bulletins allant à
     * la réponse 0. Le nombre vient du scrutateur, qui a déchiffré l'agrégat ; l'urne ne peut que
     * vérifier qu'il ne dépasse pas le nombre de bulletins.
     *
     * @throws IllegalStateException si le référendum n'est pas clos ou si le résultat est déjà publié
     * @throws IllegalArgumentException si {@code voixReponse1} sort de [0, nombre de bulletins]
     */
    public void publierResultat(int voixReponse1) {
        exigerClos();
        synchronized (this) {
            if (resultat != null) {
                throw new IllegalStateException("Résultat déjà publié");
            }
            int total = bulletins.size();
            if (voixReponse1 < 0 || voixReponse1 > total) {
                throw new IllegalArgumentException(
                        "Résultat impossible : " + voixReponse1 + " voix pour " + total + " bulletin(s)");
            }
            resultat = new Resultat(total, total - voixReponse1, voixReponse1);
        }
    }

    /** Nombre de bulletins reçus. */
    public synchronized int nombreBulletins() {
        return bulletins.size();
    }

    /** Résultat publié, vide tant qu'il ne l'est pas. */
    public Optional<Resultat> resultat() {
        verifFini();
        synchronized (this) {
            return Optional.ofNullable(resultat);
        }
    }

    private void exigerClos() {
        if (!verifFini()) {
            throw new IllegalStateException("Référendum en cours : rien n'est publié avant sa date de fin");
        }
    }

    private boolean finAtteinte() {
        return Instant.now(horloge).isAfter(dateFin);
    }

    /** Clôt le référendum ; renvoie l'agrégat à faire dépouiller, nul s'il n'y en a pas. */
    private Chiffre cloturer() {
        clos = true;
        // Dans l'ordre d'arrivée, un bulletin se rapprocherait de l'heure de connexion de son électeur.
        // Un aléa cryptographique, pour que l'ordre de dépôt ne puisse pas être reconstitué.
        Collections.shuffle(bulletins, ALEA);
        if (bulletins.isEmpty()) {
            // Rien à déchiffrer : les scrutateurs ne sont pas sollicités et le résultat est connu.
            resultat = new Resultat(0, 0, 0);
            return null;
        }
        Chiffre somme = bulletins.get(0);
        for (Chiffre bulletin : bulletins.subList(1, bulletins.size())) {
            somme = Elgamal.agrege(groupe, somme, bulletin);
        }
        agregat = somme;
        return agregat;
    }
}
