package fr.cerelios.urne;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.protocole.ServeurSocket;
import fr.cerelios.protocole.messages.DemandeAgregat;
import fr.cerelios.protocole.messages.DemandeClesPubliees;
import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.DemandeDechiffrement;
import fr.cerelios.protocole.messages.CompteInscrit;
import fr.cerelios.protocole.messages.DemandeDepot;
import fr.cerelios.protocole.messages.DemandeInscription;
import fr.cerelios.protocole.messages.DemandeListeComptes;
import fr.cerelios.protocole.messages.DemandeLancement;
import fr.cerelios.protocole.messages.DemandeListeReferendums;
import fr.cerelios.protocole.messages.DemandeNouveauMotDePasse;
import fr.cerelios.protocole.messages.DemandePublicationCle;
import fr.cerelios.protocole.messages.DemandeResultat;
import fr.cerelios.protocole.messages.EtatResultat;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReferendumOuvert;
import fr.cerelios.protocole.messages.ReponseAgregat;
import fr.cerelios.protocole.messages.ReponseClesPubliees;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.ReponseDechiffrement;
import fr.cerelios.protocole.messages.ReponseDepot;
import fr.cerelios.protocole.messages.ReponseInscription;
import fr.cerelios.protocole.messages.ReponseListeComptes;
import fr.cerelios.protocole.messages.ReponseLancement;
import fr.cerelios.protocole.messages.ReponseListeReferendums;
import fr.cerelios.protocole.messages.ReponseNouveauMotDePasse;
import fr.cerelios.protocole.messages.ReponsePublicationCle;
import fr.cerelios.protocole.messages.ReponseResultat;
import fr.cerelios.protocole.messages.RoleCompte;
import fr.cerelios.urne.Referundum.Question;
import fr.cerelios.urne.Referundum.Resultat;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Serveur de l'urne : connexion, publication de clé, lancement, liste des
 * référendums, dépôt, dépouillement par le scrutateur, résultat et inscription
 * des salariés.
 */
public class ServeurUrne extends ServeurSocket {

    // Même refus pour un mauvais mot de passe et un mauvais rôle : il ne dit rien
    // du compte à un attaquant.
    private static final String COMPTE_NON_AUTORISE = "Compte non autorisé";
    private static final String REFERENDUM_INCONNU = "Référendum inconnu";
    private static final String AUCUNE_MAJORITE =
            "Aucune réponse n'a la majorité absolue : un nouveau référendum doit être lancé.";

    private final Authentification authentification;
    private final Organisateur organisateur;
    // Nul : l'urne n'a pas de messagerie, et refuse les inscriptions.
    private final Inscriptions inscriptions;

    /** Urne sans messagerie : les inscriptions sont refusées. */
    public ServeurUrne(int port, Authentification authentification, Organisateur organisateur) {
        this(port, authentification, organisateur, null);
    }

    public ServeurUrne(int port, Authentification authentification, Organisateur organisateur,
            Inscriptions inscriptions) {
        super(port);
        this.authentification = Objects.requireNonNull(authentification, "authentification");
        this.organisateur = Objects.requireNonNull(organisateur, "organisateur");
        this.inscriptions = inscriptions;
    }

    @Override
    protected Message traiterMessage(Message requete) {
        Message.Builder reponse = Message.newBuilder();
        switch (requete.getPayloadCase()) {
            case DEMANDE_CONNEXION -> reponse.setReponseConnexion(connecter(requete.getDemandeConnexion()));
            case DEMANDE_PUBLICATION_CLE ->
                reponse.setReponsePublicationCle(publierCle(requete.getDemandePublicationCle()));
            case DEMANDE_LANCEMENT -> reponse.setReponseLancement(lancer(requete.getDemandeLancement()));
            case DEMANDE_CLES_PUBLIEES ->
                reponse.setReponseClesPubliees(clesPubliees(requete.getDemandeClesPubliees()));
            case DEMANDE_LISTE_REFERENDUMS ->
                reponse.setReponseListeReferendums(lister(requete.getDemandeListeReferendums()));
            case DEMANDE_DEPOT -> reponse.setReponseDepot(deposer(requete.getDemandeDepot()));
            case DEMANDE_RESULTAT -> reponse.setReponseResultat(consulter(requete.getDemandeResultat()));
            case DEMANDE_AGREGAT -> reponse.setReponseAgregat(agregat(requete.getDemandeAgregat()));
            case DEMANDE_DECHIFFREMENT ->
                reponse.setReponseDechiffrement(dechiffrer(requete.getDemandeDechiffrement()));
            case DEMANDE_INSCRIPTION -> reponse.setReponseInscription(inscrire(requete.getDemandeInscription()));
            case DEMANDE_LISTE_COMPTES ->
                reponse.setReponseListeComptes(listerComptes(requete.getDemandeListeComptes()));
            case DEMANDE_NOUVEAU_MOT_DE_PASSE ->
                reponse.setReponseNouveauMotDePasse(renouveler(requete.getDemandeNouveauMotDePasse()));
            default -> {
                return null;
            }
        }
        return reponse.build();
    }

