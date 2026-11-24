package fr.cerelios.urne;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Inscription des salariés par l'administrateur : l'urne crée le compte, tire un mot de
 * passe au hasard, l'envoie par mail au salarié et n'en garde que l'empreinte. Ni l'administrateur
 * ni aucun fichier ne le connaissent.
 */
public class Inscriptions {

    /** Issue d'un envoi de mot de passe ; {@code erreur} n'est renseignée que si le mail n'est pas parti. */
    public record Envoi(boolean envoye, String erreur) {
    }

    private static final Logger JOURNAL = Logger.getLogger(Inscriptions.class.getName());
    private static final Pattern IDENTIFIANT = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern ADRESSE = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final String SUJET = "Cerelios : votre mot de passe";

    private final Authentification authentification;
    private final Messagerie messagerie;
    private final Predicate<String> scrutateurOccupe;

    /** Sans scrutateur à protéger : tout compte peut recevoir un nouveau mot de passe. */
    public Inscriptions(Authentification authentification, Messagerie messagerie) {
        this(authentification, messagerie, scrutateur -> false);
    }

    /**
     * {@code scrutateurOccupe} dit si un scrutateur a encore besoin de sa clé secrète : elle est
     * gardée sur son poste chiffrée avec son mot de passe, et un nouveau mot de passe la rendrait
     * illisible.
     */
    public Inscriptions(Authentification authentification, Messagerie messagerie,
            Predicate<String> scrutateurOccupe) {
        this.authentification = Objects.requireNonNull(authentification, "authentification");
        this.messagerie = Objects.requireNonNull(messagerie, "messagerie");
        this.scrutateurOccupe = Objects.requireNonNull(scrutateurOccupe, "scrutateurOccupe");
    }

    /**
     * Inscrit {@code identifiant}, joignable à {@code adresse}, avec ses rôles, et lui envoie son mot
     * de passe. Si le mail ne part pas, le compte existe mais n'a pas de mot de passe valide.
     *
     * @throws IllegalArgumentException si l'identifiant ou l'adresse sont invalides, si l'identifiant
     *     est déjà inscrit, ou si les rôles ne conviennent pas
     */
    public Envoi inscrire(String identifiant, String adresse, Set<Role> roles) {
        Objects.requireNonNull(identifiant, "identifiant");
        Objects.requireNonNull(adresse, "adresse");
        if (!IDENTIFIANT.matcher(identifiant).matches()) {
            throw new IllegalArgumentException(
                    "Identifiant invalide : lettres, chiffres, point, tiret et souligné, 64 caractères au plus");
        }
        if (!ADRESSE.matcher(adresse).matches()) {
            throw new IllegalArgumentException("Adresse mail invalide");
        }
        authentification.creerCompte(identifiant, adresse, roles);
        JOURNAL.info("Compte inscrit : " + identifiant + " " + roles);
        return envoyerUnMotDePasse(identifiant, adresse);
    }

    /**
     * Envoie un nouveau mot de passe au salarié {@code identifiant}, qui a perdu le sien. L'ancien
     * cesse aussitôt de fonctionner, même si le mail ne part pas.
     *
     * @throws IllegalArgumentException si le compte n'existe pas
     * @throws IllegalStateException si c'est un scrutateur qui a encore besoin de sa clé secrète :
     *     elle est chiffrée avec l'ancien mot de passe
     */
    public Envoi nouveauMotDePasse(String identifiant) {
        Authentification.CompteInscrit compte = authentification.compte(identifiant)
                .orElseThrow(() -> new IllegalArgumentException("Compte inconnu : " + identifiant));
        if (compte.roles().contains(Role.SCRUTATEUR) && scrutateurOccupe.test(identifiant)) {
            throw new IllegalStateException("Le scrutateur " + identifiant + " a une clé en attente ou un"
                    + " référendum à dépouiller : sa clé secrète est chiffrée avec son mot de passe actuel."
                    + " Réessayez une fois le dépouillement fait.");
        }
        if (compte.adresse().isEmpty()) {
            throw new IllegalArgumentException("Le compte " + identifiant + " n'a pas d'adresse mail");
        }
        authentification.retirerMotDePasse(identifiant);
        JOURNAL.info("Nouveau mot de passe demandé pour le compte " + identifiant);
        return envoyerUnMotDePasse(identifiant, compte.adresse());
    }

    /**
     * Au premier lancement, sans aucun compte, crée l'administrateur {@code identifiant} et envoie
     * son mot de passe à {@code adresse}. Si ce compte existe sans mot de passe valide, parce que le
     * mail n'était pas parti, un nouveau lui est envoyé. Sinon, ne fait rien.
     *
     * @return l'envoi, vide s'il n'y avait rien à faire
     */
    public Optional<Envoi> initialiserAdministrateur(String identifiant, String adresse) {
        if (authentification.aucunCompte()) {
            return Optional.of(inscrire(identifiant, adresse, Set.of(Role.ADMINISTRATEUR)));
        }
        return authentification.compte(identifiant)
                .filter(c -> !c.motDePasseValide() && c.roles().contains(Role.ADMINISTRATEUR))
                .map(c -> envoyerUnMotDePasse(identifiant, c.adresse()));
    }

    /**
     * Tire un mot de passe, l'enregistre puis l'envoie. Il est enregistré avant l'envoi, pour que le
     * salarié puisse s'en servir dès réception ; si l'envoi échoue, il est retiré.
     */
    Envoi envoyerUnMotDePasse(String identifiant, String adresse) {
        String motDePasse = MotsDePasse.tirer();
        authentification.changerMotDePasse(identifiant, motDePasse);
        try {
            messagerie.envoyer(adresse, SUJET, corps(identifiant, motDePasse));
            JOURNAL.info("Mot de passe envoyé par mail au compte " + identifiant);
            return new Envoi(true, "");
        } catch (IOException | RuntimeException e) {
            authentification.retirerMotDePasse(identifiant);
            JOURNAL.warning("Mail non envoyé au compte " + identifiant + " : " + e.getMessage());
            return new Envoi(false, "le mail n'a pas pu être envoyé (" + e.getMessage()
                    + ") ; le compte n'a pas de mot de passe valide");
        }
    }

    private static String corps(String identifiant, String motDePasse) {
        return """
                Bonjour,

                Un compte Cerelios vient d'être ouvert à votre nom.

                Identifiant : %s
                Mot de passe : %s

                Ce mot de passe a été tiré au hasard par l'urne : personne d'autre que vous ne le
                connaît, pas même l'administrateur. Enregistrez-le dans votre gestionnaire de mots de
                passe, puis supprimez ce mail.

                Si vous pensez qu'il a été lu par quelqu'un d'autre, demandez-en un nouveau à
                l'administrateur : l'ancien cessera aussitôt de fonctionner.
                """.formatted(identifiant, motDePasse);
    }
}
