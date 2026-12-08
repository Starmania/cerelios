# Attaques sur la version de base

La version de base suit le sujet : un seul scrutateur par référendum, des bulletins chiffrés avec Elgamal et additionnés par l'urne, aucune preuve. Ce document montre ce qu'un attaquant peut y faire. Nous n'avons pas encore implémenté de parade : nous voulons d'abord comprendre chaque problème, puis choisir avec vous celles qui seront réalisées.

Chaque attaque a un jeu d'essai qui **réussit** aujourd'hui, dans [`AttaquesVersionDeBaseTest`](../attaques/src/test/java/fr/cerelios/attaques/AttaquesVersionDeBaseTest.java) :

```sh
./mvnw -pl attaques -am test -Dtest=AttaquesVersionDeBaseTest -Dsurefire.failIfNoSpecifiedTests=false
```

Quand une parade sera en place, son test devra échouer, et son assertion sera inversée.

Les attaques sont classées selon les trois garanties que le client a déclarées indispensables au sprint 0 : **secret du vote**, **un salarié, une voix**, **pas de tiers tout-puissant**.

| Garantie violée | #   | Attaque | Attaquant | Ce qu'il obtient |
| --- | --- | --- | --- | --- |
| Un salarié, une voix | A1  | Un bulletin qui vaut 50 voix | Un électeur | Il décide seul du résultat |
| Un salarié, une voix | A7  | Recopier le bulletin d'un autre | Un électeur | Le vote de la victime compte deux fois |
| Un salarié, une voix | A8  | Rejouer un bulletin d'un ancien référendum | Un électeur | Le dépouillement est bloqué, ou le vote est faussé |
| Un salarié, une voix ; pas de tiers tout-puissant | A6 | Voter pour les abstentionnistes | L'urne | Autant de voix qu'il y a d'abstentionnistes |
| Secret du vote ; pas de tiers tout-puissant | A3 | Faire déchiffrer un bulletin isolé | L'urne | Le vote d'un électeur, en secret |
| Pas de tiers tout-puissant | A5 | Publier un faux résultat | Le scrutateur | Le résultat de son choix |

Deux autres attaques du dossier sont déjà parées : A10 (paramètres faibles, secret du vote) et A11 (écoute du réseau) ; voir [la fin de ce document](#déjà-parées--a10-et-a11).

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

## A6 : l'urne vote pour les abstentionnistes

**Scénario.** Juste avant la date de fin, l'urne regarde sa liste d'émargement : elle sait quels salariés n'ont pas voté. Pour chacun, elle chiffre un Oui avec la clé publique du référendum, ajoute le bulletin et émarge le salarié. Elle n'a pas besoin de leur mot de passe : c'est elle qui vérifie les mots de passe.

**Ce qu'obtient l'attaquant.** Autant de voix qu'il y a d'abstentionnistes. Dans le test, deux Non contre un Oui deviennent trois Oui contre deux Non, avec deux abstentionnistes. Avec 40 % d'abstention, l'urne décide du résultat ; elle peut aussi n'en ajouter que quelques-uns pour faire basculer un scrutin serré.

**Pourquoi personne ne s'en aperçoit.** Les bulletins ajoutés sont des chiffrés valides de 0 ou 1. Chaque bulletin correspond à un électeur émargé. Les abstentionnistes n'ont pas de reçu à vérifier, et la liste d'émargement n'est pas publiée.

**Parades possibles.**
- Publier la liste d'émargement à la clôture : chaque abstentionniste vérifie qu'il n'y figure pas. Simple, mais efficace seulement si les gens vont regarder, et la liste de qui a voté est une donnée personnelle (RGPD).
- Faire signer chaque bulletin par l'électeur, avec une clé que l'urne ne connaît pas, créée par une autorité séparée : c'est la défense de Belenios. L'urne ne peut plus fabriquer un bulletin au nom de quelqu'un. C'est une nouvelle brique cryptographique, comme celles mises de côté jusqu'au semestre 2 : à décider avec le client.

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

## Déjà parées : A10 et A11

**A10 : des paramètres faibles cassent le secret du vote.** Si le groupe de calcul est trop petit ou mal choisi, le logarithme discret devient calculable et le chiffré ne cache plus le vote ; à Moscou en 2019, des clés Elgamal trop courtes ont été cassées en une vingtaine de minutes. Un chiffré hors du sous-groupe peut aussi faire fuir de l'information ou fausser l'agrégat. La version actuelle utilise un groupe standard publié de 2048 bits (RFC 3526, voir [crypto/GROUPE.md](../crypto/GROUPE.md)) et refuse tout bulletin ou toute clé hors du sous-groupe. Ce choix diffère du sujet, où le scrutateur tire lui-même p et g à chaque KeyGen : **il est à faire valider par le client**.

**A11 : écouter le réseau.** Parée par TLS, avec vérification du certificat de l'urne, ce que le client a validé. Le test [`A11EcouteReseauTest`](../attaques/src/test/java/fr/cerelios/attaques/A11EcouteReseauTest.java) montre qu'un relais placé entre le client et l'urne ne lit ni l'identifiant, ni le mot de passe, ni le bulletin.

## Questions pour le client

1. Quelles parades voulez-vous voir réalisées en priorité ? Les plus simples sont le recalcul de l'agrégat par le scrutateur (A3), le refus d'une clé déjà utilisée (A8, variante) et la publication de la liste d'émargement (A6).
2. Les preuves (A1, A7, A5) sont prévues au semestre 2 : faut-il en avancer une ?
3. La garantie « pas de tiers tout-puissant » (sprint 0) n'est pas tenue : l'urne et le scrutateur unique peuvent fausser le résultat (A3, A5, A6). Ses parades (plusieurs scrutateurs, preuves, signature des bulletins) sont celles que vous avez mises de côté le 18/11 : quand voulez-vous la traiter ?
4. Validez-vous le groupe standard fixe (A10) à la place du KeyGen du sujet ?