    private ReponseConnexion connecter(DemandeConnexion demande) {
        ReponseConnexion.Builder reponse = ReponseConnexion.newBuilder();
        authentification.authentifier(demande.getIdentifiant(), demande.getMotDePasse()).ifPresentOrElse(
                roles -> {
                    reponse.setAcceptee(true);
                    roles.forEach(role -> reponse.addRoles(RoleCompte.valueOf("ROLE_" + role.name())));
                },
                // Pas de fuite : un identifiant inconnu est bloqué de la même façon qu'un compte.
                () -> authentification.blocageRestant(demande.getIdentifiant())
                        .ifPresent(d -> reponse.setBloqueSecondes((d.toMillis() + 999) / 1000)));
        return reponse.build();
    }

    private ReponsePublicationCle publierCle(DemandePublicationCle demande) {
        ReponsePublicationCle.Builder reponse = ReponsePublicationCle.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.SCRUTATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        try {
            organisateur.publierCle(demande.getIdentifiant(), new BigInteger(1, demande.getClePublique().toByteArray()));
            return reponse.setAcceptee(true).build();
        } catch (IllegalArgumentException e) {
            return reponse.setErreur(e.getMessage()).build();
        }
    }

    private ReponseClesPubliees clesPubliees(DemandeClesPubliees demande) {
        ReponseClesPubliees.Builder reponse = ReponseClesPubliees.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.ADMINISTRATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        return reponse.addAllScrutateurs(organisateur.scrutateursPrets()).build();
    }

    private ReponseLancement lancer(DemandeLancement demande) {
        ReponseLancement.Builder reponse = ReponseLancement.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.ADMINISTRATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        try {
            Referundum referundum = organisateur.lancer(
                    new Question(demande.getQuestion(), demande.getReponsesList()),
                    Instant.ofEpochSecond(demande.getDateFin()),
                    demande.getScrutateur());
            return reponse.setAccepte(true)
                    .setIdReferendum(referundum.id())
                    .setEmpreinteCle(referundum.empreinteCle())
                    .build();
        } catch (IllegalArgumentException e) {
            return reponse.setErreur(e.getMessage()).build();
        }
    }

    /**
     * Référendums ouverts, pour voter, puis les référendums clos qui concernent le demandeur :
     * l'électeur les voit tous, pour savoir si le résultat est publié ou si le dépouillement est en
     * cours, le scrutateur ceux qu'il doit dépouiller.
     */
    private ReponseListeReferendums lister(DemandeListeReferendums demande) {
        ReponseListeReferendums.Builder reponse = ReponseListeReferendums.newBuilder();
        Optional<Set<Role>> roles = authentification.authentifier(demande.getIdentifiant(), demande.getMotDePasse())
                .filter(r -> r.contains(Role.ELECTEUR) || r.contains(Role.SCRUTATEUR));
        if (roles.isEmpty()) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        boolean electeur = roles.get().contains(Role.ELECTEUR);
        boolean scrutateur = roles.get().contains(Role.SCRUTATEUR);
        for (Referundum r : organisateur.tous()) {
            boolean clos = r.verifFini();
            // Critère 1 d'US-07 : un référendum ouvert n'est proposé que si l'on n'y a pas encore voté.
            boolean visible = !clos && !r.aEmarge(demande.getIdentifiant())
                    || clos && electeur
                    || clos && scrutateur && organisateur.scrutateur(r.id()).filter(demande.getIdentifiant()::equals).isPresent();
            if (visible) {
                reponse.addReferendums(ReferendumOuvert.newBuilder()
                        .setId(r.id())
                        .setQuestion(r.question().intitule())
                        .addAllReponses(r.question().reponses())
                        .setCle(ByteString.copyFrom(r.cle().toByteArray()))
                        .setClos(clos)
                        .setDateFin(r.dateFin().getEpochSecond())
                        .setResultatPublie(clos && r.resultat().isPresent()));
            }
        }
        return reponse.build();
    }

