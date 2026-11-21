package fr.cerelios.gui.scrutateur;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.ClientSocket;
import fr.cerelios.protocole.messages.DemandeAgregat;
import fr.cerelios.protocole.messages.DemandeDechiffrement;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseAgregat;
import fr.cerelios.protocole.messages.ReponseDechiffrement;
import java.io.IOException;
import java.math.BigInteger;
import java.util.Optional;

/** Échanges du scrutateur avec l'urne pour dépouiller un référendum clos. */
final class DepouillementClient {

    static final Groupe GROUPE = Groupe.RFC_3526;
    private static final ClientSocket CLIENT = ClientSocket.parDefaut();

    /**
     * Où en est le dépouillement. {@code agregat} est vide tant que le référendum n'est pas clos, ou
     * s'il n'a reçu aucun bulletin ; {@code enCours} dit lequel des deux.
     */
    record Etat(boolean enCours, Optional<Chiffre> agregat, BigInteger clePublique, int nombreBulletins,
            boolean resultatPublie) {}

    private DepouillementClient() {
    }

    /**
     * État du dépouillement du référendum {@code idReferendum}.
     *
     * @throws IOException si l'urne est injoignable ou refuse la demande
     */
    static Etat etat(String id, String mdp, String idReferendum) throws IOException {
        DemandeAgregat demande = DemandeAgregat.newBuilder()
                .setIdentifiant(id)
                .setMotDePasse(mdp)
                .setIdReferendum(idReferendum)
                .build();
        Message rep = CLIENT.envoyer(Message.newBuilder().setDemandeAgregat(demande).build());
        if (!rep.hasReponseAgregat()) {
            throw new IOException("Réponse inattendue de l'urne");
        }
        ReponseAgregat r = rep.getReponseAgregat();
        // Un référendum en cours renvoie quand même la clé, avec une erreur.
        if (!r.getDisponible() && r.getClePublique().isEmpty()) {
            throw new IOException(r.getErreur());
        }
        Optional<Chiffre> agregat = r.getU().isEmpty()
                ? Optional.empty()
                : Optional.of(new Chiffre(entier(r.getU()), entier(r.getV())));
        return new Etat(!r.getDisponible(), agregat, entier(r.getClePublique()), r.getNombreBulletins(),
                r.getResultatPublie());
    }

    /**
     * Déchiffre {@code agregat} sur ce poste avec la clé secrète de {@code cles} : le nombre de voix
     * de la réponse 1. La clé secrète ne quitte pas ce poste.
     *
     * @throws DechiffrementImpossibleException si {@code cles} n'est pas la clé de ce référendum
     */
    static int dechiffrer(PaireDeCles cles, Chiffre agregat, int nombreBulletins)
            throws DechiffrementImpossibleException {
        return Elgamal.decrypt(GROUPE, agregat, cles.secrete(), nombreBulletins);
    }

    /**
     * Envoie à l'urne le nombre de voix de la réponse 1, qu'elle publie.
     *
     * @throws IOException si l'urne est injoignable ou refuse le résultat
     */
    static void publier(String id, String mdp, String idReferendum, int voixReponse1) throws IOException {
        DemandeDechiffrement demande = DemandeDechiffrement.newBuilder()
                .setIdentifiant(id)
                .setMotDePasse(mdp)
                .setIdReferendum(idReferendum)
                .setVoixReponse1(voixReponse1)
                .build();
        Message rep = CLIENT.envoyer(Message.newBuilder().setDemandeDechiffrement(demande).build());
        if (!rep.hasReponseDechiffrement()) {
            throw new IOException("Réponse inattendue de l'urne");
        }
        ReponseDechiffrement r = rep.getReponseDechiffrement();
        if (!r.getAccepte()) {
            throw new IOException(r.getErreur());
        }
    }

    /** Début et fin de l'écriture hexadécimale de {@code x}, assez pour la reconnaître. */
    static String abreger(BigInteger x) {
        String hex = x.toString(16);
        return hex.length() <= 16 ? hex : hex.substring(0, 8) + "…" + hex.substring(hex.length() - 8);
    }

    private static BigInteger entier(ByteString octets) {
        return new BigInteger(1, octets.toByteArray());
    }
}
