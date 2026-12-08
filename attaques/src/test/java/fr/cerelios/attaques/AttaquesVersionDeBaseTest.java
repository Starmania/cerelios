package fr.cerelios.attaques;

import static fr.cerelios.attaques.Banc.GROUPE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.cerelios.crypto.DechiffrementImpossibleException;
import fr.cerelios.crypto.Elgamal;
import fr.cerelios.crypto.Elgamal.Chiffre;
import fr.cerelios.protocole.messages.ReponseDechiffrement;
import fr.cerelios.protocole.messages.ReponseDepot;
import fr.cerelios.urne.Referundum;
import fr.cerelios.urne.Referundum.Resultat;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Les attaques de la version de base, telles qu'elles réussissent aujourd'hui. Chaque test décrit
 * ce que l'attaquant obtient ; quand la parade sera en place, il devra échouer, et son assertion
 * sera inversée. Les fiches sont dans {@code docs/attaques.md}.
 */
class AttaquesVersionDeBaseTest {

    // A1 : un bulletin qui vaut 50 voix.
    @Test
    void a1UnBulletinChiffrantCinquanteCompteCinquanteVoix() throws Exception {
        Banc banc = new Banc();
        // Préparés avant le lancement : le vote ne dure que quelques secondes.
        List<Chiffre> honnetes = new ArrayList<>();
        for (int i = 0; i < 59; i++) {
            honnetes.add(Elgamal.encrypt(GROUPE, banc.clesScrutateur.publique(), 0));
        }
        Chiffre truque = A1BulletinTruque.chiffrer(GROUPE, banc.clesScrutateur.publique(), 50);
        Referundum referundum = banc.lancer();
        for (int i = 0; i < honnetes.size(); i++) {
            referundum.deposer("electeur" + i, honnetes.get(i));
        }

        ReponseDepot depot = banc.deposerCommeAttaquant(referundum, truque);
        assertTrue(depot.getAccepte(), "L'urne accepte le bulletin truqué : " + depot.getErreur());
        Banc.attendreLaCloture(referundum);
        assertTrue(banc.depouillerHonnetement(referundum, 1).getAccepte());

        // 59 électeurs ont voté Non, un seul a voté : Oui l'emporte par 50 voix contre 10.
        assertEquals(Optional.of(new Resultat(60, 10, 50)), referundum.resultat());
    }

    // A7 : recopier le bulletin d'un autre, même si l'urne refuse les copies exactes.
    @Test
    void a7UnBulletinRecopieEtRemaquilleCompteDeuxFois() throws Exception {
        Banc banc = new Banc();
        Referundum referundum = banc.lancer();
        Chiffre alice = banc.voter(referundum, "alice", 1);
        banc.voter(referundum, "bob", 0);
        banc.voter(referundum, "carole", 0);

        // La copie exacte est refusée par l'urne…
        assertEquals("Bulletin déjà présent dans l'urne", banc.deposerCommeAttaquant(referundum, alice).getErreur());
        // … mais pas le même chiffré multiplié par un chiffré de 0.
        Chiffre copie = A7CopieDeBulletin.recopier(GROUPE, referundum.cle(), alice);
        assertNotEquals(alice.empreinte(), copie.empreinte());
        assertTrue(banc.deposerCommeAttaquant(referundum, copie).getAccepte());

        Banc.attendreLaCloture(referundum);
        banc.depouillerHonnetement(referundum, 1);
        // Un Oui contre deux Non : Non aurait dû l'emporter. Le vote d'alice compte deux fois : égalité.
        assertEquals(Optional.of(new Resultat(4, 2, 2)), referundum.resultat());
    }

    // A8 : rejouer un bulletin d'un référendum précédent.
    @Test
    void a8UnBulletinDUnReferendumPrecedentEstAccepte() throws Exception {
        Banc banc = new Banc();
        Referundum precedent = banc.lancer();
        Chiffre ancien = banc.voter(precedent, "alice", 1);
        Banc.attendreLaCloture(precedent);
        // La liste des bulletins d'un référendum clos est publique : l'attaquant y prend celui d'alice.
        assertTrue(precedent.bulletins().contains(ancien));

        // Nouveau référendum, nouvelle clé.
        Elgamal.PaireDeCles nouvelleCle = Elgamal.keyGen(GROUPE);
        Referundum nouveau = banc.lancer(nouvelleCle.publique());
        banc.voter(nouveau, "bob", 1);

        ReponseDepot depot = banc.deposerCommeAttaquant(nouveau, ancien);
        assertTrue(depot.getAccepte(), "L'urne accepte un bulletin d'un autre référendum : " + depot.getErreur());

        // Chiffré avec une autre clé, il fausse l'agrégat : plus aucune somme ne correspond, et le
        // scrutateur ne peut plus dépouiller. Un seul bulletin rejoué bloque le résultat.
        Banc.attendreLaCloture(nouveau);
        Chiffre agregat = nouveau.agregat().orElseThrow();
        assertThrows(DechiffrementImpossibleException.class,
                () -> Elgamal.decrypt(GROUPE, agregat, nouvelleCle.secrete(), 2));
        // Témoin : sans le bulletin rejoué, le même calcul donne bien le Oui de bob.
        Chiffre sansLeRejeu = nouveau.bulletins().stream().filter(b -> !b.equals(ancien)).findFirst().orElseThrow();
        assertEquals(1, Elgamal.decrypt(GROUPE, sansLeRejeu, nouvelleCle.secrete(), 1));
    }

