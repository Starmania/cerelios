# Attaques sur la version de base

La version de base suit le sujet : un seul scrutateur par référendum, des bulletins chiffrés avec Elgamal et additionnés par l'urne, aucune preuve. Ce document montre ce qu'un attaquant peut y faire. Nous n'avons pas encore implémenté de parade : nous voulons d'abord comprendre chaque problème, puis choisir avec vous celles qui seront réalisées.

Chaque attaque a un jeu d'essai qui **réussit** aujourd'hui, dans [`AttaquesVersionDeBaseTest`](../attaques/src/test/java/fr/cerelios/attaques/AttaquesVersionDeBaseTest.java) :

```sh
./mvnw -pl attaques -am test -Dtest=AttaquesVersionDeBaseTest -Dsurefire.failIfNoSpecifiedTests=false
```

Quand une parade sera en place, son test devra échouer, et son assertion sera inversée.

| #   | Attaque                                     | Attaquant      | Ce qu'il obtient                          |
| --- | ------------------------------------------- | -------------- | ----------------------------------------- |
| A1  | Un bulletin qui vaut 50 voix                | Un électeur    | Il décide seul du résultat                |
| A7  | Recopier le bulletin d'un autre             | Un électeur    | Le vote de la victime compte deux fois    |
| A8  | Rejouer un bulletin d'un ancien référendum  | Un électeur    | Le dépouillement est bloqué, ou le vote est faussé |
| A3  | Faire déchiffrer un bulletin isolé          | L'urne         | Le vote d'un électeur, en secret          |
| A5  | Publier un faux résultat                    | Le scrutateur  | Le résultat de son choix                  |

Rappel du calcul : un vote $m \in \{0, 1\}$ est chiffré en $(u, v) = (g^r, g^m \cdot y^r)$, où $y$ est la clé publique du référendum et $r$ un aléa. L'urne multiplie les bulletins entre eux, ce qui additionne les votes, et le scrutateur déchiffre le produit avec sa clé secrète $x$ : $g^{\text{somme}} = v / u^x$.

## A1 : un bulletin qui vaut 50 voix

**Scénario.** Mallory modifie son application de vote. Au lieu de chiffrer 0 ou 1, elle chiffre 50 : $(g^r, g^{50} \cdot y^r)$. Elle dépose ce bulletin normalement. Il a exactement la forme d'un bulletin honnête.

**Ce qu'obtient l'attaquant.** Son bulletin pèse 50 voix. Dans le test, 59 électeurs votent Non et Mallory seule « vote » 50 : le résultat publié est 50 Oui contre 10 Non. Avec $-1$, elle retire une voix à l'autre camp. La seule limite est que le total ne dépasse pas le nombre de bulletins : sinon le scrutateur ne trouve aucune somme, et le dépouillement échoue.

**Pourquoi ça marche.** Le chiffré cache le vote, y compris à l'urne : elle ne peut pas savoir qu'il ne vaut pas 0 ou 1. Le refus de chiffrer autre chose que 0 ou 1 est fait dans l'application de l'électeur, que l'urne ne contrôle pas.

**Parades possibles.**
- Joindre au bulletin une preuve à divulgation nulle de connaissance qu'il chiffre 0 ou 1 (preuve disjonctive de Chaum-Pedersen) ; l'urne vérifie la preuve avant d'accepter le bulletin. C'est la parade du dossier d'analyse, prévue au semestre 2.

## A7 : recopier le bulletin d'un autre

**Scénario.** Mallory obtient le bulletin chiffré d'Alice : depuis le poste d'Alice, ou en écoutant le réseau d'une version sans TLS. Elle ne sait pas ce qu'il contient. L'urne refuse un chiffré déjà présent, alors Mallory le « remaquille » : elle le multiplie par un chiffré de 0 qu'elle fabrique elle-même avec la clé publique, $(u \cdot g^s, v \cdot y^s)$. Le résultat est un autre chiffré du **même** vote, avec une autre empreinte.

**Ce qu'obtient l'attaquant.** Elle vote comme Alice, sans connaître son vote : le choix d'Alice compte deux fois. Dans le test, un Oui contre deux Non devient une égalité. Un groupe qui sait qu'Alice vote comme lui peut ainsi doubler ses voix sans rien voir.

**Pourquoi ça marche.** Le refus des copies exactes ne suffit pas : Elgamal permet à n'importe qui de transformer un chiffré en un autre chiffré du même message.

