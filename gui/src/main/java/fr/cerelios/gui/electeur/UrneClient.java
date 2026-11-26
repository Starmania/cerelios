package fr.cerelios.gui.electeur;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.gui.ReferendumAffiche;
import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.messages.DemandeDepot;
import fr.cerelios.protocole.messages.DemandeListeReferendums;
import fr.cerelios.protocole.messages.DemandeResultat;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseResultat;
import java.io.IOException;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

/** Échanges de l'électeur avec l'urne : liste, vote et résultat. */
public final class UrneClient {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final ClientSocket CLIENT = ClientSocket.parDefaut();

    private UrneClient() {
    }

    /**
     * Chiffre {@code vote} (0 ou 1), le dépose auprès de l'urne et renvoie le reçu.
     */
    public static String voter(String id, String mdp, ReferendumAffiche ref, int vote) throws IOException {
        if (ref.id() == null || ref.cle() == null) {
            throw new IOException("Ce référendum est une démonstration : il n'existe pas dans l'urne");
        }
        Chiffre bulletin = Elgamal.encrypt(GROUPE, ref.cle(), vote);
        DemandeDepot demande = DemandeDepot.newBuilder()
                .setIdentifiant(id)
                .setMotDePasse(mdp)
                .setIdReferendum(ref.id())
                .setU(ByteString.copyFrom(bulletin.u().toByteArray()))
                .setV(ByteString.copyFrom(bulletin.v().toByteArray()))
                .build();
        Message rep = CLIENT.envoyer(Message.newBuilder().setDemandeDepot(demande).build());
        if (!rep.hasReponseDepot()) {
            throw new IOException("Réponse inattendue de l'urne");
        }
        if (!rep.getReponseDepot().getAccepte()) {
            throw new IOException(rep.getReponseDepot().getErreur());
        }
        return rep.getReponseDepot().getRecu();
    }

    /** Référendums proposés au compte : ouverts, avec leur clé publique, ou clos. */
    public static List<ReferendumAffiche> lister(String id, String mdp) throws IOException {
        DemandeListeReferendums demande = DemandeListeReferendums.newBuilder()
                .setIdentifiant(id)
                .setMotDePasse(mdp)
                .build();
        Message rep = CLIENT.envoyer(Message.newBuilder().setDemandeListeReferendums(demande).build());
        if (!rep.hasReponseListeReferendums()) {
            throw new IOException("Réponse inattendue de l'urne");
        }
        if (!rep.getReponseListeReferendums().getErreur().isEmpty()) {
            throw new IOException(rep.getReponseListeReferendums().getErreur());
        }
        return rep.getReponseListeReferendums().getReferendumsList().stream()
                .map(r -> new ReferendumAffiche(
                        r.getId(),
                        r.getQuestion(),
                        r.getQuestion(),
                        List.copyOf(r.getReponsesList()),
                        new BigInteger(1, r.getCle().toByteArray()),
                        r.getClos(),
                        Instant.ofEpochSecond(r.getDateFin()),
                        r.getResultatPublie()))
                .toList();
    }

    /**
     * Résultat publié du référendum {@code idReferendum}.
     *
     * @throws IOException si l'urne est injoignable ou si le résultat n'est pas disponible : le
     *     message dit alors pourquoi (vote en cours jusqu'à sa date de fin, ou dépouillement en cours)
     */
    public static ReponseResultat resultat(String id, String mdp, String idReferendum) throws IOException {
        DemandeResultat demande = DemandeResultat.newBuilder()
                .setIdentifiant(id)
                .setMotDePasse(mdp)
                .setIdReferendum(idReferendum)
                .build();
        Message rep = CLIENT.envoyer(Message.newBuilder().setDemandeResultat(demande).build());
        if (!rep.hasReponseResultat()) {
            throw new IOException("Réponse inattendue de l'urne");
        }
        ReponseResultat r = rep.getReponseResultat();
        if (!r.getDisponible()) {
            throw new IOException(switch (r.getEtat()) {
                case ETAT_VOTE_EN_COURS -> "le vote est en cours. Le résultat sera disponible après la date de fin, le "
                        + ReferendumAffiche.date(Instant.ofEpochSecond(r.getDateFin()));
                case ETAT_DEPOUILLEMENT_EN_COURS -> "le vote est clos et le dépouillement est en cours. Le résultat"
                        + " sera publié dès que le scrutateur aura déchiffré l'urne";
                default -> r.getErreur();
            });
        }
        return r;
    }
}
