package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class OrganisateurTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final Question QUESTION = new Question("Faut-il ouvrir le samedi ?", List.of("Non", "Oui"));
    private static final Instant DANS_UNE_HEURE = Instant.now().plus(Duration.ofHours(1));

    Organisateur organisateur = new Organisateur(GROUPE, (id, agregat) -> {});

    private void publierUneCle(String scrutateur) {
        organisateur.publierCle(scrutateur, Elgamal.keyGen(GROUPE).publique());
    }

    // Le vote est ouvert et le scrutateur désigné le dépouille.
    @Test
    void uneFoisLaClePublieeLeReferendumEstOuvertEtDepouillableParSonScrutateur()
            throws DechiffrementImpossibleException {
        Map<String, CompletableFuture<Chiffre>> sollicitations = new ConcurrentHashMap<>();
        HorlogeControle horloge = new HorlogeControle(Instant.now());
        Organisateur avecDepouillement = new Organisateur(
                GROUPE, (id, agregat) -> attente(sollicitations, id).complete(agregat), horloge);
        PaireDeCles carole = Elgamal.keyGen(GROUPE);
        avecDepouillement.publierCle("carole", carole.publique());

        Instant fin = horloge.instant().plusSeconds(60);
        Referundum referundum = avecDepouillement.lancer(QUESTION, fin, "carole");
        assertEquals(carole.publique(), referundum.cle());
        referundum.deposer("alice", Elgamal.encrypt(GROUPE, referundum.cle(), 1));
        horloge.regleHorloge(fin.plusSeconds(1));
        assertTrue(referundum.verifFini());

        // Le scrutateur est sollicité avec l'identifiant du référendum clos, et lui seul.
        assertEquals(Set.of(referundum.id()), sollicitations.keySet());
        Chiffre agregat = sollicitations.get(referundum.id()).getNow(null);
        assertEquals(1, Elgamal.decrypt(GROUPE, agregat, carole.secrete(), 1));
        assertEquals(Optional.of("carole"), avecDepouillement.scrutateur(referundum.id()));
    }

    // Critère d'acceptation 2 d'US-05.
    @Test
    void chaqueReferendumASonIdentifiantEtSaPropreCle() {
        publierUneCle("carole");
        Referundum premier = organisateur.lancer(QUESTION, DANS_UNE_HEURE, "carole");
        publierUneCle("carole");
        Referundum second = organisateur.lancer(QUESTION, DANS_UNE_HEURE, "carole");

        assertNotEquals(premier.id(), second.id());
        assertNotEquals(premier.empreinteCle(), second.empreinteCle());
        assertEquals(Optional.of(premier), organisateur.referundum(premier.id()));
        assertEquals(Optional.of(second), organisateur.referundum(second.id()));
    }

    @Test
    void uneCleNeSertQuAUnSeulReferendum() {
        publierUneCle("carole");
        organisateur.lancer(QUESTION, DANS_UNE_HEURE, "carole");

        assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, "carole"));
    }

    // Critère d'acceptation 3 d'US-05.
    @Test
    void unScrutateurSansClePublieeFaitRefuserLeLancement() {
        publierUneCle("carole");

        IllegalArgumentException refus = assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, "david"));

        assertEquals("Clé non publiée par : david", refus.getMessage());
    }

    @Test
    void sansScrutateurLeLancementEstRefuse() {
        assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, " "));
    }

    // La saisie est redemandée, la clé reste disponible.
    @Test
    void apresUneDateDeFinRefuseeLaSaisiePeutEtreCorrigee() {
        publierUneCle("carole");

        assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, Instant.now().minusSeconds(1), "carole"));

        Referundum referundum = organisateur.lancer(QUESTION, DANS_UNE_HEURE, "carole");
        assertTrue(organisateur.referundum(referundum.id()).isPresent());
    }

    // Critère d'acceptation 1 d'US-06 : bulletins, émargements et résultats restent séparés.
    @Test
    void unReferendumTermineEtUnNouveauCoexistentSeparement() throws DechiffrementImpossibleException {
        Map<String, CompletableFuture<Chiffre>> agregats = new ConcurrentHashMap<>();
        // Horloge réglée à la main : pas de course contre une date de fin en temps réel.
        HorlogeControle horloge = new HorlogeControle(Instant.now());
        Organisateur plusieurs =
                new Organisateur(GROUPE, (id, agregat) -> attente(agregats, id).complete(agregat), horloge);

        PaireDeCles premiereCle = Elgamal.keyGen(GROUPE);
        plusieurs.publierCle("carole", premiereCle.publique());
        Instant finPremier = horloge.instant().plusSeconds(60);
        Referundum premier = plusieurs.lancer(QUESTION, finPremier, "carole");
        premier.deposer("alice", Elgamal.encrypt(GROUPE, premier.cle(), 1));
        horloge.regleHorloge(finPremier.plusSeconds(1));
        assertTrue(premier.verifFini());
        Chiffre agregatPremier = attente(agregats, premier.id()).getNow(null);

        PaireDeCles secondeCle = Elgamal.keyGen(GROUPE);
        plusieurs.publierCle("carole", secondeCle.publique());
        Instant finSecond = horloge.instant().plusSeconds(60);
        Referundum second = plusieurs.lancer(QUESTION, finSecond, "carole");
        // Alice a voté au premier référendum, pas au second : son émargement ne la bloque pas.
        second.deposer("alice", Elgamal.encrypt(GROUPE, second.cle(), 0));
        second.deposer("bob", Elgamal.encrypt(GROUPE, second.cle(), 0));
        horloge.regleHorloge(finSecond.plusSeconds(1));
        assertTrue(second.verifFini());
        Chiffre agregatSecond = attente(agregats, second.id()).getNow(null);

        assertEquals(Optional.of(premier), plusieurs.referundum(premier.id()));
        assertEquals(Optional.of(second), plusieurs.referundum(second.id()));
        assertEquals(1, premier.bulletins().size());
        assertEquals(2, second.bulletins().size());
        assertEquals(1, depouiller(agregatPremier, premiereCle, 1));
        assertEquals(0, depouiller(agregatSecond, secondeCle, 2));
        // Chaque référendum a sa clé : celle du second ne déchiffre pas le premier.
        assertThrows(DechiffrementImpossibleException.class, () -> depouiller(agregatPremier, secondeCle, 1));
        assertEquals(premiereCle.publique(), premier.cle());
        assertEquals(secondeCle.publique(), second.cle());
    }

    @Test
    void uneCleInvalideEstRefusee() {
        assertThrows(IllegalArgumentException.class, () -> organisateur.publierCle("carole", BigInteger.ONE));
        assertThrows(IllegalArgumentException.class,
                () -> organisateur.publierCle("carole", GROUPE.p().subtract(BigInteger.ONE)));
        assertThrows(IllegalArgumentException.class, () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, "carole"));
    }

    // La clé est publiée sans preuve de connaissance.
    @Test
    void uneCleEstAccepteeSansPreuve() {
        organisateur.publierCle("carole", Elgamal.keyGen(GROUPE).publique());

        assertTrue(organisateur.aUneClePubliee("carole"));
    }

    @Test
    void leResultatNEstAccepteQueDuScrutateurDuReferendumClos() {
        HorlogeControle horloge = new HorlogeControle(Instant.now());
        Organisateur avecHorloge = new Organisateur(GROUPE, (id, agregat) -> {}, horloge);
        avecHorloge.publierCle("carole", Elgamal.keyGen(GROUPE).publique());
        Instant fin = horloge.instant().plusSeconds(60);
        Referundum referundum = avecHorloge.lancer(QUESTION, fin, "carole");
        referundum.deposer("alice", Elgamal.encrypt(GROUPE, referundum.cle(), 1));

        assertThrows(IllegalStateException.class, () -> avecHorloge.publierResultat(referundum.id(), "carole", 1));
        horloge.regleHorloge(fin.plusSeconds(1));
        assertThrows(IllegalArgumentException.class, () -> avecHorloge.publierResultat(referundum.id(), "david", 1));
        assertThrows(IllegalArgumentException.class, () -> avecHorloge.publierResultat("inconnu", "carole", 1));
        assertThrows(IllegalArgumentException.class, () -> avecHorloge.publierResultat(referundum.id(), "carole", 2));

        avecHorloge.publierResultat(referundum.id(), "carole", 1);

        assertEquals(Optional.of(new Referundum.Resultat(1, 0, 1)), referundum.resultat());
        assertThrows(IllegalStateException.class, () -> avecHorloge.publierResultat(referundum.id(), "carole", 0));
    }

    private static CompletableFuture<Chiffre> attente(Map<String, CompletableFuture<Chiffre>> agregats, String id) {
        return agregats.computeIfAbsent(id, cle -> new CompletableFuture<>());
    }

    private static int depouiller(Chiffre agregat, PaireDeCles cle, int borne) throws DechiffrementImpossibleException {
        return Elgamal.decrypt(GROUPE, agregat, cle.secrete(), borne);
    }
}
