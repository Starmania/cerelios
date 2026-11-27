package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.protocole.messages.DemandeAgregat;
import fr.cerelios.protocole.messages.DemandeDechiffrement;
import fr.cerelios.protocole.messages.DemandeListeReferendums;
import fr.cerelios.protocole.messages.DemandeResultat;
import fr.cerelios.protocole.messages.EtatResultat;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReferendumOuvert;
import fr.cerelios.protocole.messages.ReponseAgregat;
import fr.cerelios.protocole.messages.ReponseDechiffrement;
import fr.cerelios.protocole.messages.ReponseResultat;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Dépouillement d'un référendum clos par son scrutateur, à travers les messages de l'urne :
 * il lit l'agrégat, le déchiffre avec sa clé secrète et renvoie le nombre de voix de la réponse 1,
 * que l'urne publie.
 */
class DepouillementTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final Question QUESTION = new Question("Faut-il ouvrir le samedi ?", List.of("Non", "Oui"));

    private static Authentification authentification;

    private HorlogeControle horloge;
    private Organisateur organisateur;
    private ServeurUrne serveur;
    private PaireDeCles david;
    private Referundum referundum;
    private Instant fin;

    @BeforeAll
    static void inscrireLesComptes() {
        authentification = new Authentification();
        authentification.inscrire("carole", "s3cret", Set.of(Role.ELECTEUR, Role.SCRUTATEUR));
        authentification.inscrire("david", "d4vid", Set.of(Role.SCRUTATEUR));
        authentification.inscrire("eve", "3ve", Set.of(Role.SCRUTATEUR));
        authentification.inscrire("bob", "b0b", Set.of(Role.ELECTEUR));
    }

    /** david dépouille ; bob et carole ont voté Oui, un troisième électeur Non. */
    @BeforeEach
    void lancerEtVoter() {
        Instant maintenant = Instant.now();
        horloge = new HorlogeControle(maintenant);
        organisateur = new Organisateur(GROUPE, (id, agregat) -> {}, horloge);
        serveur = new ServeurUrne(0, authentification, organisateur);
        david = Elgamal.keyGen(GROUPE);
        organisateur.publierCle("david", david.publique());
        fin = maintenant.plusSeconds(60);
        referundum = organisateur.lancer(QUESTION, fin, "david");
        referundum.deposer("bob", Elgamal.encrypt(GROUPE, referundum.cle(), 1));
        referundum.deposer("carole", Elgamal.encrypt(GROUPE, referundum.cle(), 1));
        referundum.deposer("frank", Elgamal.encrypt(GROUPE, referundum.cle(), 0));
    }

    @Test
    void lAgregatNEstPasDonneAvantLaCloture() {
        ReponseAgregat reponse = agregat("david", "d4vid");

        assertFalse(reponse.getDisponible());
        assertEquals("Référendum en cours : l'agrégat sera publié à sa clôture", reponse.getErreur());
        assertTrue(reponse.getU().isEmpty());
        assertEquals("Référendum en cours : l'agrégat n'est publié qu'à sa clôture",
                envoyer("david", "d4vid", 2).getErreur());
    }

    // Le scrutateur apprend quelle clé ce référendum utilise : il sait quelle clé secrète prendre,
    // même s'il en a publié plusieurs.
    @Test
    void leScrutateurRetrouveLaCleEtLeNombreDeBulletins() {
        horloge.regleHorloge(fin.plusSeconds(1));

        ReponseAgregat reponse = agregat("david", "d4vid");

        assertTrue(reponse.getDisponible(), reponse.getErreur());
        assertEquals(david.publique(), new BigInteger(1, reponse.getClePublique().toByteArray()));
        assertEquals(3, reponse.getNombreBulletins());
        assertFalse(reponse.getResultatPublie());
    }

    // Le scrutateur déchiffre l'agrégat et renvoie le nombre de « oui ».
    @Test
    void leResultatDechiffreParLeScrutateurEstPublie() throws DechiffrementImpossibleException {
        horloge.regleHorloge(fin.plusSeconds(1));
        assertFalse(consulter("bob", "b0b").getDisponible());

        ReponseDechiffrement reponse = deposer();
        assertTrue(reponse.getAccepte(), reponse.getErreur());
        assertTrue(reponse.getResultatPublie());

        ReponseResultat resultat = consulter("bob", "b0b");
        assertTrue(resultat.getDisponible());
        assertEquals(List.of(1, 2), resultat.getVoixList());
        assertEquals("Oui", resultat.getReponseMajoritaire());
        // Le scrutateur voit aussi le résultat qu'il a publié.
        assertTrue(consulter("david", "d4vid").getDisponible());
        assertTrue(agregat("david", "d4vid").getResultatPublie());
    }

    @Test
    void unNombreDeVoixSuperieurAuNombreDeBulletinsEstRefuse() {
        horloge.regleHorloge(fin.plusSeconds(1));

        ReponseDechiffrement reponse = envoyer("david", "d4vid", 4);

        assertFalse(reponse.getAccepte());
        assertEquals("Résultat impossible : 4 voix pour 3 bulletin(s)", reponse.getErreur());
        assertFalse(consulter("bob", "b0b").getDisponible());
    }

    @Test
    void unScrutateurNonDesigneNeVoitNiNeDechiffreLeReferendum() {
        horloge.regleHorloge(fin.plusSeconds(1));

        assertEquals("Référendum inconnu", agregat("eve", "3ve").getErreur());
        assertEquals("Ce compte n'est pas le scrutateur de ce référendum", envoyer("eve", "3ve", 2).getErreur());
        assertFalse(proposes("eve", "3ve").containsKey(referundum.id()));
        assertEquals("Compte non autorisé", agregat("bob", "b0b").getErreur());
    }

    @Test
    void unReferendumClosEstProposeAuScrutateurEtAuxElecteursAvecSonEtat()
            throws DechiffrementImpossibleException {
        assertEquals(Optional.of(false), Optional.ofNullable(proposes("david", "d4vid").get(referundum.id())));
        horloge.regleHorloge(fin.plusSeconds(1));

        assertEquals(Boolean.TRUE, proposes("david", "d4vid").get(referundum.id()));
        // L'électeur le voit dès la clôture, sans résultat, pour savoir que le dépouillement est en cours.
        assertEquals(Boolean.TRUE, proposes("bob", "b0b").get(referundum.id()));
        assertFalse(propose("bob", "b0b").getResultatPublie());

        deposer();

        assertTrue(propose("bob", "b0b").getResultatPublie());
    }

    // Le vote est ouvert : le résultat viendra après la date de fin, sans information partielle.
    @Test
    void pendantLeVoteLeResultatAnnonceLaDateDeFinEtRienDAutre() {
        ReponseResultat reponse = consulter("bob", "b0b");

        assertFalse(reponse.getDisponible());
        assertEquals(EtatResultat.ETAT_VOTE_EN_COURS, reponse.getEtat());
        assertEquals("Référendum en cours : le résultat sera disponible après sa date de fin", reponse.getErreur());
        assertEquals(fin.getEpochSecond(), reponse.getDateFin());
        assertSansInformationPartielle(reponse);
    }

    // Clos mais pas encore déchiffré : le dépouillement est en cours.
    @Test
    void apresLaClotureEtAvantLeDechiffrementLeDepouillementEstEnCours() {
        horloge.regleHorloge(fin.plusSeconds(1));

        ReponseResultat reponse = consulter("bob", "b0b");

        assertFalse(reponse.getDisponible());
        assertEquals(EtatResultat.ETAT_DEPOUILLEMENT_EN_COURS, reponse.getEtat());
        assertTrue(reponse.getErreur().startsWith("Dépouillement en cours"), reponse.getErreur());
        assertSansInformationPartielle(reponse);
    }

    private static void assertSansInformationPartielle(ReponseResultat reponse) {
        assertEquals(0, reponse.getVoixCount());
        assertEquals(0, reponse.getNombreBulletins());
        assertEquals("", reponse.getReponseMajoritaire());
        assertEquals("", reponse.getMessage());
    }

    private ReferendumOuvert propose(String identifiant, String motDePasse) {
        DemandeListeReferendums demande = DemandeListeReferendums.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeListeReferendums(demande).build())
                .getReponseListeReferendums().getReferendumsList().stream()
                .filter(r -> r.getId().equals(referundum.id()))
                .findFirst().orElseThrow();
    }

    @Test
    void unSecondResultatEstRefuse() throws DechiffrementImpossibleException {
        horloge.regleHorloge(fin.plusSeconds(1));
        deposer();

        assertEquals("Résultat déjà publié", envoyer("david", "d4vid", 0).getErreur());
    }

    /** Dépouillement honnête : david déchiffre l'agrégat avec sa clé secrète. */
    private ReponseDechiffrement deposer() throws DechiffrementImpossibleException {
        Chiffre agregat = referundum.agregat().orElseThrow();
        return envoyer("david", "d4vid", Elgamal.decrypt(GROUPE, agregat, david.secrete(), 3));
    }

    private ReponseDechiffrement envoyer(String identifiant, String motDePasse, int voixReponse1) {
        DemandeDechiffrement demande = DemandeDechiffrement.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setIdReferendum(referundum.id())
                .setVoixReponse1(voixReponse1)
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeDechiffrement(demande).build())
                .getReponseDechiffrement();
    }

    private ReponseAgregat agregat(String identifiant, String motDePasse) {
        DemandeAgregat demande = DemandeAgregat.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setIdReferendum(referundum.id())
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeAgregat(demande).build()).getReponseAgregat();
    }

    private ReponseResultat consulter(String identifiant, String motDePasse) {
        DemandeResultat demande = DemandeResultat.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setIdReferendum(referundum.id())
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeResultat(demande).build()).getReponseResultat();
    }

    /** Référendums proposés à {@code identifiant}, avec pour chacun s'il est clos. */
    private Map<String, Boolean> proposes(String identifiant, String motDePasse) {
        DemandeListeReferendums demande = DemandeListeReferendums.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeListeReferendums(demande).build())
                .getReponseListeReferendums().getReferendumsList().stream()
                .collect(Collectors.toMap(ReferendumOuvert::getId, ReferendumOuvert::getClos));
    }
}
