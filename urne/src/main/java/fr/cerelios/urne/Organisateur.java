package fr.cerelios.urne;

import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import fr.cerelios.protocole.Contextes;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
        BigInteger cle = Elgamal.combineCles(groupe, designes.stream().map(parts::get).toList());
        Referundum referundum = new Referundum(groupe, question, cle, dateFin, scrutateurs, horloge);
        referundum.programmerCloture();
        referendums.put(referundum.id(), referundum);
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
}
