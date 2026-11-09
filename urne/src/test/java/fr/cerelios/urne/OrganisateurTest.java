package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves;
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

    private void publierUnePart(String scrutateur) {
        Parts.publier(organisateur, scrutateur, Elgamal.keyGen(GROUPE));
    }

    // Critère d'acceptation 1 d'US-05 : le vote est ouvert et les scrutateurs désignés le dépouillent ensemble.
    @Test
    void uneFoisLesClesPublieesLeReferendumEstOuvertEtDepouillableParSesScrutateurs()
            throws DechiffrementImpossibleException {
        CompletableFuture<Chiffre> sollicitation = new CompletableFuture<>();
        Organisateur avecDepouillement = new Organisateur(GROUPE, (id, agregat) -> sollicitation.complete(agregat));
        PaireDeCles carole = Elgamal.keyGen(GROUPE);
        PaireDeCles david = Elgamal.keyGen(GROUPE);
        Parts.publier(avecDepouillement, "carole", carole);
        Parts.publier(avecDepouillement, "david", david);

        Referundum referundum =
                avecDepouillement.lancer(QUESTION, Instant.now().plusMillis(500), Set.of("carole", "david"));
        referundum.deposer("alice", Elgamal.encrypt(GROUPE, referundum.cle(), 1));

        Chiffre agregat = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> sollicitation.get());
        List<BigInteger> partiels = List.of(
                Elgamal.dechiffrementPartiel(GROUPE, agregat, carole.secrete()),
                Elgamal.dechiffrementPartiel(GROUPE, agregat, david.secrete()));
        assertEquals(1, Elgamal.decrypt(GROUPE, agregat, partiels, 1));
    }

    // Critère d'acceptation 2 d'US-05.
    @Test
    void chaqueReferendumASonIdentifiantEtSaPropreCle() {
        publierUnePart("carole");
        Referundum premier = organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of("carole"));
        publierUnePart("carole");
        Referundum second = organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of("carole"));

        assertNotEquals(premier.id(), second.id());
        assertNotEquals(premier.empreinteCle(), second.empreinteCle());
        assertEquals(Optional.of(premier), organisateur.referundum(premier.id()));
        assertEquals(Optional.of(second), organisateur.referundum(second.id()));
    }

    @Test
    void unePartNeSertQuAUnSeulReferendum() {
        publierUnePart("carole");
        organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of("carole"));

        assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of("carole")));
    }

    // Critère d'acceptation 3 d'US-05.
    @Test
    void unScrutateurSansClePublieeFaitRefuserLeLancement() {
        publierUnePart("carole");

        IllegalArgumentException refus = assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of("carole", "david")));

        assertEquals("Clé non publiée par : david", refus.getMessage());
    }

    @Test
    void sansScrutateurLeLancementEstRefuse() {
        assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of()));
    }

    // Critère d'acceptation 4 d'US-05 : la saisie est redemandée, les parts restent disponibles.
    @Test
    void apresUneDateDeFinRefuseeLaSaisiePeutEtreCorrigee() {
        publierUnePart("carole");

        assertThrows(
                IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, Instant.now().minusSeconds(1), Set.of("carole")));

        Referundum referundum = organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of("carole"));
        assertTrue(organisateur.referundum(referundum.id()).isPresent());
    }

    // Critère d'acceptation 1 d'US-06 : bulletins, émargements et résultats restent séparés.
    @Test
    void unReferendumTermineEtUnNouveauCoexistentSeparement() throws DechiffrementImpossibleException {
        Map<String, CompletableFuture<Chiffre>> agregats = new ConcurrentHashMap<>();
        Organisateur plusieurs =
                new Organisateur(GROUPE, (id, agregat) -> attente(agregats, id).complete(agregat));

        PaireDeCles premiereCle = Elgamal.keyGen(GROUPE);
        Parts.publier(plusieurs, "carole", premiereCle);
        Referundum premier = plusieurs.lancer(QUESTION, Instant.now().plusMillis(500), Set.of("carole"));
        premier.deposer("alice", Elgamal.encrypt(GROUPE, premier.cle(), 1));
        Chiffre agregatPremier =
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> attente(agregats, premier.id()).get());
        assertTrue(premier.verifFini());

        PaireDeCles secondeCle = Elgamal.keyGen(GROUPE);
        Parts.publier(plusieurs, "carole", secondeCle);
        Referundum second = plusieurs.lancer(QUESTION, Instant.now().plusMillis(500), Set.of("carole"));
        // Alice a voté au premier référendum, pas au second : son émargement ne la bloque pas.
        second.deposer("alice", Elgamal.encrypt(GROUPE, second.cle(), 0));
        second.deposer("bob", Elgamal.encrypt(GROUPE, second.cle(), 0));
        Chiffre agregatSecond =
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> attente(agregats, second.id()).get());

        assertEquals(Optional.of(premier), plusieurs.referundum(premier.id()));
        assertEquals(Optional.of(second), plusieurs.referundum(second.id()));
        assertEquals(1, premier.bulletins().size());
        assertEquals(2, second.bulletins().size());
        assertEquals(1, depouiller(agregatPremier, premiereCle, 1));
        assertEquals(0, depouiller(agregatSecond, secondeCle, 2));
    }

    @Test
    void unePartInvalideEstRefusee() {
        assertThrows(IllegalArgumentException.class, () ->
                organisateur.publierPart("carole", BigInteger.ONE, Parts.preuve(Elgamal.keyGen(GROUPE), "carole")));
    }

    // Critère d'acceptation 2 d'US-03 : l'urne refuse une clé sans preuve valide.
    @Test
    void unePartSansPreuveDeSaCleSecreteEstRefusee() {
        PaireDeCles carole = Elgamal.keyGen(GROUPE);
        // Preuve faite avec une autre clé secrète : carole ne prouve pas connaître celle de sa part.
        Preuves.PreuveSchnorr preuveDUneAutreCle = Parts.preuve(Elgamal.keyGen(GROUPE), "carole");

        IllegalArgumentException refus = assertThrows(IllegalArgumentException.class,
                () -> organisateur.publierPart("carole", carole.publique(), preuveDUneAutreCle));
        assertEquals("Preuve de connaissance de la clé secrète invalide", refus.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> organisateur.lancer(QUESTION, DANS_UNE_HEURE, Set.of("carole")));
    }

    @Test
    void unePreuveFaitePourUnAutreScrutateurEstRefusee() {
        PaireDeCles part = Elgamal.keyGen(GROUPE);

        assertThrows(IllegalArgumentException.class,
                () -> organisateur.publierPart("carole", part.publique(), Parts.preuve(part, "david")));
    }

    private static CompletableFuture<Chiffre> attente(Map<String, CompletableFuture<Chiffre>> agregats, String id) {
        return agregats.computeIfAbsent(id, cle -> new CompletableFuture<>());
    }

    private static int depouiller(Chiffre agregat, PaireDeCles cle, int borne) throws DechiffrementImpossibleException {
        BigInteger partiel = Elgamal.dechiffrementPartiel(GROUPE, agregat, cle.secrete());
        return Elgamal.decrypt(GROUPE, agregat, List.of(partiel), borne);
    }
}