    private ReponseDepot deposer(DemandeDepot demande) {
        ReponseDepot.Builder reponse = ReponseDepot.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.ELECTEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        Optional<Referundum> referundum = organisateur.referundum(demande.getIdReferendum());
        if (referundum.isEmpty()) {
            return reponse.setErreur(REFERENDUM_INCONNU).build();
        }
        Chiffre bulletin = new Chiffre(
                new BigInteger(1, demande.getU().toByteArray()),
                new BigInteger(1, demande.getV().toByteArray()));
        try {
            String recu = referundum.get().deposer(demande.getIdentifiant(), bulletin);
            return reponse.setAccepte(true).setRecu(recu).build();
        } catch (IllegalStateException | IllegalArgumentException e) {
            // Clos, déjà émargé ou bulletin invalide : l'électeur apprend pourquoi.
            return reponse.setErreur(e.getMessage()).build();
        }
    }

    private ReponseResultat consulter(DemandeResultat demande) {
        ReponseResultat.Builder reponse = ReponseResultat.newBuilder();
        if (!aUnDesRoles(demande.getIdentifiant(), demande.getMotDePasse(), Role.ELECTEUR, Role.SCRUTATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        Optional<Referundum> referundum = organisateur.referundum(demande.getIdReferendum());
        if (referundum.isEmpty()) {
            return reponse.setErreur(REFERENDUM_INCONNU).build();
        }
        reponse.setDateFin(referundum.get().dateFin().getEpochSecond());
        // Rien d'autre tant que le résultat n'est pas publié : aucune information partielle.
        if (!referundum.get().verifFini()) {
            return reponse.setEtat(EtatResultat.ETAT_VOTE_EN_COURS)
                    .setErreur("Référendum en cours : le résultat sera disponible après sa date de fin")
                    .build();
        }
        Optional<Resultat> publie = referundum.get().resultat();
        if (publie.isEmpty()) {
            return reponse.setEtat(EtatResultat.ETAT_DEPOUILLEMENT_EN_COURS)
                    .setErreur("Dépouillement en cours : le résultat sera publié dès que le scrutateur"
                            + " aura déchiffré l'urne")
                    .build();
        }
        Resultat resultat = publie.get();
        Question question = referundum.get().question();
        reponse.setDisponible(true)
            .setEtat(EtatResultat.ETAT_PUBLIE)
            .setQuestion(question.intitule())
            .addAllReponses(question.reponses())
            .addVoix(resultat.voixReponse0())
            .addVoix(resultat.voixReponse1())
            .setNombreBulletins(resultat.nombreBulletins());
        resultat.majorite().ifPresentOrElse(
            place -> reponse.setReponseMajoritaire(question.reponses().get(place))
                .setMessage("« " + question.reponses().get(place) + " » obtient la majorité absolue."),
            () -> reponse.setMessage(AUCUNE_MAJORITE));
        return reponse.build();
    }

    /**
     * Agrégat publié à la clôture, et où en est son dépouillement. Réservé au scrutateur désigné, qui
     * y trouve la clé publique du référendum.
     */
    private ReponseAgregat agregat(DemandeAgregat demande) {
        ReponseAgregat.Builder reponse = ReponseAgregat.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.SCRUTATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        Optional<Referundum> referundum = organisateur.referundum(demande.getIdReferendum());
        boolean designe = organisateur.scrutateur(demande.getIdReferendum())
                .filter(demande.getIdentifiant()::equals)
                .isPresent();
        // Même réponse pour un référendum inconnu et un référendum d'un autre scrutateur.
        if (referundum.isEmpty() || !designe) {
            return reponse.setErreur(REFERENDUM_INCONNU).build();
        }
        reponse.setClePublique(ByteString.copyFrom(referundum.get().cle().toByteArray()));
        if (!referundum.get().verifFini()) {
            return reponse.setErreur("Référendum en cours : l'agrégat sera publié à sa clôture").build();
        }
        referundum.get().agregat().ifPresent(a -> reponse
                .setU(ByteString.copyFrom(a.u().toByteArray()))
                .setV(ByteString.copyFrom(a.v().toByteArray())));
        return reponse.setDisponible(true)
                .setNombreBulletins(referundum.get().nombreBulletins())
                .setResultatPublie(referundum.get().resultat().isPresent())
                .build();
    }

    private ReponseDechiffrement dechiffrer(DemandeDechiffrement demande) {
        ReponseDechiffrement.Builder reponse = ReponseDechiffrement.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.SCRUTATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        try {
            organisateur.publierResultat(
                    demande.getIdReferendum(), demande.getIdentifiant(), demande.getVoixReponse1());
            return reponse.setAccepte(true).setResultatPublie(true).build();
        } catch (IllegalArgumentException | IllegalStateException e) {
            return reponse.setErreur(e.getMessage()).build();
        }
    }

    /** Inscription d'un salarié par un administrateur ; l'urne lui envoie son mot de passe. */
    private ReponseInscription inscrire(DemandeInscription demande) {
        ReponseInscription.Builder reponse = ReponseInscription.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.ADMINISTRATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        if (inscriptions == null) {
            return reponse.setErreur("Inscriptions impossibles : l'urne n'a pas de serveur de mail").build();
        }
        try {
            Set<Role> roles = EnumSet.noneOf(Role.class);
            for (RoleCompte role : demande.getRolesList()) {
                roles.add(role(role));
            }
            Inscriptions.Envoi envoi = inscriptions.inscrire(demande.getCompte().trim(),
                    demande.getAdresseMail().trim(), roles);
            return reponse.setAcceptee(true)
                    .setMailEnvoye(envoi.envoye())
                    .setAvertissement(envoi.erreur())
                    .build();
        } catch (IllegalArgumentException e) {
            return reponse.setErreur(e.getMessage()).build();
        }
    }

    private ReponseNouveauMotDePasse renouveler(DemandeNouveauMotDePasse demande) {
        ReponseNouveauMotDePasse.Builder reponse = ReponseNouveauMotDePasse.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.ADMINISTRATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        if (inscriptions == null) {
            return reponse.setErreur("Envoi impossible : l'urne n'a pas de serveur de mail").build();
        }
        try {
            Inscriptions.Envoi envoi = inscriptions.nouveauMotDePasse(demande.getCompte());
            return reponse.setEnvoye(envoi.envoye()).setErreur(envoi.erreur()).build();
        } catch (IllegalArgumentException | IllegalStateException e) {
            return reponse.setErreur(e.getMessage()).build();
        }
    }

    private ReponseListeComptes listerComptes(DemandeListeComptes demande) {
        ReponseListeComptes.Builder reponse = ReponseListeComptes.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.ADMINISTRATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        for (Authentification.CompteInscrit compte : authentification.comptes()) {
            CompteInscrit.Builder ligne = CompteInscrit.newBuilder()
                    .setIdentifiant(compte.identifiant())
                    .setAdresseMail(compte.adresse())
                    .setMotDePasseValide(compte.motDePasseValide());
            compte.roles().stream().sorted().forEach(r -> ligne.addRoles(RoleCompte.valueOf("ROLE_" + r.name())));
            reponse.addComptes(ligne);
        }
        return reponse.build();
    }

    private static Role role(RoleCompte role) {
        return switch (role) {
            case ROLE_ELECTEUR -> Role.ELECTEUR;
            case ROLE_SCRUTATEUR -> Role.SCRUTATEUR;
            case ROLE_ADMINISTRATEUR -> Role.ADMINISTRATEUR;
            default -> throw new IllegalArgumentException("Rôle inconnu");
        };
    }

    private boolean aLeRole(String identifiant, String motDePasse, Role role) {
        return authentification.authentifier(identifiant, motDePasse)
                .filter(roles -> roles.contains(role))
                .isPresent();
    }

    private boolean aUnDesRoles(String identifiant, String motDePasse, Role... roles) {
        return authentification.authentifier(identifiant, motDePasse)
                .filter(possedes -> Arrays.stream(roles).anyMatch(possedes::contains))
                .isPresent();
    }

}
