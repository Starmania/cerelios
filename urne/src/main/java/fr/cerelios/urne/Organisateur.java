package fr.cerelios.urne;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.TestOnly;

/**
 * Lance les référendums à partir des clés publiées par les scrutateurs. Chaque référendum a un seul
 * scrutateur, dont la clé publique devient la clé du référendum. Une clé ne sert qu'à un
 * référendum : chacun a ainsi la sienne.
 */
public class Organisateur {

    private final Groupe groupe;
    private final Referundum.Scrutateurs scrutateurs;
    private final Clock horloge;

    // Clé publique de chaque scrutateur, en attente du prochain référendum qui le désigne.
    private final Map<String, BigInteger> cles = new HashMap<>();
    private final Map<String, Referundum> referendums = new HashMap<>();
    // Scrutateur désigné de chaque référendum, par identifiant de référendum.
    private final Map<String, String> designes = new HashMap<>();

    public Organisateur(Groupe groupe, Referundum.Scrutateurs scrutateurs) {
        this(groupe, scrutateurs, Clock.systemUTC());
    }

    @TestOnly
    Organisateur(Groupe groupe, Referundum.Scrutateurs scrutateurs, Clock horloge) {
        this.groupe = Objects.requireNonNull(groupe, "groupe");
        this.scrutateurs = Objects.requireNonNull(scrutateurs, "scrutateurs");
        this.horloge = Objects.requireNonNull(horloge, "horloge");
    }

    /**
     * Enregistre la clé publique de {@code scrutateur}, qui remplace celle qu'il avait déjà publiée.
     *
     * @throws IllegalArgumentException si {@code cle} n'est pas une clé valide
     */
    public synchronized void publierCle(String scrutateur, BigInteger cle) {
        Objects.requireNonNull(scrutateur, "scrutateur");
        Elgamal.verifieCle(groupe, Objects.requireNonNull(cle, "cle"));
        cles.put(scrutateur, cle);
    }

    /** Scrutateurs qui ont publié une clé encore inutilisée, par ordre alphabétique. */
    public synchronized List<String> scrutateursPrets() {
        return cles.keySet().stream().sorted().toList();
    }

    /** Vrai si {@code scrutateur} a publié une clé qui n'a pas encore servi. */
    public synchronized boolean aUneClePubliee(String scrutateur) {
        return cles.containsKey(scrutateur);
    }

    /**
     * Lance un référendum ouvert jusqu'à {@code dateFin}, chiffré avec la clé publiée par {@code
     * scrutateur}. Un lancement refusé ne consomme pas la clé : la saisie peut être corrigée.
     *
     * @throws IllegalArgumentException si {@code scrutateur} est vide ou n'a pas publié de clé, ou si
     *     {@code dateFin} est déjà passée
     */
    public synchronized Referundum lancer(Question question, Instant dateFin, String scrutateur) {
        Objects.requireNonNull(scrutateur, "scrutateur");
        if (scrutateur.isBlank()) {
            throw new IllegalArgumentException("Il faut un scrutateur");
        }
        BigInteger cle = cles.get(scrutateur);
        if (cle == null) {
            throw new IllegalArgumentException("Clé non publiée par : " + scrutateur);
        }
        Referundum referundum = new Referundum(groupe, question, cle, dateFin, scrutateurs, horloge);
        referundum.programmerCloture();
        referendums.put(referundum.id(), referundum);
        designes.put(referundum.id(), scrutateur);
        cles.remove(scrutateur);
        return referundum;
    }

    /**
     * Vrai si {@code scrutateur} aura encore besoin de sa clé secrète : il a publié une clé qui n'a
     * pas servi, ou il est le scrutateur d'un référendum dont le résultat n'est pas publié.
     */
    public boolean aBesoinDeSaCle(String scrutateur) {
        List<Referundum> siens;
        synchronized (this) {
            if (cles.containsKey(scrutateur)) {
                return true;
            }
            siens = designes.entrySet().stream()
                    .filter(e -> e.getValue().equals(scrutateur))
                    .map(e -> referendums.get(e.getKey()))
                    .toList();
        }
        // Hors du verrou : resultat() peut clore le référendum et solliciter le scrutateur.
        return siens.stream().anyMatch(r -> r.resultat().isEmpty());
    }

    /** Référendum lancé sous l'identifiant {@code id}, s'il existe. */
    public synchronized Optional<Referundum> referundum(String id) {
        return Optional.ofNullable(referendums.get(id));
    }

    /** Référendums encore ouverts. */
    public List<Referundum> ouverts() {
        List<Referundum> tous;
        synchronized (this) {
            tous = List.copyOf(referendums.values());
        }
        return tous.stream().filter(r -> !r.verifFini()).toList();
    }

    /** Tous les référendums lancés, ouverts ou clos. */
    public synchronized List<Referundum> tous() {
        return List.copyOf(referendums.values());
    }

    /** Scrutateur désigné pour le référendum {@code id}, vide s'il n'existe pas. */
    public synchronized Optional<String> scrutateur(String id) {
        return Optional.ofNullable(designes.get(id));
    }

    /**
     * Publie le résultat du référendum {@code id} que renvoie son scrutateur : le nombre de voix de
     * la réponse 1, qu'il a trouvé en déchiffrant l'agrégat. L'urne ne peut pas vérifier ce nombre :
     * elle le croit (attaque A5).
     *
     * @throws IllegalArgumentException si le référendum est inconnu, si {@code scrutateur} n'est pas
     *     son scrutateur, ou si le nombre sort de [0, nombre de bulletins]
     * @throws IllegalStateException si le référendum n'est pas clos, s'il n'a reçu aucun bulletin ou
     *     si son résultat est déjà publié
     */
    public void publierResultat(String id, String scrutateur, int voixReponse1) {
        Objects.requireNonNull(scrutateur, "scrutateur");
        Referundum referundum;
        String designe;
        synchronized (this) {
            referundum = referendums.get(id);
            designe = designes.get(id);
        }
        if (referundum == null) {
            throw new IllegalArgumentException("Référendum inconnu");
        }
        if (!scrutateur.equals(designe)) {
            throw new IllegalArgumentException("Ce compte n'est pas le scrutateur de ce référendum");
        }
        // Hors du verrou : la clôture peut solliciter le scrutateur.
        if (!referundum.verifFini()) {
            throw new IllegalStateException("Référendum en cours : l'agrégat n'est publié qu'à sa clôture");
        }
        if (referundum.agregat().isEmpty()) {
            throw new IllegalStateException("Aucun bulletin : il n'y a rien à déchiffrer");
        }
        referundum.publierResultat(voixReponse1);
    }
}
