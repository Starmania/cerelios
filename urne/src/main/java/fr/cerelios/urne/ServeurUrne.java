package fr.cerelios.urne;

import fr.cerelios.protocole.ServeurSocket;
import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.DemandeLancement;
import fr.cerelios.protocole.messages.DemandePublicationCle;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.ReponseLancement;
import fr.cerelios.protocole.messages.ReponsePublicationCle;
import fr.cerelios.protocole.messages.RoleCompte;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/** Serveur de l'urne : répond aux demandes de connexion, de publication de clé et de lancement. */
public class ServeurUrne extends ServeurSocket {

    // Même refus pour un mauvais mot de passe et un mauvais rôle : il ne dit rien du compte à un attaquant.
    private static final String COMPTE_NON_AUTORISE = "Compte non autorisé";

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
            default -> {
                return null;
            }
        }
        return reponse.build();
    }

    private ReponseConnexion connecter(DemandeConnexion demande) {
        ReponseConnexion.Builder reponse = ReponseConnexion.newBuilder();
        authentification.authentifier(demande.getIdentifiant(), demande.getMotDePasse()).ifPresent(roles -> {
            reponse.setAcceptee(true);
            roles.forEach(role -> reponse.addRoles(RoleCompte.valueOf("ROLE_" + role.name())));
        });
        return reponse.build();
    }

    private ReponsePublicationCle publierCle(DemandePublicationCle demande) {
        ReponsePublicationCle.Builder reponse = ReponsePublicationCle.newBuilder();
        if (!aLeRole(demande.getIdentifiant(), demande.getMotDePasse(), Role.SCRUTATEUR)) {
            return reponse.setErreur(COMPTE_NON_AUTORISE).build();
        }
        try {
            BigInteger part = new BigInteger(1, demande.getPartPublique().toByteArray());
            organisateur.publierPart(demande.getIdentifiant(), part);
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

    private boolean aLeRole(String identifiant, String motDePasse, Role role) {
        return authentification.authentifier(identifiant, motDePasse)
                .filter(roles -> roles.contains(role))
                .isPresent();
    }
}