**Parades possibles.**
- Lier chaque bulletin à son électeur : la preuve de A1 inclut l'identifiant de l'électeur dans son défi. Un bulletin remaquillé n'a plus de preuve valide, et Mallory ne peut pas en refaire une sans connaître le vote et l'aléa.

## A8 : rejouer un bulletin d'un référendum précédent

**Scénario.** À la clôture, la liste des bulletins d'un référendum est publiée. Mallory y prend un bulletin, et le dépose dans un nouveau référendum.

**Ce qu'obtient l'attaquant.**
- Si le nouveau référendum a une autre clé (le cas normal), le bulletin rejoué n'a plus de sens : l'agrégat ne correspond plus à aucune somme, et le scrutateur ne peut plus dépouiller. **Un seul bulletin rejoué bloque le résultat.**
- Si le scrutateur publie de nouveau la même clé publique, ce que rien n'empêche, le bulletin rejoué compte comme un vote : celui d'un électeur du référendum précédent, qui ne l'a pas donné pour celui-ci.

**Pourquoi ça marche.** Un bulletin ne dit pas à quel référendum il appartient. L'urne vérifie seulement que ses deux nombres sont dans le bon groupe.

**Parades possibles.**
- Mettre l'identifiant du référendum dans le bulletin, authentifié par la preuve de A1 : rejoué ailleurs, il est refusé.
- Refuser une clé publique déjà utilisée.
- En attendant la preuve, l'urne peut refuser un bulletin identique à un bulletin publié d'un ancien référendum ; mais comme pour A7, un bulletin remaquillé passerait.

## A3 : l'urne fait déchiffrer un bulletin isolé

**Scénario.** L'urne est malveillante (ou piratée). Quand le scrutateur demande l'agrégat, elle lui envoie à la place le bulletin d'Alice, avec le bon nombre de bulletins. Le scrutateur le déchiffre et renvoie le nombre de Oui : 1. L'urne connaît maintenant le vote d'Alice. Elle répond « erreur temporaire, réessayez », puis donne le vrai agrégat au second essai.

**Ce qu'obtient l'attaquant.** Le vote d'un électeur, en secret. Le résultat publié est juste, et le scrutateur n'a vu qu'une erreur passagère. En répétant, l'urne peut apprendre le vote de chacun.

**Pourquoi ça marche.** Le scrutateur reçoit un couple $(u, v)$ sans moyen de savoir que c'est le produit de tous les bulletins.

**Parades possibles.**
- Le scrutateur recalcule lui-même l'agrégat à partir de la liste publiée des bulletins, et refuse de déchiffrer s'il ne correspond pas. C'est la parade la plus simple.
- Le scrutateur ne déchiffre qu'une fois par référendum, et signale tout nouvel essai demandé par l'urne.

## A5 : le scrutateur publie un faux résultat

**Scénario.** Le scrutateur ne déchiffre rien : il envoie directement à l'urne le nombre de Oui qu'il veut.

**Ce qu'obtient l'attaquant.** Le résultat de son choix. Dans le test, deux Non et un Oui deviennent trois Oui. L'urne vérifie seulement que le nombre ne dépasse pas celui des bulletins.

**Pourquoi ça marche.** L'urne n'a pas la clé secrète, et c'est voulu : elle ne peut donc pas vérifier le déchiffrement.

**Parades possibles.**
- Le scrutateur joint une preuve que son déchiffrement est correct (preuve de Chaum-Pedersen : le même $x$ relie $y = g^x$ et $u^x$), vérifiable par l'urne et par n'importe qui. C'est la parade du dossier d'analyse, prévue au semestre 2.
- Plusieurs scrutateurs : un seul ne peut plus choisir le résultat.

## A11 : écouter le réseau (déjà paré)

Pour mémoire : l'écoute du réseau est parée par TLS, avec vérification du certificat de l'urne. Le test [`A11EcouteReseauTest`](../attaques/src/test/java/fr/cerelios/attaques/A11EcouteReseauTest.java) montre qu'un relais placé entre le client et l'urne ne lit ni l'identifiant, ni le mot de passe, ni le bulletin.

## Questions pour le client

1. Quelles parades voulez-vous voir réalisées en priorité ? Les plus simples sont le recalcul de l'agrégat par le scrutateur (A3) et le refus d'une clé déjà utilisée (A8, variante).
2. Les preuves (A1, A7, A5) sont prévues au semestre 2 : faut-il en avancer une ?
