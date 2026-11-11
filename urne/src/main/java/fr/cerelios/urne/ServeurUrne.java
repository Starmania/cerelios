package fr.cerelios.urne;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import fr.cerelios.protocole.ServeurSocket;
import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.DemandeDepot;
import fr.cerelios.protocole.messages.DemandeLancement;
import fr.cerelios.protocole.messages.DemandeListeReferendums;
import fr.cerelios.protocole.messages.DemandePublicationCle;
import fr.cerelios.protocole.messages.DemandeResultat;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReferendumOuvert;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.ReponseDepot;
import fr.cerelios.protocole.messages.ReponseLancement;
import fr.cerelios.protocole.messages.ReponseListeReferendums;
import fr.cerelios.protocole.messages.ReponsePublicationCle;
import fr.cerelios.protocole.messages.ReponseResultat;
import fr.cerelios.protocole.messages.RoleCompte;
import fr.cerelios.urne.Referundum.Question;
import fr.cerelios.urne.Referundum.Resultat;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Serveur de l'urne : connexion, publication de clé, lancement, liste des
 * référendums et dépôt.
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

    public ServeurUrne(int port, Authentification authentification, Organisateur organisateur) {
        super(port);
        this.authentification = Objects.requireNonNull(authentification, "authentification");
        this.organisateur = Objects.requireNonNull(organisateur, "organisateur");
    }

    @Override
    protected Message traiterMessage(Message requete) {
        Message.Builder reponse = Message.newBuilder();
        switch (requete.getPayloadCase()) {
            case DEMANDE_CONNEXION -> reponse.setReponseConnexion(connecter(requete.getDemandeConnexion()));
            case DEMANDE_PUBLICATION_CLE ->
                reponse.setReponsePublicationCle(publierCle(requete.getDemandePublicationCle()));
            case DEMANDE_LANCEMENT -> reponse.setReponseLancement(lancer(requete.getDemandeLancement()));
            case DEMANDE_LISTE_REFERENDUMS ->
                reponse.setReponseListeReferendums(lister(requete.getDemandeListeReferendums()));
            case DEMANDE_DEPOT -> reponse.setReponseDepot(deposer(requete.getDemandeDepot()));
            case DEMANDE_RESULTAT -> reponse.setReponseResultat(consulter(requete.getDemandeResultat()));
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
            BigInteger part = new BigInteger(1, demande.getPartPublique().toByteArray());
            PreuveSchnorr preuve = new PreuveSchnorr(
                    new BigInteger(1, demande.getPreuveDefi().toByteArray()),
                    new BigInteger(1, demande.getPreuveReponse().toByteArray()));
            organisateur.publierPart(demande.getIdentifiant(), part, preuve);
            return reponse.setAcceptee(true).build();
        } catch (IllegalArgumentException e) {
            return reponse.setErreur(e.getMessage()).build();
        }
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
                    Set.copyOf(demande.getScrutateursList()));
            return reponse.setAccepte(true)
                    .setIdReferendum(referundum.id())
                    .setEmpreinteCle(referundum.empreinteCle())
                    .build();
        } catch (IllegalArgumentException e) {
            return reponse.setErreur(e.getMessage()).build();
        }
    }

    private ReponseListeReferendums lister(DemandeListeReferendums demande) {
        ReponseListeReferendums.Builder reponse = ReponseListeReferendums.newBuilder();
        if (!aUnDesRoles(demande.getIdentifiant(), demande.getMotDePasse(),
                Role.ELECTEUR, Role.SCRUTATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        for (Referundum r : organisateur.ouverts()) {
            if (r.aEmarge(demande.getIdentifiant())) {
                // Critère 1 d'US-07 : seuls les référendums auxquels il n'a pas encore participé.
                continue;
            }
            reponse.addReferendums(ReferendumOuvert.newBuilder()
                    .setId(r.id())
                    .setQuestion(r.question().intitule())
                    .addAllReponses(r.question().reponses())
                    .setCle(ByteString.copyFrom(r.cle().toByteArray())));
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
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.ELECTEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        Optional<Referundum> referundum = organisateur.referundum(demande.getIdReferendum());
        if (referundum.isEmpty()) {
            return reponse.setErreur(REFERENDUM_INCONNU).build();
        }
        Optional<Resultat> publie = referundum.get().resultat();
        if (publie.isEmpty()) {
            return reponse.setErreur("Le résultat n'est pas encore publié").build();
        }
        Resultat resultat = publie.get();
        Question question = referundum.get().question();
        reponse.setDisponible(true)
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
