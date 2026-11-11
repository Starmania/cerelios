package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves;
import fr.cerelios.crypto.Preuves.PreuveDechiffrement;
import fr.cerelios.protocole.Contextes;
import fr.cerelios.protocole.messages.DemandeAgregat;
import fr.cerelios.protocole.messages.DemandeDechiffrement;
import fr.cerelios.protocole.messages.DemandeListeReferendums;
import fr.cerelios.protocole.messages.DemandeResultat;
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
 * Dépouillement d'un référendum clos par ses scrutateurs, à travers les messages de l'urne (US-25) :
 * chacun lit l'agrégat, dépose son déchiffrement partiel avec sa preuve, et le résultat est publié
 * quand tous l'ont fait.
 */
class DepouillementTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final Question QUESTION = new Question("Faut-il ouvrir le samedi ?", List.of("Non", "Oui"));

    private static Authentification authentification;

    private HorlogeControle horloge;
    private Organisateur organisateur;
    private ServeurUrne serveur;
    private PaireDeCles carole;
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

    /** carole et david dépouillent ; bob et carole ont voté Oui, un troisième électeur Non. */
    @BeforeEach
    void lancerEtVoter() {
        Instant maintenant = Instant.now();
        horloge = new HorlogeControle(maintenant);
        organisateur = new Organisateur(GROUPE, (id, agregat) -> {}, horloge);
        serveur = new ServeurUrne(0, authentification, organisateur);
        carole = Elgamal.keyGen(GROUPE);
        david = Elgamal.keyGen(GROUPE);
        Parts.publier(organisateur, "carole", carole);
        Parts.publier(organisateur, "david", david);
        fin = maintenant.plusSeconds(60);
        referundum = organisateur.lancer(QUESTION, fin, Set.of("carole", "david"));
        referundum.deposer("bob", Elgamal.encrypt(GROUPE, referundum.cle(), 1));
        referundum.deposer("carole", Elgamal.encrypt(GROUPE, referundum.cle(), 1));
        referundum.deposer("frank", Elgamal.encrypt(GROUPE, referundum.cle(), 0));
    }

    @Test
    void lAgregatNEstPasDonneAvantLaCloture() {
        ReponseAgregat reponse = agregat("carole", "s3cret");

        assertFalse(reponse.getDisponible());
        assertEquals("Référendum en cours : l'agrégat sera publié à sa clôture", reponse.getErreur());
        assertTrue(reponse.getU().isEmpty());
        assertEquals("Référendum en cours : l'agrégat n'est publié qu'à sa clôture",
                deposer("carole", "s3cret", carole).getErreur());
    }

    // Le scrutateur apprend quelle part il a publiée pour ce référendum : il sait quelle part
    // secrète utiliser, même s'il en a publié plusieurs.
    @Test
    void chaqueScrutateurRetrouveSaPartEtLesScrutateursDesignes() {
        horloge.regleHorloge(fin.plusSeconds(1));

        ReponseAgregat reponse = agregat("david", "d4vid");

        assertTrue(reponse.getDisponible(), reponse.getErreur());
        assertEquals(david.publique(), new BigInteger(1, reponse.getPartPublique().toByteArray()));
        assertEquals(List.of("carole", "david"), reponse.getScrutateursList());
        assertEquals(List.of(), reponse.getOntDechiffreList());
        assertFalse(reponse.getResultatPublie());
    }

    @Test
    void leResultatEstPublieQuandTousLesScrutateursOntDechiffre() {
        horloge.regleHorloge(fin.plusSeconds(1));

        ReponseDechiffrement premier = deposer("carole", "s3cret", carole);
        assertTrue(premier.getAccepte(), premier.getErreur());
        assertFalse(premier.getResultatPublie());
        assertEquals(List.of("carole"), agregat("david", "d4vid").getOntDechiffreList());
        assertFalse(consulter("bob", "b0b").getDisponible());

        ReponseDechiffrement second = deposer("david", "d4vid", david);
        assertTrue(second.getAccepte(), second.getErreur());
        assertTrue(second.getResultatPublie());

        ReponseResultat resultat = consulter("bob", "b0b");
        assertTrue(resultat.getDisponible());
        assertEquals(List.of(1, 2), resultat.getVoixList());
        assertEquals("Oui", resultat.getReponseMajoritaire());
        // Le scrutateur voit aussi le résultat qu'il a permis de publier.
        assertTrue(consulter("david", "d4vid").getDisponible());
    }

    // Sans preuve valide, un scrutateur pourrait faire publier le résultat de son choix.
    @Test
    void unDechiffrementAvecUneAutrePartEstRefuse() {
        horloge.regleHorloge(fin.plusSeconds(1));
        Chiffre agregat = referundum.agregat().orElseThrow();
        PaireDeCles fausse = Elgamal.keyGen(GROUPE);

        ReponseDechiffrement reponse = envoyer("carole", "s3cret",
                Elgamal.dechiffrementPartiel(GROUPE, agregat, fausse.secrete()),
                Preuves.prouverDechiffrement(GROUPE, fausse, agregat,
                        Contextes.dechiffrement(referundum.id(), "carole")));

        assertFalse(reponse.getAccepte());
        assertEquals("Preuve de déchiffrement invalide : déchiffrement partiel refusé", reponse.getErreur());
        assertEquals(List.of(), agregat("carole", "s3cret").getOntDechiffreList());
    }

    // La preuve de carole ne peut pas être rejouée sous le nom de david, ni pour un autre référendum.
    @Test
    void unePreuveNeVautQuePourSonScrutateur() {
        horloge.regleHorloge(fin.plusSeconds(1));
        Chiffre agregat = referundum.agregat().orElseThrow();

        ReponseDechiffrement reponse = envoyer("david", "d4vid",
                Elgamal.dechiffrementPartiel(GROUPE, agregat, david.secrete()),
                Preuves.prouverDechiffrement(GROUPE, david, agregat,
                        Contextes.dechiffrement(referundum.id(), "carole")));

        assertFalse(reponse.getAccepte());
    }

    @Test
    void unScrutateurNonDesigneNeVoitNiNeDechiffreLeReferendum() {
        horloge.regleHorloge(fin.plusSeconds(1));

        assertEquals("Référendum inconnu", agregat("eve", "3ve").getErreur());
        assertEquals("Ce compte n'est pas scrutateur de ce référendum", deposer("eve", "3ve", carole).getErreur());
        assertFalse(proposes("eve", "3ve").containsKey(referundum.id()));
        assertEquals("Compte non autorisé", agregat("bob", "b0b").getErreur());
    }

    @Test
    void unReferendumClosEstProposeAuxScrutateursPuisAuxElecteursUneFoisPublie() {
        assertEquals(Optional.of(false), Optional.ofNullable(proposes("david", "d4vid").get(referundum.id())));
        horloge.regleHorloge(fin.plusSeconds(1));

        assertEquals(Boolean.TRUE, proposes("david", "d4vid").get(referundum.id()));
        assertFalse(proposes("bob", "b0b").containsKey(referundum.id()));

        deposer("carole", "s3cret", carole);
        deposer("david", "d4vid", david);

        assertEquals(Boolean.TRUE, proposes("bob", "b0b").get(referundum.id()));
    }

    @Test
    void unSecondDepotApresLaPublicationEstRefuse() {
        horloge.regleHorloge(fin.plusSeconds(1));
        deposer("carole", "s3cret", carole);
        deposer("david", "d4vid", david);

        assertEquals("Résultat déjà publié", deposer("david", "d4vid", david).getErreur());
    }

    /** Déchiffrement partiel honnête de {@code paire}, avec sa preuve. */
    private ReponseDechiffrement deposer(String identifiant, String motDePasse, PaireDeCles paire) {
        Chiffre agregat = referundum.verifFini() ? referundum.agregat().orElseThrow() : unChiffreQuelconque();
        return envoyer(identifiant, motDePasse,
                Elgamal.dechiffrementPartiel(GROUPE, agregat, paire.secrete()),
                Preuves.prouverDechiffrement(GROUPE, paire, agregat,
                        Contextes.dechiffrement(referundum.id(), identifiant)));
    }

    private static Chiffre unChiffreQuelconque() {
        return Elgamal.encrypt(GROUPE, Elgamal.keyGen(GROUPE).publique(), 0);
    }

    private ReponseDechiffrement envoyer(
            String identifiant, String motDePasse, BigInteger partiel, PreuveDechiffrement preuve) {
        DemandeDechiffrement demande = DemandeDechiffrement.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setIdReferendum(referundum.id())
                .setPartiel(ByteString.copyFrom(partiel.toByteArray()))
                .setPreuveDefi(ByteString.copyFrom(preuve.defi().toByteArray()))
                .setPreuveReponse(ByteString.copyFrom(preuve.reponse().toByteArray()))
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
