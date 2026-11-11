package fr.cerelios.urne;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.crypto.Elgamal.PaireDeCles;
import fr.cerelios.crypto.Groupe;
import fr.cerelios.crypto.Preuves.PreuveSchnorr;
import fr.cerelios.protocole.messages.DemandeConnexion;
import fr.cerelios.protocole.messages.DemandeDepot;
import fr.cerelios.protocole.messages.DemandeLancement;
import fr.cerelios.protocole.messages.DemandeListeReferendums;
import fr.cerelios.protocole.messages.DemandePublicationCle;
import fr.cerelios.protocole.messages.DemandeResultat;
import fr.cerelios.protocole.messages.Message;
import fr.cerelios.protocole.messages.ReponseConnexion;
import fr.cerelios.protocole.messages.ReponseDepot;
import fr.cerelios.protocole.messages.ReponseLancement;
import fr.cerelios.protocole.messages.ReferendumOuvert;
import fr.cerelios.protocole.messages.ReponsePublicationCle;
import fr.cerelios.protocole.messages.ReponseResultat;
import fr.cerelios.protocole.messages.RoleCompte;
import fr.cerelios.protocole.messages.TestDemande;
import fr.cerelios.urne.Referundum.Question;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ServeurUrneTest {

    private static final Groupe GROUPE = Groupe.RFC_3526;
    private static final long DANS_UNE_HEURE = Instant.now().getEpochSecond() + 3600;

    private static final Question QUESTION = new Question("Faut-il ouvrir le samedi ?", List.of("Non", "Oui"));

    private static Authentification authentification;
    private static Organisateur organisateur;
    private static ServeurUrne serveur;

    @BeforeAll
    static void inscrireLesComptes() {
        authentification = new Authentification();
        authentification.inscrire("carole", "s3cret", Set.of(Role.ELECTEUR, Role.SCRUTATEUR));
        authentification.inscrire("alice", "adm1n", Set.of(Role.ADMINISTRATEUR));
        authentification.inscrire("bob", "b0b", Set.of(Role.ELECTEUR));
        organisateur = new Organisateur(GROUPE, (id, agregat) -> {});
        serveur = new ServeurUrne(0, authentification, organisateur);
    }

    @Test
    void desIdentifiantsCorrectsSontAcceptesAvecLesRolesDuCompte() {
        ReponseConnexion reponse = serveur.traiterMessage(demande("carole", "s3cret")).getReponseConnexion();

        assertTrue(reponse.getAcceptee());
        assertEquals(Set.of(RoleCompte.ROLE_ELECTEUR, RoleCompte.ROLE_SCRUTATEUR), Set.copyOf(reponse.getRolesList()));
    }

    @Test
    void unMotDePasseIncorrectEstRefuseSansRole() {
        ReponseConnexion reponse = serveur.traiterMessage(demande("carole", "S3cret")).getReponseConnexion();

        assertFalse(reponse.getAcceptee());
        assertEquals(0, reponse.getRolesCount());
    }

    @Test
    void unMessageQuiNEstPasUneDemandeDeConnexionNAPasDeReponse() {
        Message autre = Message.newBuilder().setDemandeCle(TestDemande.getDefaultInstance()).build();

        assertNull(serveur.traiterMessage(autre));
    }

    // Critère « serveur de login » d'US-01 : la demande et la réponse passent par une vraie socket.
    @Test
    void laConnexionPasseParLeReseau() throws Exception {
        try (ServerSocket ecoute = new ServerSocket(0)) {
            Thread coteServeur = new Thread(() -> {
                try {
                    serveur.traiterClient(ecoute.accept());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            coteServeur.start();

            Message reponse;
            try (Socket client = new Socket("localhost", ecoute.getLocalPort())) {
                demande("carole", "s3cret").writeDelimitedTo(client.getOutputStream());
                reponse = Message.parseDelimitedFrom(client.getInputStream());
            }
            coteServeur.join(5_000);

            assertTrue(reponse.getReponseConnexion().getAcceptee());
        }
    }

    // Critère d'acceptation 1 d'US-05 : le vote est ouvert et l'empreinte de sa clé revient à l'administrateur.
    @Test
    void unAdministrateurLanceUnReferendumQuandLesClesSontPubliees() {
        assertTrue(publier("carole", "s3cret", Elgamal.keyGen(GROUPE)).getAcceptee());

        ReponseLancement reponse = lancer("alice", "adm1n", DANS_UNE_HEURE, "carole");

        assertTrue(reponse.getAccepte());
        assertEquals("", reponse.getErreur());
        Referundum referundum = organisateur.referundum(reponse.getIdReferendum()).orElseThrow();
        assertEquals(referundum.empreinteCle(), reponse.getEmpreinteCle());
        assertEquals(List.of("Non", "Oui"), referundum.question().reponses());
        referundum.deposer("bob", Elgamal.encrypt(GROUPE, referundum.cle(), 1));
    }

    // Critère d'acceptation 5 d'US-05.
    @Test
    void uneQuestionSansExactementDeuxReponsesEstRefusee() {
        publier("carole", "s3cret", Elgamal.keyGen(GROUPE));

        ReponseLancement reponse = lancer("alice", "adm1n", DANS_UNE_HEURE, "carole", List.of("Oui", "Non", "Blanc"));

        assertFalse(reponse.getAccepte());
        assertEquals("Il faut exactement deux réponses, différentes et non vides", reponse.getErreur());
    }

    @Test
    void seulUnAdministrateurPeutLancerUnReferendum() {
        publier("carole", "s3cret", Elgamal.keyGen(GROUPE));

        for (ReponseLancement reponse :
                List.of(
                        lancer("carole", "s3cret", DANS_UNE_HEURE, "carole"),
                        lancer("alice", "faux", DANS_UNE_HEURE, "carole"))) {
            assertFalse(reponse.getAccepte());
            assertEquals("Compte non autorisé", reponse.getErreur());
        }
    }

    @Test
    void seulUnScrutateurPeutPublierUneCle() {
        PaireDeCles part = Elgamal.keyGen(GROUPE);

        for (ReponsePublicationCle reponse :
                List.of(publier("alice", "adm1n", part), publier("carole", "faux", part))) {
            assertFalse(reponse.getAcceptee());
            assertEquals("Compte non autorisé", reponse.getErreur());
        }
    }

    @Test
    void uneCleInvalideEstRefuseeAvecSaRaison() {
        ReponsePublicationCle reponse =
                publier("carole", "s3cret", BigInteger.ONE, Parts.preuve(Elgamal.keyGen(GROUPE), "carole"));

        assertFalse(reponse.getAcceptee());
        assertFalse(reponse.getErreur().isEmpty());
    }

    // Critère d'acceptation 2 d'US-03, à travers le protocole : une part envoyée sans preuve est refusée.
    @Test
    void unePartSansPreuveEstRefuseeAvecSaRaison() {
        DemandePublicationCle sansPreuve = DemandePublicationCle.newBuilder()
                .setIdentifiant("carole")
                .setMotDePasse("s3cret")
                .setPartPublique(ByteString.copyFrom(Elgamal.keyGen(GROUPE).publique().toByteArray()))
                .build();

        ReponsePublicationCle reponse = serveur.traiterMessage(
                Message.newBuilder().setDemandePublicationCle(sansPreuve).build()).getReponsePublicationCle();

        assertFalse(reponse.getAcceptee());
        assertEquals("Preuve de connaissance de la clé secrète invalide", reponse.getErreur());
    }

    // Critère d'acceptation 3 d'US-05 : l'administrateur apprend qui n'a pas publié sa clé.
    @Test
    void unLancementRefuseDonneSaRaison() {
        ReponseLancement reponse = lancer("alice", "adm1n", DANS_UNE_HEURE, "david");

        assertFalse(reponse.getAccepte());
        assertEquals("Clé non publiée par : david", reponse.getErreur());
    }

    // Critère d'acceptation 4 d'US-05 : la saisie refusée peut être corrigée puis renvoyée.
    @Test
    void uneDateDeFinPasseeEstRefuseeEtLaSaisiePeutEtreCorrigee() {
        publier("carole", "s3cret", Elgamal.keyGen(GROUPE));

        ReponseLancement refus = lancer("alice", "adm1n", Instant.now().getEpochSecond() - 1, "carole");

        assertFalse(refus.getAccepte());
        assertEquals("La date de fin est déjà passée", refus.getErreur());
        assertTrue(lancer("alice", "adm1n", DANS_UNE_HEURE, "carole").getAccepte());
    }

    // Critère d'acceptation 1 d'US-10.
    @Test
    void unBulletinApresLaClotureEstRefuseAvecUnMessage() {
        Instant maintenant = Instant.now();
        HorlogeControle horloge = new HorlogeControle(maintenant);
        Organisateur organisateurTest = new Organisateur(GROUPE, (id, agregat) -> {}, horloge);
        ServeurUrne serveurTest = new ServeurUrne(0, authentification, organisateurTest);
        Parts.publier(organisateurTest, "carole", Elgamal.keyGen(GROUPE));
        Instant fin = maintenant.plusSeconds(60);
        Referundum referundum = organisateurTest.lancer(QUESTION, fin, Set.of("carole"));
        horloge.regleHorloge(fin.plusSeconds(1));

        Chiffre bulletin = Elgamal.encrypt(GROUPE, referundum.cle(), 1);
        ReponseDepot reponse = deposer(serveurTest, "carole", "s3cret", referundum.id(), bulletin);

        assertFalse(reponse.getAccepte());
        assertEquals("Référendum clos : bulletin refusé", reponse.getErreur());
        assertEquals("", reponse.getRecu());
        assertEquals(List.of(), referundum.bulletins());
        assertTrue(referundum.agregat().isEmpty());
    }

    @Test
    void unBulletinATempsDonneUnRecuEtUnSecondEstRefuse() {
        Referundum referundum = unReferendumOuvert();
        Chiffre bulletin = Elgamal.encrypt(GROUPE, referundum.cle(), 1);

        ReponseDepot premier = deposer(serveur, "carole", "s3cret", referundum.id(), bulletin);
        ReponseDepot second = deposer(
                serveur, "carole", "s3cret", referundum.id(), Elgamal.encrypt(GROUPE, referundum.cle(), 0));

        assertTrue(premier.getAccepte());
        assertEquals(bulletin.empreinte(), premier.getRecu());
        assertFalse(second.getAccepte());
        assertEquals("Électeur déjà émargé, bulletin refusé : carole", second.getErreur());
    }

    @Test
    void seulUnElecteurPeutDeposerSurUnReferendumConnu() {
        Referundum referundum = unReferendumOuvert();
        Chiffre bulletin = Elgamal.encrypt(GROUPE, referundum.cle(), 1);

        assertEquals("Compte non autorisé", deposer(serveur, "alice", "adm1n", referundum.id(), bulletin).getErreur());
        assertEquals("Référendum inconnu", deposer(serveur, "carole", "s3cret", "inconnu", bulletin).getErreur());
    }

    // Des bulletins déposés en même temps par le réseau sont tous enregistrés, sans perte ni doublon.
    @Test
    void desDepotsEnParallelePassentTousParLeServeur() throws Exception {
        int nombre = 8;
        Instant maintenant = Instant.now();
        HorlogeControle horloge = new HorlogeControle(maintenant);
        Organisateur organisateurTest = new Organisateur(GROUPE, (id, agregat) -> {}, horloge);
        ServeurUrne serveurTest = new ServeurUrne(0, authentification, organisateurTest);
        Parts.publier(organisateurTest, "carole", Elgamal.keyGen(GROUPE));
        Instant fin = maintenant.plusSeconds(60);
        Referundum referundum = organisateurTest.lancer(QUESTION, fin, Set.of("carole"));

        // nombre fils de dépôt + le fil du test : personne ne part avant que tous soient prêts.
        CyclicBarrier depart = new CyclicBarrier(nombre + 1);
        List<Callable<ReponseDepot>> depots = new ArrayList<>();
        for (int i = 0; i < nombre; i++) {
            String electeur = "votant" + i;
            authentification.inscrire(electeur, "v0te", Set.of(Role.ELECTEUR));
            Chiffre bulletin = Elgamal.encrypt(GROUPE, referundum.cle(), i % 2);
            depots.add(() -> {
                depart.await();
                return deposer(serveurTest, electeur, "v0te", referundum.id(), bulletin);
            });
        }

        List<String> recus = new ArrayList<>();
        try (ExecutorService fils = Executors.newFixedThreadPool(nombre)) {
            List<Future<ReponseDepot>> resultats = depots.stream().map(fils::submit).toList();
            // Délai : si un fil ne démarre pas, le test échoue au lieu de bloquer.
            depart.await(5, TimeUnit.SECONDS);
            for (Future<ReponseDepot> resultat : resultats) {
                ReponseDepot reponse = resultat.get();
                assertTrue(reponse.getAccepte(), reponse.getErreur());
                recus.add(reponse.getRecu());
            }
        }

        assertEquals(nombre, Set.copyOf(recus).size(), "Chaque bulletin doit avoir son propre reçu");
        horloge.regleHorloge(fin.plusSeconds(1));
        assertEquals(nombre, referundum.bulletins().size(), "Aucun bulletin ne doit être perdu ni dupliqué");
    }

    // Critère d'acceptation 1 d'US-19.
    @Test
    void unResultatPublieDonneLesVoixEtLaReponseMajoritaire() throws DechiffrementImpossibleException {
        ReponseResultat reponse = consulterApresVote(1, 0, 1);

        assertTrue(reponse.getDisponible());
        assertEquals(QUESTION.intitule(), reponse.getQuestion());
        assertEquals(3, reponse.getNombreBulletins());
        assertEquals(QUESTION.reponses(), reponse.getReponsesList());
        assertEquals(List.of(1, 2), reponse.getVoixList());
        assertEquals("Oui", reponse.getReponseMajoritaire());
        assertEquals("« Oui » obtient la majorité absolue.", reponse.getMessage());
    }

    // Critère d'acceptation 2 d'US-19.
    @Test
    void uneEgaliteAnnonceQuUnNouveauReferendumDoitEtreLance() throws DechiffrementImpossibleException {
        ReponseResultat reponse = consulterApresVote(1, 0);

        assertTrue(reponse.getDisponible());
        assertEquals(List.of(1, 1), reponse.getVoixList());
        assertEquals("", reponse.getReponseMajoritaire());
        assertEquals("Aucune réponse n'a la majorité absolue : un nouveau référendum doit être lancé.",
            reponse.getMessage());
    }

    @Test
    void unResultatNonPublieOuUnReferendumInconnuEstRefuse() {
        Referundum referundum = unReferendumOuvert();

        assertEquals("Le résultat n'est pas encore publié", consulter(serveur, referundum.id()).getErreur());
        assertEquals("Référendum inconnu", consulter(serveur, "inconnu").getErreur());
    }

    /** Vote, clôt, publie le résultat avec la part du seul scrutateur, puis le consulte par le serveur. */
    private static ReponseResultat consulterApresVote(int... votes) throws DechiffrementImpossibleException {
        Instant maintenant = Instant.now();
        HorlogeControle horloge = new HorlogeControle(maintenant);
        Organisateur organisateurTest = new Organisateur(GROUPE, (id, agregat) -> {}, horloge);
        ServeurUrne serveurTest = new ServeurUrne(0, authentification, organisateurTest);
        PaireDeCles scrutateur = Elgamal.keyGen(GROUPE);
        Parts.publier(organisateurTest, "carole", scrutateur);
        Instant fin = maintenant.plusSeconds(60);
        Referundum referundum = organisateurTest.lancer(QUESTION, fin, Set.of("carole"));
        for (int i = 0; i < votes.length; i++) {
            referundum.deposer("electeur" + i, Elgamal.encrypt(GROUPE, referundum.cle(), votes[i]));
        }
        horloge.regleHorloge(fin.plusSeconds(1));
        Chiffre agregat = referundum.agregat().orElseThrow();
        referundum.publierResultat(List.of(Elgamal.dechiffrementPartiel(GROUPE, agregat, scrutateur.secrete())));
        return consulter(serveurTest, referundum.id());
    }

    private static ReponseResultat consulter(ServeurUrne cible, String idReferendum) {
        DemandeResultat demande = DemandeResultat.newBuilder()
            .setIdentifiant("carole")
            .setMotDePasse("s3cret")
            .setIdReferendum(idReferendum)
            .build();
        return cible.traiterMessage(Message.newBuilder().setDemandeResultat(demande).build()).getReponseResultat();
    }

    // Critère 1 d'US-07 : après son vote, l'électeur ne se voit plus proposer le référendum.
    @Test
    void unReferendumVoteNEstPlusProposeALElecteur() {
        Referundum referundum = unReferendumOuvert();
        assertTrue(referendumsProposes("bob", "b0b").contains(referundum.id()));

        Chiffre bulletin = Elgamal.encrypt(GROUPE, referundum.cle(), 1);
        assertTrue(deposer(serveur, "bob", "b0b", referundum.id(), bulletin).getAccepte());

        assertFalse(referendumsProposes("bob", "b0b").contains(referundum.id()));
        // Les autres le voient toujours.
        assertTrue(referendumsProposes("carole", "s3cret").contains(referundum.id()));
    }

    /** Lance un référendum par les vrais messages, puis le retrouve par son identifiant. */
    private static Referundum unReferendumOuvert() {
        publier("carole", "s3cret", Elgamal.keyGen(GROUPE));
        ReponseLancement lancement = lancer("alice", "adm1n", DANS_UNE_HEURE, "carole");
        return organisateur.referundum(lancement.getIdReferendum()).orElseThrow();
    }

    /** Identifiants des référendums que l'urne propose à {@code identifiant}. */
    private static List<String> referendumsProposes(String identifiant, String motDePasse) {
        DemandeListeReferendums demande = DemandeListeReferendums.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeListeReferendums(demande).build())
                .getReponseListeReferendums().getReferendumsList().stream()
                .map(ReferendumOuvert::getId)
                .toList();
    }

    private static ReponseDepot deposer(
            ServeurUrne cible, String identifiant, String motDePasse, String idReferendum, Chiffre bulletin) {
        DemandeDepot demande = DemandeDepot.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setIdReferendum(idReferendum)
                .setU(ByteString.copyFrom(bulletin.u().toByteArray()))
                .setV(ByteString.copyFrom(bulletin.v().toByteArray()))
                .build();
        return cible.traiterMessage(Message.newBuilder().setDemandeDepot(demande).build()).getReponseDepot();
    }

    /** Publie la part de {@code paire} avec sa preuve, comme le client du scrutateur. */
    private static ReponsePublicationCle publier(String identifiant, String motDePasse, PaireDeCles paire) {
        return publier(identifiant, motDePasse, paire.publique(), Parts.preuve(paire, identifiant));
    }

    private static ReponsePublicationCle publier(
            String identifiant, String motDePasse, BigInteger part, PreuveSchnorr preuve) {
        DemandePublicationCle demande = DemandePublicationCle.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setPartPublique(ByteString.copyFrom(part.toByteArray()))
                .setPreuveDefi(ByteString.copyFrom(preuve.defi().toByteArray()))
                .setPreuveReponse(ByteString.copyFrom(preuve.reponse().toByteArray()))
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandePublicationCle(demande).build())
                .getReponsePublicationCle();
    }

    private static ReponseLancement lancer(String identifiant, String motDePasse, long dateFin, String scrutateur) {
        return lancer(identifiant, motDePasse, dateFin, scrutateur, List.of("Non", "Oui"));
    }

    private static ReponseLancement lancer(
            String identifiant, String motDePasse, long dateFin, String scrutateur, List<String> reponses) {
        DemandeLancement demande = DemandeLancement.newBuilder()
                .setIdentifiant(identifiant)
                .setMotDePasse(motDePasse)
                .setQuestion(QUESTION.intitule())
                .addAllReponses(reponses)
                .setDateFin(dateFin)
                .addScrutateurs(scrutateur)
                .build();
        return serveur.traiterMessage(Message.newBuilder().setDemandeLancement(demande).build())
                .getReponseLancement();
    }

    private static Message demande(String identifiant, String motDePasse) {
        DemandeConnexion demande =
                DemandeConnexion.newBuilder().setIdentifiant(identifiant).setMotDePasse(motDePasse).build();
        return Message.newBuilder().setDemandeConnexion(demande).build();
    }
}