    // A8, variante : avec la même clé, le bulletin rejoué compte comme un vote.
    @Test
    void a8AvecLaMemeCleLeBulletinRejoueCompteCommeUnVote() throws Exception {
        Banc banc = new Banc();
        Referundum precedent = banc.lancer();
        Chiffre ancien = banc.voter(precedent, "alice", 1);
        Banc.attendreLaCloture(precedent);

        // Rien n'empêche un scrutateur de publier de nouveau la même clé publique.
        Referundum nouveau = banc.lancer();
        banc.voter(nouveau, "bob", 0);
        assertTrue(banc.deposerCommeAttaquant(nouveau, ancien).getAccepte());

        Banc.attendreLaCloture(nouveau);
        banc.depouillerHonnetement(nouveau, 1);
        // Le Oui d'alice, donné au référendum précédent, compte dans celui-ci.
        assertEquals(Optional.of(new Resultat(2, 1, 1)), nouveau.resultat());
    }

    // A6 : l'urne vote pour les abstentionnistes juste avant la fin du vote.
    @Test
    void a6LUrneVotePourCeuxQuiNOntPasVote() throws Exception {
        Banc banc = new Banc();
        List<String> inscrits = List.of("alice", "bob", "carole", "david", "eve");
        Referundum referundum = banc.lancer();
        banc.voter(referundum, "alice", 0);
        banc.voter(referundum, "bob", 0);
        banc.voter(referundum, "carole", 1);
        // david et eve ne votent pas. Juste avant la date de fin, l'urne vote Oui à leur place.

        List<String> usurpes = A6UrneQuiVotePourLesAbstentionnistes.voter(GROUPE, referundum, inscrits, 1);

        assertEquals(List.of("david", "eve"), usurpes);
        Banc.attendreLaCloture(referundum);
        assertTrue(banc.depouillerHonnetement(referundum, 1).getAccepte());
        // Deux Non contre un Oui sont devenus trois Oui contre deux Non.
        assertEquals(Optional.of(new Resultat(5, 2, 3)), referundum.resultat());
        // Rien ne trahit l'ajout : chaque bulletin correspond à un électeur émargé.
        assertTrue(inscrits.stream().allMatch(referundum::aEmarge));
    }

    // A3 : l'urne fait déchiffrer un bulletin isolé au lieu de l'agrégat.
    @Test
    void a3LUrneApprendLeVoteDUnElecteurSansQueLeScrutateurSenApercoive() throws Exception {
        A3UrneMalveillante[] urne = new A3UrneMalveillante[1];
        Banc banc = new Banc(b -> urne[0] = new A3UrneMalveillante(b.authentification, b.organisateur));
        Referundum referundum = banc.lancer();
        Chiffre alice = banc.voter(referundum, "alice", 1);
        banc.voter(referundum, "bob", 0);
        banc.voter(referundum, "carole", 0);
        Banc.attendreLaCloture(referundum);

        urne[0].viser(alice);
        ReponseDechiffrement reponse = banc.depouillerHonnetement(referundum, 2);

        // L'urne connaît le vote d'alice…
        assertEquals(Optional.of(1), urne[0].voteAppris());
        // … et le résultat publié est juste : pour le scrutateur, une simple erreur passagère.
        assertTrue(reponse.getAccepte());
        assertEquals(Optional.of(new Resultat(3, 2, 1)), referundum.resultat());
    }

    // A5 : le scrutateur publie le résultat de son choix.
    @Test
    void a5LeScrutateurFaitPublierLeResultatQuIlVeut() throws Exception {
        Banc banc = new Banc();
        Referundum referundum = banc.lancer();
        banc.voter(referundum, "alice", 0);
        banc.voter(referundum, "bob", 0);
        banc.voter(referundum, "carole", 1);
        Banc.attendreLaCloture(referundum);

        ReponseDechiffrement reponse = banc.envoyer(A5ScrutateurMalhonnete.resultatChoisi(
                Banc.SCRUTATEUR, Banc.MDP_SCRUTATEUR, referundum.id(), 3)).getReponseDechiffrement();

        assertTrue(reponse.getAccepte());
        // Deux Non et un Oui sont devenus trois Oui. La seule limite : pas plus de voix que de bulletins.
        assertEquals(Optional.of(new Resultat(3, 0, 3)), referundum.resultat());
    }
}
