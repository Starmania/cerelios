package fr.cerelios.urne;

import fr.cerelios.protocole.ServeurSocket;
import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.RoleCompte;
import java.util.Objects;

/** Serveur de l'urne : répond aux messages des clients, pour l'instant les demandes de connexion. */
public class ServeurUrne extends ServeurSocket {

    private final Authentification authentification;

    public ServeurUrne(int port, Authentification authentification) {
        super(port);
        this.authentification = Objects.requireNonNull(authentification, "authentification");
    }

    @Override
    protected Message traiterMessage(Message requete) {
        if (requete.getPayloadCase() == Message.PayloadCase.DEMANDE_CONNEXION) {
            return Message.newBuilder().setReponseConnexion(connecter(requete.getDemandeConnexion())).build();
        }
        return null;
    }

    private ReponseConnexion connecter(DemandeConnexion demande) {
        ReponseConnexion.Builder reponse = ReponseConnexion.newBuilder();
        authentification.authentifier(demande.getIdentifiant(), demande.getMotDePasse()).ifPresent(roles -> {
            reponse.setAcceptee(true);
            roles.forEach(role -> reponse.addRoles(RoleCompte.valueOf("ROLE_" + role.name())));
        });
        return reponse.build();
    }
}
