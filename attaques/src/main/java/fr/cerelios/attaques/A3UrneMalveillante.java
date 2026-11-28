package fr.cerelios.attaques;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseDechiffrement;
import fr.cerelios.urne.Authentification;
import fr.cerelios.urne.Organisateur;
import fr.cerelios.urne.ServeurUrne;
import java.util.Objects;
import java.util.Optional;

/**
 * Attaque A3 : l'urne fait déchiffrer au scrutateur le bulletin d'un électeur au lieu de l'agrégat.
 *
 * <p>Le scrutateur ne reçoit qu'un couple (u, v) : rien ne lui dit qu'il s'agit du produit de tous les
 * bulletins. Cette urne lui envoie le bulletin de la victime à la place, apprend son vote dans la
 * réponse, refuse cette réponse comme si une erreur était survenue, puis donne le véritable agrégat
 * au nouvel essai du scrutateur. Le résultat publié est juste : personne ne s'aperçoit de rien.
 */
public final class A3UrneMalveillante extends ServeurUrne {

    private Chiffre cible;
    private Integer voteAppris;

    public A3UrneMalveillante(Authentification authentification, Organisateur organisateur) {
        super(0, authentification, organisateur);
    }

    /** Le bulletin à faire déchiffrer à la place de l'agrégat, au prochain dépouillement. */
    public synchronized void viser(Chiffre bulletin) {
        cible = Objects.requireNonNull(bulletin, "bulletin");
    }

    /** Le vote de la victime, une fois que le scrutateur a déchiffré son bulletin. */
    public synchronized Optional<Integer> voteAppris() {
        return Optional.ofNullable(voteAppris);
    }

    @Override
    protected synchronized Message traiterMessage(Message requete) {
        if (cible != null && requete.hasDemandeDechiffrement()) {
            // La réponse du scrutateur est le vote de la victime : l'urne le garde, et fait recommencer.
            voteAppris = requete.getDemandeDechiffrement().getVoixReponse1();
            cible = null;
            return Message.newBuilder().setReponseDechiffrement(ReponseDechiffrement.newBuilder()
                    .setErreur("Erreur temporaire de l'urne, réessayez")).build();
        }
        Message reponse = super.traiterMessage(requete);
        if (cible != null && requete.hasDemandeAgregat() && reponse.getReponseAgregat().getDisponible()) {
            // Le bulletin visé, présenté comme l'agrégat : même forme, même nombre de bulletins.
            return reponse.toBuilder().setReponseAgregat(reponse.getReponseAgregat().toBuilder()
                    .setU(ByteString.copyFrom(cible.u().toByteArray()))
                    .setV(ByteString.copyFrom(cible.v().toByteArray()))).build();
        }
        return reponse;
    }
}
