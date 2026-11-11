package fr.cerelios.urne;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.crypto.Preuves.PreuveDechiffrement;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import fr.cerelios.protocole.Contextes;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.jetbrains.annotations.TestOnly;

/**
 * Lance les référendums à partir des parts de clé publiées par les scrutateurs.
 * Une part ne sert
 * qu'à un référendum : chacun a ainsi sa propre clé.
 */
public class Organisateur {

    private final Groupe groupe;
    private final Referundum.Scrutateurs scrutateurs;
    private final Clock horloge;

    // Part publique de chaque scrutateur, en attente du prochain référendum qui le
    // désigne.
    private final Map<String, BigInteger> parts = new HashMap<>();
    private final Map<String, Referundum> referendums = new HashMap<>();
    // Parts publiques des scrutateurs désignés de chaque référendum, par identifiant de référendum :
    // de quoi vérifier leurs déchiffrements partiels.
    private final Map<String, Map<String, BigInteger>> partsDesignees = new HashMap<>();
    // Déchiffrements partiels acceptés, par référendum puis par scrutateur.
    private final Map<String, Map<String, BigInteger>> partiels = new HashMap<>();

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
     * Enregistre la part publique de {@code scrutateur}, qui remplace celle qu'il
     * avait déjà publiée. {@code preuve} montre qu'il connaît la clé secrète de cette part : sans
     * elle, il pourrait publier une part calculée à partir de celles des autres scrutateurs et
     * contrôler seul la clé du référendum.
     *
     * @throws IllegalArgumentException si {@code part} n'est pas une clé valide ou si
     *     {@code preuve} ne la prouve pas pour {@code scrutateur}
     */
    public synchronized void publierPart(String scrutateur, BigInteger part, PreuveSchnorr preuve) {
        Objects.requireNonNull(scrutateur, "scrutateur");
        Elgamal.verifieCle(groupe, part);
        if (!Preuves.verifierConnaissance(groupe, part, preuve, Contextes.publicationPart(scrutateur))) {
            throw new IllegalArgumentException("Preuve de connaissance de la clé secrète invalide");
        }
        parts.put(Objects.requireNonNull(scrutateur, "scrutateur"), part);
    }

    /**
     * Lance un référendum ouvert jusqu'à {@code dateFin}, dont la clé est formée
     * des parts de {@code
     * designes}. Un lancement refusé ne consomme aucune part : la saisie peut être
     * corrigée.
     *
     * @throws IllegalArgumentException s'il n'y a aucun scrutateur, si l'un d'eux
     *                                  n'a pas publié sa
     *                                  part, si les parts ne forment pas une clé
     *                                  valide ou si {@code dateFin} est déjà passée
     */
    public synchronized Referundum lancer(Question question, Instant dateFin, Set<String> designes) {
        if (designes.isEmpty()) {
            throw new IllegalArgumentException("Il faut au moins un scrutateur");
        }
        List<String> sansPart = designes.stream().filter(s -> !parts.containsKey(s)).sorted().toList();
        if (!sansPart.isEmpty()) {
            throw new IllegalArgumentException("Clé non publiée par : " + String.join(", ", sansPart));
        }
        Map<String, BigInteger> utilisees = new TreeMap<>();
        designes.forEach(s -> utilisees.put(s, parts.get(s)));
        BigInteger cle = Elgamal.combineCles(groupe, utilisees.values());
        Referundum referundum = new Referundum(groupe, question, cle, dateFin, scrutateurs, horloge);
        referundum.programmerCloture();
        referendums.put(referundum.id(), referundum);
        partsDesignees.put(referundum.id(), Collections.unmodifiableMap(utilisees));
        parts.keySet().removeAll(designes);
        return referundum;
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

    /**
     * Parts publiques des scrutateurs désignés pour le référendum {@code id}, par scrutateur ; vide
     * s'il n'existe pas. Chaque scrutateur y retrouve la part qu'il doit utiliser pour le dépouiller.
     */
    public synchronized Map<String, BigInteger> partsDesignees(String id) {
        return partsDesignees.getOrDefault(id, Map.of());
    }

    /** Scrutateurs dont le déchiffrement partiel du référendum {@code id} a été accepté. */
    public synchronized Set<String> ontDechiffre(String id) {
        return Set.copyOf(partiels.getOrDefault(id, Map.of()).keySet());
    }

    /**
     * Enregistre le déchiffrement partiel de l'agrégat du référendum {@code id} par
     * {@code scrutateur}, après avoir vérifié sa preuve de Chaum-Pedersen avec la part publique qu'il
     * avait publiée pour ce référendum. Dès que tous les scrutateurs désignés ont déchiffré, le
     * résultat est publié.
     *
     * @return vrai si ce déchiffrement a permis de publier le résultat
     * @throws IllegalArgumentException si le référendum est inconnu, si {@code scrutateur} n'en est
     *     pas un scrutateur désigné ou si la preuve est invalide
     * @throws IllegalStateException si le référendum n'est pas clos, s'il n'a reçu aucun bulletin ou
     *     si son résultat est déjà publié
     */
    public boolean deposerPartiel(String id, String scrutateur, BigInteger partiel, PreuveDechiffrement preuve) {
        Objects.requireNonNull(scrutateur, "scrutateur");
        Objects.requireNonNull(partiel, "partiel");
        Objects.requireNonNull(preuve, "preuve");
        Referundum referundum;
        Map<String, BigInteger> designees;
        synchronized (this) {
            referundum = referendums.get(id);
            designees = partsDesignees.getOrDefault(id, Map.of());
        }
        if (referundum == null) {
            throw new IllegalArgumentException("Référendum inconnu");
        }
        BigInteger part = designees.get(scrutateur);
        if (part == null) {
            throw new IllegalArgumentException("Ce compte n'est pas scrutateur de ce référendum");
        }
        // Hors du verrou : la clôture peut solliciter les scrutateurs.
        if (!referundum.verifFini()) {
            throw new IllegalStateException("Référendum en cours : l'agrégat n'est publié qu'à sa clôture");
        }
        Chiffre agregat = referundum.agregat()
                .orElseThrow(() -> new IllegalStateException("Aucun bulletin : il n'y a rien à déchiffrer"));
        if (!Preuves.verifierDechiffrement(groupe, part, agregat, partiel, preuve,
                Contextes.dechiffrement(id, scrutateur))) {
            throw new IllegalArgumentException("Preuve de déchiffrement invalide : déchiffrement partiel refusé");
        }
        synchronized (this) {
            if (referundum.resultat().isPresent()) {
                throw new IllegalStateException("Résultat déjà publié");
            }
            Map<String, BigInteger> recus = partiels.computeIfAbsent(id, cle -> new HashMap<>());
            recus.put(scrutateur, partiel);
            if (!recus.keySet().containsAll(designees.keySet())) {
                return false;
            }
            try {
                referundum.publierResultat(designees.keySet().stream().map(recus::get).toList());
            } catch (DechiffrementImpossibleException e) {
                // Impossible avec des preuves valides, sauf plus de voix que de bulletins.
                throw new IllegalStateException("Dépouillement impossible : " + e.getMessage(), e);
            }
            return true;
        }
    }
}
