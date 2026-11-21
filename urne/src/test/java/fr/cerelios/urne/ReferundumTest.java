package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ReferundumTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final PaireDeCles CLES = Elgamal.keyGen(GROUPE);
    private static final Question QUESTION = new Question("Faut-il ouvrir le samedi ?", List.of("Non", "Oui"));

    Instant debut = Instant.parse("2026-10-09T10:15:30.00Z");
    Instant fin = debut.plusSeconds(5);

    HorlogeControle horloge = new HorlogeControle(debut);

    // Horloge réelle que l'on peut avancer ou reculer, comme celle d'un PC réajusté.
    class HorlogeReglable extends Clock {

        volatile Duration decalage = Duration.ZERO;

        public Instant instant() {
            return Instant.now().plus(decalage);
        }

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    // Agrégats reçus par les scrutateurs, un par sollicitation.
    List<Chiffre> sollicitations = new ArrayList<>();
    Referundum.Scrutateurs scrutateurs = (id, agregat) -> sollicitations.add(agregat);

    Referundum r = new Referundum(GROUPE, QUESTION, CLES.publique(), fin, scrutateurs, horloge);

    private static Chiffre vote(int choix) {
        return Elgamal.encrypt(GROUPE, CLES.publique(), choix);
    }

    private static Referundum.Scrutateurs vers(CompletableFuture<Chiffre> sollicitation) {
        return (id, agregat) -> sollicitation.complete(agregat);
    }

    private static int depouiller(Chiffre agregat, int borne) throws DechiffrementImpossibleException {
        return Elgamal.decrypt(GROUPE, agregat, CLES.secrete(), borne);
    }

    @Test
    void ReferundumPasFini() {
        assertFalse(r.verifFini());
        horloge.regleHorloge(fin.minusNanos(1));
        assertFalse(r.verifFini());
    }

    @Test
    void ReferundumFini() {
        horloge.regleHorloge(fin.plusSeconds(1));
        assertTrue(r.verifFini());
    }

    // Critère d'acceptation 1 d'US-15.
    @Test
    void aLaDateDeFinLUrnePublieLesBulletinsEtLAgregatPuisSolliciteLesScrutateurs()
            throws DechiffrementImpossibleException {
        List<Chiffre> votes = List.of(vote(1), vote(0), vote(1));
        for (int i = 0; i < votes.size(); i++) {
            r.deposer("electeur" + i, votes.get(i));
        }

        horloge.regleHorloge(fin.plusSeconds(1));

        assertThrows(IllegalStateException.class, () -> r.deposer("retardataire", vote(1)));
        assertEquals(Set.copyOf(votes), Set.copyOf(r.bulletins()));
        Chiffre agregat = r.agregat().orElseThrow();
        assertEquals(List.of(agregat), sollicitations);
        assertEquals(2, depouiller(agregat, votes.size()));
    }

    @Test
    void lesScrutateursNeSontSollicitesQuUneFois() {
        r.deposer("alice", vote(1));
        horloge.regleHorloge(fin.plusSeconds(1));

        r.verifFini();
        r.agregat();
        r.verifFini();

        assertEquals(1, sollicitations.size());
    }

    // Critère d'acceptation 3 d'US-15.
    @Test
    void sansBulletinLeReferendumEstClosSansSolliciterLesScrutateurs() {
        horloge.regleHorloge(fin.plusSeconds(1));

        assertTrue(r.verifFini());
        assertEquals(List.of(), r.bulletins());
        assertEquals(Optional.empty(), r.agregat());
        assertTrue(sollicitations.isEmpty());
    }

    // Critère d'acceptation 4 d'US-15 : parade à l'attaque A9.
    @Test
    void rienNEstPublieNiDechiffrableAvantLaCloture() {
        r.deposer("alice", vote(1));
        horloge.regleHorloge(fin);

        assertThrows(IllegalStateException.class, r::bulletins);
        assertThrows(IllegalStateException.class, r::agregat);
        assertTrue(sollicitations.isEmpty());
    }

    @Test
    void unBulletinHorsDuSousGroupeEstRefuse() {
        Chiffre invalide = new Chiffre(BigInteger.ZERO, BigInteger.ZERO);

        assertThrows(IllegalArgumentException.class, () -> r.deposer("alice", invalide));

        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(List.of(), r.bulletins());
    }

    // Critères d'acceptation 1 et 3 d'US-09 : un second bulletin est refusé, le premier reste le seul.
    @Test
    void unElecteurDejaEmargeNePeutNiRevoterNiChangerSonVote() {
        Chiffre premier = vote(1);
        r.deposer("alice", premier);

        assertThrows(DejaEmargeException.class, () -> r.deposer("alice", vote(0)));

        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(List.of(premier), r.bulletins());
    }

    // Critère d'acceptation 2 d'US-09 : un dépôt qui n'aboutit pas n'émarge pas l'électeur.
    @Test
    void apresUnDepotRefuseLElecteurPeutRecommencer() {
        Chiffre invalide = new Chiffre(BigInteger.ZERO, BigInteger.ZERO);
        assertThrows(IllegalArgumentException.class, () -> r.deposer("alice", invalide));

        Chiffre valide = vote(1);
        r.deposer("alice", valide);

        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(List.of(valide), r.bulletins());
    }

    // Avec 20 bulletins, retrouver l'ordre de dépôt par hasard a une chance sur 20! (environ 10^-18).
    @Test
    void lesBulletinsSontPubliesDansUnOrdreSansLienAvecLeDepot() {
        List<Chiffre> deposes = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Chiffre bulletin = vote(i % 2);
            r.deposer("electeur" + i, bulletin);
            deposes.add(bulletin);
        }

        horloge.regleHorloge(fin.plusSeconds(1));

        List<Chiffre> publies = r.bulletins();
        assertEquals(Set.copyOf(deposes), Set.copyOf(publies));
        assertNotEquals(deposes, publies);
    }

    @Test
    void unDepotSansIdentifiantEstRefuse() {
        assertThrows(NullPointerException.class, () -> r.deposer(null, vote(1)));
    }

    // Critère d'acceptation 2 d'US-05 : la clé propre à chaque référendum est vérifiée dans OrganisateurTest.
    @Test
    void chaqueReferendumASonIdentifiant() {
        Referundum autre = new Referundum(GROUPE, QUESTION, CLES.publique(), fin, scrutateurs, horloge);

        assertNotEquals(r.id(), autre.id());
    }

    // Critère d'acceptation 1 d'US-05 : l'empreinte affichée à l'administrateur.
    @Test
    void lEmpreinteEstLeSha256DeLaCle() {
        Referundum referundum = new Referundum(GROUPE, QUESTION, GROUPE.g(), fin, scrutateurs, horloge);

        assertEquals("dbc1b4c900ffe48d575b5da5c638040125f65db0fe3e24494b76ea986457d986", referundum.empreinteCle());
    }

    // Critère d'acceptation 4 d'US-05.
    @Test
    void uneDateDeFinDejaPasseeEstRefusee() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Referundum(GROUPE, QUESTION, CLES.publique(), debut, scrutateurs, horloge));
    }

    // Critère d'acceptation 5 d'US-05.
    @Test
    void uneQuestionAExactementDeuxReponses() {
        assertThrows(IllegalArgumentException.class, () -> new Question("Ouvrir ?", List.of("Oui")));
        assertThrows(IllegalArgumentException.class, () -> new Question("Ouvrir ?", List.of("Oui", "Non", "Blanc")));
        assertThrows(IllegalArgumentException.class, () -> new Question("Ouvrir ?", List.of("Oui", " ")));
        assertThrows(IllegalArgumentException.class, () -> new Question("Ouvrir ?", List.of("Oui", "Oui")));
        assertThrows(IllegalArgumentException.class, () -> new Question(" ", List.of("Oui", "Non")));
    }

    @Test
    void uneCleInvalideEstRefusee() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Referundum(GROUPE, QUESTION, BigInteger.ONE, fin, scrutateurs, horloge));
    }

    // Avec plusieurs référendums (US-06), les scrutateurs doivent savoir lequel ils dépouillent.
    @Test
    void lesScrutateursRecoiventLIdentifiantDuReferendum() {
        List<String> ids = new ArrayList<>();
        Referundum referundum =
                new Referundum(GROUPE, QUESTION, CLES.publique(), fin, (id, agregat) -> ids.add(id), horloge);
        referundum.deposer("alice", vote(1));
        horloge.regleHorloge(fin.plusSeconds(1));

        referundum.verifFini();

        assertEquals(List.of(referundum.id()), ids);
    }

    // La clôture a lieu à la date de fin sans que personne n'interroge l'urne.
    @Test
    void leReferendumSeClotSeulALaDateDeFin() {
        CompletableFuture<Chiffre> sollicitation = new CompletableFuture<>();
        Referundum reel =
                new Referundum(
                        GROUPE, QUESTION, CLES.publique(), Instant.now().plusMillis(200), vers(sollicitation));
        reel.deposer("alice", vote(1));

        Chiffre agregat = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> sollicitation.get());

        assertEquals(reel.agregat(), Optional.of(agregat));
    }

    @Test
    void desScrutateursLentsNeBloquentPasLUrne() throws InterruptedException {
        CountDownLatch sollicites = new CountDownLatch(1);
        CountDownLatch liberes = new CountDownLatch(1);
        Referundum lent =
                new Referundum(
                        GROUPE,
                        QUESTION,
                        CLES.publique(),
                        fin,
                        (id, agregat) -> {
                            sollicites.countDown();
                            try {
                                liberes.await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        },
                        horloge);
        lent.deposer("alice", vote(1));
        horloge.regleHorloge(fin.plusSeconds(1));

        Thread cloture = new Thread(lent::verifFini);
        cloture.start();
        try {
            sollicites.await();
            assertTimeoutPreemptively(
                    Duration.ofSeconds(1),
                    () -> {
                        assertTrue(lent.verifFini());
                        assertTrue(lent.agregat().isPresent());
                        assertThrows(IllegalStateException.class, () -> lent.deposer("bob", vote(1)));
                    });
        } finally {
            liberes.countDown();
            cloture.join();
        }
    }

    @Test
    void uneErreurDesScrutateursRemonteEtLeReferendumResteClos() {
        Referundum enPanne =
                new Referundum(
                        GROUPE,
                        QUESTION,
                        CLES.publique(),
                        fin,
                        (id, agregat) -> {
                            throw new IllegalStateException("scrutateurs injoignables");
                        },
                        horloge);
        enPanne.deposer("alice", vote(1));
        horloge.regleHorloge(fin.plusSeconds(1));

        assertThrows(IllegalStateException.class, enPanne::verifFini);
        assertTrue(enPanne.verifFini());
        assertTrue(enPanne.agregat().isPresent());
    }

    // Sans reprogrammation, la minuterie se déclencherait avant la date de fin et ne reviendrait plus.
    @Test
    void leReferendumSeClotSeulMemeSiLHorlogeEstReculee() {
        HorlogeReglable reglable = new HorlogeReglable();
        CompletableFuture<Chiffre> sollicitation = new CompletableFuture<>();
        Referundum recule =
                new Referundum(
                        GROUPE,
                        QUESTION,
                        CLES.publique(),
                        reglable.instant().plusMillis(200),
                        vers(sollicitation),
                        reglable);
        recule.deposer("alice", vote(1));
        recule.programmerCloture();

        reglable.decalage = Duration.ofMillis(-300);

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> sollicitation.get());
        assertTrue(recule.verifFini());
    }

    @Test
    void leRecuEstLEmpreinteDuBulletinEnregistre() {
        Chiffre bulletin = vote(1);

        String recu = r.deposer("alice", bulletin);

        assertEquals(bulletin.empreinte(), recu);
        horloge.regleHorloge(fin.plusSeconds(1));
        assertTrue(r.bulletins().stream().anyMatch(b -> b.empreinte().equals(recu)));
    }

    @Test
    void leRecuNeReveleRienDuVote() {
        assertNotEquals(r.deposer("alice", vote(1)), r.deposer("bob", vote(1)));
    }

    @Test
    void unBulletinRefuseNeDonnePasDeRecu() {
        Chiffre invalide = new Chiffre(BigInteger.ZERO, BigInteger.ZERO);
        assertThrows(IllegalArgumentException.class, () -> r.deposer("alice", invalide));

        horloge.regleHorloge(fin.plusSeconds(1));
        assertThrows(IllegalStateException.class, () -> r.deposer("alice", vote(1)));
        assertEquals(List.of(), r.bulletins());
    }

    @Test
    void unBulletinRefuseLaisseLElecteurVoter() {
        Chiffre invalide = new Chiffre(BigInteger.ZERO, BigInteger.ZERO);
        assertThrows(IllegalArgumentException.class, () -> r.deposer("alice", invalide));

        Chiffre bulletin = vote(1);
        assertEquals(bulletin.empreinte(), r.deposer("alice", bulletin));
    }

    @Test
    void unSecondBulletinDuMemeElecteurNeDonnePasDeRecu() {
        Chiffre premier = vote(1);
        r.deposer("alice", premier);

        assertThrows(DejaEmargeException.class, () -> r.deposer("alice", vote(0)));
        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(List.of(premier), r.bulletins());
    }

    @Test
    void unBulletinRecopieNeDonnePasDeRecu() {
        Chiffre bulletin = vote(1);
        r.deposer("alice", bulletin);

        assertThrows(IllegalArgumentException.class, () -> r.deposer("bob", bulletin));
        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(List.of(bulletin), r.bulletins());
    }

    @Test
    void desVotesDeposesEnParalleleSontTousEnregistresSansPerteNiDoublon() throws Exception {
        int nombre = 50;
        List<Callable<String>> depots = new ArrayList<>();
        CyclicBarrier depart = new CyclicBarrier(nombre + 1);
        for (int i = 0; i < nombre; i++) {
            String electeur = "electeur" + i;
            Chiffre bulletin = vote(i % 2);
            depots.add(() -> {
                depart.await();
                return r.deposer(electeur, bulletin);
            });
        }

        List<String> recus = new ArrayList<>();
        try (ExecutorService fils = Executors.newFixedThreadPool(nombre)) {
            List<Future<String>> resultats = depots.stream().map(fils::submit).toList();
            depart.await(5, TimeUnit.SECONDS);
            for (Future<String> resultat : resultats) {
                recus.add(resultat.get());
            }
        }

        assertEquals(nombre, Set.copyOf(recus).size(), "Chaque vote doit avoir son propre reçu");
        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(nombre, r.bulletins().size(), "Aucun bulletin ne doit être perdu ni dupliqué");
        assertEquals(nombre / 2, depouiller(r.agregat().orElseThrow(), nombre),
                "Le total doit compter chaque vote une fois");
    }

    @Test
    void unElecteurQuiVoteEnParalleleNEstEnregistreQuUneFois() throws Exception {
        int tentatives = 10;
        List<Callable<String>> depots = new ArrayList<>();
        CyclicBarrier depart = new CyclicBarrier(tentatives + 1);
        for (int i = 0; i < tentatives; i++) {
            Chiffre bulletin = vote(1);
            depots.add(() -> {
                depart.await();
                return r.deposer("alice", bulletin);
            });
        }

        int acceptes = 0;
        int refuses = 0;
        try (ExecutorService fils = Executors.newFixedThreadPool(tentatives)) {
            List<Future<String>> resultats = depots.stream().map(fils::submit).toList();
            depart.await(5, TimeUnit.SECONDS);
            for (Future<String> resultat : resultats) {
                try {
                    resultat.get();
                    acceptes++;
                } catch (ExecutionException e) {
                    assertInstanceOf(DejaEmargeException.class, e.getCause());
                    refuses++;
                }
            }
        }

        assertEquals(1, acceptes, "Un seul bulletin d'alice doit être accepté");
        assertEquals(tentatives - 1, refuses);
        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(1, r.bulletins().size());
    }

    // Critère d'acceptation 1 d'US-10.
    @Test
    void unBulletinTardifNEstNiEnregistreNiCompte() throws DechiffrementImpossibleException {
        Chiffre aTemps = vote(1);
        r.deposer("alice", aTemps);
        horloge.regleHorloge(fin.plusNanos(1));

        IllegalStateException refus = assertThrows(IllegalStateException.class, () -> r.deposer("bob", vote(1)));

        assertEquals("Référendum clos : bulletin refusé", refus.getMessage());
        assertEquals(List.of(aTemps), r.bulletins());
        assertEquals(aTemps, r.agregat().orElseThrow());
        assertEquals(1, depouiller(r.agregat().orElseThrow(), 2));
    }

    private void cloreEtPublier(int... votes) throws DechiffrementImpossibleException {
        for (int i = 0; i < votes.length; i++) {
            r.deposer("electeur" + i, vote(votes[i]));
        }
        horloge.regleHorloge(fin.plusNanos(1));
        Chiffre agregat = r.agregat().orElseThrow();
        r.publierResultat(depouiller(agregat, votes.length));
    }

    // Critère d'acceptation 1 d'US-19.
    @Test
    void uneReponseMajoritaireEstDesignee() throws DechiffrementImpossibleException {
        cloreEtPublier(1, 0, 1);

        assertEquals(new Referundum.Resultat(3, 1, 2), r.resultat().orElseThrow());
        assertEquals(Optional.of(1), r.resultat().orElseThrow().majorite());
        assertEquals(Optional.of(0), new Referundum.Resultat(3, 2, 1).majorite());
    }

    // Critère d'acceptation 2 d'US-19.
    @Test
    void uneEgaliteNeDesigneAucuneReponse() throws DechiffrementImpossibleException {
        cloreEtPublier(1, 0);

        assertEquals(new Referundum.Resultat(2, 1, 1), r.resultat().orElseThrow());
        assertTrue(r.resultat().orElseThrow().majorite().isEmpty());
    }

    @Test
    void sansBulletinLeResultatEstConnuALaCloture() {
        assertTrue(r.resultat().isEmpty());
        horloge.regleHorloge(fin.plusNanos(1));

        assertEquals(new Referundum.Resultat(0, 0, 0), r.resultat().orElseThrow());
        assertTrue(r.resultat().orElseThrow().majorite().isEmpty());
    }

    @Test
    void leResultatNeSePublieQuApresLaClotureEtUneSeuleFois() throws DechiffrementImpossibleException {
        assertThrows(IllegalStateException.class, () -> r.publierResultat(0));
        cloreEtPublier(1);

        assertThrows(IllegalStateException.class, () -> r.publierResultat(0));
    }

    @Test
    void unResultatQuiDepasseLeNombreDeBulletinsEstRefuse() {
        r.deposer("alice", vote(1));
        horloge.regleHorloge(fin.plusNanos(1));

        assertThrows(IllegalArgumentException.class, () -> r.publierResultat(2));
        assertThrows(IllegalArgumentException.class, () -> r.publierResultat(-1));
        assertTrue(r.resultat().isEmpty());
    }

}
