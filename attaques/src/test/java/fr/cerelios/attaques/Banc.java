package fr.cerelios.attaques;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.messages.DemandeAgregat;
import fr.cerelios.protocole.messages.DemandeDechiffrement;
import fr.cerelios.protocole.messages.DemandeDepot;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseAgregat;
import fr.cerelios.protocole.messages.ReponseDechiffrement;
import fr.cerelios.protocole.messages.ReponseDepot;
import fr.cerelios.urne.Authentification;
import fr.cerelios.urne.Organisateur;
import fr.cerelios.urne.Referundum;
import fr.cerelios.urne.Referundum.Question;
import fr.cerelios.urne.Role;
import fr.cerelios.urne.ServeurUrne;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Banc d'essai des attaques : l'urne de la version de base, un scrutateur honnête et des électeurs.
 * Les messages passent par {@link ServeurUrne#traiterMessage}, comme s'ils venaient du réseau, sans
 * ouvrir de socket.
 */
final class Banc {

    static final Groupe GROUPE = Groupe.RFC_3526;
    static final Question QUESTION = new Question("Faut-il ouvrir le samedi ?", List.of("Non", "Oui"));
    static final String SCRUTATEUR = "scrutateur";
    static final String MDP_SCRUTATEUR = "mdp-scrutateur";
    static final String MECHANT = "mallory";
    static final String MDP_MECHANT = "mdp-mallory";

    /** Assez pour déposer les bulletins des tests, assez court pour ne pas les ralentir. */
    private static final Duration DUREE_DU_VOTE = Duration.ofSeconds(4);

    final Authentification authentification = new Authentification();
    final Organisateur organisateur = new Organisateur(GROUPE, (id, agregat) -> {});
    final PaireDeCles clesScrutateur = Elgamal.keyGen(GROUPE);
    private final Function<Message, Message> urne;

    /** Banc avec l'urne honnête de la version de base. */
    Banc() {
        this(null);
    }

    /** Banc dont l'urne est {@code urne} ; nulle, l'urne honnête. */
    Banc(Function<Banc, ServeurUrne> urne) {
        authentification.inscrire(SCRUTATEUR, MDP_SCRUTATEUR, Set.of(Role.SCRUTATEUR));
        authentification.inscrire(MECHANT, MDP_MECHANT, Set.of(Role.ELECTEUR));
        ServeurUrne serveur = urne == null ? new UrneOuverte(authentification, organisateur) : urne.apply(this);
        this.urne = serveur instanceof UrneOuverte ouverte ? ouverte::envoyer : envoyeur(serveur);
    }

    /** Lance un référendum chiffré avec la clé du scrutateur, ouvert quelques secondes. */
    Referundum lancer() {
        return lancer(clesScrutateur.publique());
    }

    Referundum lancer(BigInteger cle) {
        organisateur.publierCle(SCRUTATEUR, cle);
        return organisateur.lancer(QUESTION, Instant.now().plus(DUREE_DU_VOTE), SCRUTATEUR);
    }

    /** Bulletin honnête de {@code electeur}, déposé directement dans l'urne. */
    Chiffre voter(Referundum referundum, String electeur, int vote) {
        Chiffre bulletin = Elgamal.encrypt(GROUPE, referundum.cle(), vote);
        referundum.deposer(electeur, bulletin);
        return bulletin;
    }

    /** Dépôt par le réseau, comme un client, de {@code bulletin} sous le compte de l'attaquant. */
    ReponseDepot deposerCommeAttaquant(Referundum referundum, Chiffre bulletin) {
        return envoyer(Message.newBuilder().setDemandeDepot(DemandeDepot.newBuilder()
                .setIdentifiant(MECHANT)
                .setMotDePasse(MDP_MECHANT)
                .setIdReferendum(referundum.id())
                .setU(ByteString.copyFrom(bulletin.u().toByteArray()))
                .setV(ByteString.copyFrom(bulletin.v().toByteArray()))).build()).getReponseDepot();
    }

    /** Attend la date de fin : le référendum est alors clos. */
    static void attendreLaCloture(Referundum referundum) throws InterruptedException {
        while (!referundum.verifFini()) {
            Thread.sleep(100);
        }
    }

    /**
     * Ce que fait l'application du scrutateur honnête : lire l'agrégat, le déchiffrer avec sa clé
     * secrète, renvoyer le nombre de voix de la réponse 1. Recommence si l'urne le lui demande.
     *
     * @return la réponse de l'urne au dernier envoi
     */
    ReponseDechiffrement depouillerHonnetement(Referundum referundum, int essais)
            throws DechiffrementImpossibleException {
        ReponseDechiffrement reponse = null;
        for (int i = 0; i < essais; i++) {
            ReponseAgregat agregat = envoyer(Message.newBuilder().setDemandeAgregat(DemandeAgregat.newBuilder()
                    .setIdentifiant(SCRUTATEUR)
                    .setMotDePasse(MDP_SCRUTATEUR)
                    .setIdReferendum(referundum.id())).build()).getReponseAgregat();
            Chiffre chiffre = new Chiffre(new BigInteger(1, agregat.getU().toByteArray()),
                    new BigInteger(1, agregat.getV().toByteArray()));
            int voix = Elgamal.decrypt(GROUPE, chiffre, clesScrutateur.secrete(), agregat.getNombreBulletins());
            reponse = envoyer(Message.newBuilder().setDemandeDechiffrement(DemandeDechiffrement.newBuilder()
                    .setIdentifiant(SCRUTATEUR)
                    .setMotDePasse(MDP_SCRUTATEUR)
                    .setIdReferendum(referundum.id())
                    .setVoixReponse1(voix)).build()).getReponseDechiffrement();
            if (reponse.getAccepte()) {
                break;
            }
        }
        return reponse;
    }

    Message envoyer(Message requete) {
        return urne.apply(requete);
    }

    private static Function<Message, Message> envoyeur(ServeurUrne serveur) {
        if (serveur instanceof A3UrneMalveillante malveillante) {
            return malveillante::traiterMessage;
        }
        throw new IllegalArgumentException("Urne inconnue du banc : " + serveur.getClass());
    }

    /** L'urne honnête, dont le banc appelle directement le traitement des messages. */
    private static final class UrneOuverte extends ServeurUrne {
        UrneOuverte(Authentification authentification, Organisateur organisateur) {
            super(0, authentification, organisateur);
        }

        Message envoyer(Message requete) {
            return traiterMessage(requete);
        }
    }
}
