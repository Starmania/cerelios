# Qu'est-ce qu'un `Groupe` ?

Ce document explique, sans prérequis en cryptographie, ce que représente la classe [`Groupe`](src/main/java/fr/cerelios/crypto/Groupe.java) et pourquoi tout le chiffrement du vote en dépend.

## En une phrase

Un `Groupe`, c'est **le terrain de jeu des calculs** : un ensemble de nombres, et une règle pour les multiplier, choisis pour que certains calculs soient faciles dans un sens et pratiquement impossibles dans l'autre.

Il tient en trois nombres : $p$, $q$ et $g$.

## 1. Compter sur une horloge : le « modulo p »

Sur une horloge, 10 h + 5 h = 3 h : on revient à zéro en passant 12. C'est le calcul « modulo 12 ».

Ici, on fait la même chose avec la multiplication et un très grand nombre premier $p$ : après chaque multiplication, on ne garde que le reste de la division par $p$. Les nombres restent donc toujours entre $0$ et $p - 1$, quelle que soit la taille des calculs.

En Java : `a.multiply(b).mod(p)` pour $a \times b \bmod p$, ou `g.modPow(k, p)` pour $g^k \bmod p$, c'est-à-dire $g$ multiplié $k$ fois par lui-même.

## 2. Le générateur $g$ : un sens facile, un sens impossible

On part de $g$ et on le multiplie par lui-même, encore et encore, modulo $p$. On obtient une suite de nombres qui semble aléatoire, puis qui finit par revenir à $1$ et recommencer.

Exemple à petits nombres, avec $p = 23$ et $g = 2$ :

| $k$            | 0 | 1 | 2 | 3 | 4  | 5 | 6  | 7  | 8 | 9 | 10 | 11    |
| -------------- | - | - | - | - | -- | - | -- | -- | - | - | -- | ----- |
| $2^k \bmod 23$ | 1 | 2 | 4 | 8 | 16 | 9 | 18 | 13 | 3 | 6 | 12 | **1** |

- **Sens facile** : connaissant $k$, calculer $g^k \bmod p$ est instantané, même avec des nombres de 600 chiffres.
- **Sens difficile** : connaissant le résultat (par exemple $13$), retrouver $k$ (ici $7$). Avec $p = 23$, on essaie tout. Avec le $p$ de 2048 bits du projet, tous les ordinateurs du monde n'y suffiraient pas. C'est le **problème du logarithme discret**.

Toute la sécurité repose là-dessus : un scrutateur tire un secret $x$ et publie $h = g^x \bmod p$. Tout le monde connaît $h$, personne ne peut en déduire $x$.

## 3. Le sous-groupe d'ordre $q$

Dans l'exemple, la suite revient à $1$ après **11** étapes : $g$ ne produit que 11 nombres différents, $\{1, 2, 3, 4, 6, 8, 9, 12, 13, 16, 18\}$. Ces 11 nombres forment le **sous-groupe** engendré par $g$, et $11$ est son **ordre** $q$.

Le projet choisit $p$ pour que $p = 2q + 1$ avec $q$ lui aussi premier (ici $23 = 2 \times 11 + 1$). Ce choix garantit que :

- le sous-groupe est aussi grand que possible : la moitié des nombres de $1$ à $p - 1$ ;
- les exposants se comptent « modulo $q$ » : $g^q = 1$, donc $g^{k + q} = g^k$. C'est pourquoi les secrets sont tirés entre $1$ et $q - 1$ (`tirerExposant`) ;
- comme $q$ est premier, il n'existe aucun « raccourci » : on ne peut pas découper le sous-groupe en morceaux plus petits pour faciliter l'attaque.

## 4. Pourquoi vérifier qu'un nombre est « dans le groupe » (`contient`)

Les nombres qui ne sont **pas** dans le sous-groupe sont dangereux. Exemple : si un scrutateur malhonnête publie la clé $h = 1$, alors $h^r = 1$ pour tout $r$, le masque du chiffrement disparaît et chaque vote se lit en clair. Avec $h = p - 1$, le masque vaut seulement $1$ ou $p - 1$ et le vote se lit tout aussi facilement.

`contient(x)` vérifie que $x$ est bien l'un des $q$ nombres du sous-groupe : c'est le cas si et seulement si $x^q \bmod p = 1$. Dans l'exemple, $13^{11} \bmod 23 = 1$ ($13$ est dans le sous-groupe) mais $5^{11} \bmod 23 = 22$ ($5$ n'y est pas).

Le code vérifie donc chaque clé publique, chaque chiffré déposé dans l'urne et chaque chiffré à agréger avant de s'en servir.

## 5. À quoi ça sert dans le vote (Elgamal)

Avec la clé du référendum $h = g^x$, un vote ($0$ ou $1$) est chiffré en tirant un nombre aléatoire $r$ :

```math
u = g^r \bmod p \qquad v = g^{\text{vote}} \times h^r \bmod p
```

$h^r$ est un masque que seul le détenteur de $x$ sait retirer, car $h^r = u^x$. Sans $x$, $(u, v)$ ressemble à deux nombres quelconques du groupe, que le vote soit $0$ ou $1$.

La propriété clé pour le dépouillement : **multiplier deux chiffrés additionne les votes**, parce que $g^a \times g^b = g^{a + b}$. L'urne multiplie tous les bulletins (`Elgamal.agrege`) sans rien déchiffrer, et seul le total est déchiffré à la fin.

Exemple à petits nombres ($p = 23$, $g = 2$, secret $x = 3$, donc $h = 8$) :

| Étape                         | $u$                      | $v$                     |
| ----------------------------- | ------------------------ | ----------------------- |
| Vote $1$, aléa $r = 4$        | $16$                     | $4$                     |
| Vote $1$, aléa $r = 2$        | $4$                      | $13$                    |
| Agrégat (produit modulo $23$) | $16 \times 4 \to$ **18** | $4 \times 13 \to$ **6** |

Déchiffrement de l'agrégat : $u^x = 18^3 \bmod 23 = 13$, puis $v / 13 \bmod 23 = 4 = 2^2$. Le total vaut **2 votes « 1 »**, sans qu'aucun bulletin individuel n'ait été ouvert.

Le résultat final est $g^{\text{total}}$ : pour retrouver le total, on essaie $0, 1, 2, \dots$ jusqu'au nombre d'électeurs. C'est rapide car le total est petit, contrairement à un secret $x$ tiré au hasard parmi $q$ valeurs.

## 6. Pourquoi `Groupe.RFC_3526` et pas un groupe maison

- **Taille** : $p$ fait 2048 bits (environ 617 chiffres), la taille recommandée aujourd'hui pour que le logarithme discret reste hors de portée.
- **Confiance** : ce groupe est publié dans un standard (RFC 3526, groupe 14) et ses chiffres sont tirés de ceux de $\pi$. Personne n'a pu le choisir en y cachant une faiblesse, et tous les participants utilisent le même.
- **Simplicité** : rien à générer au lancement d'un référendum, et ses propriétés ($p$ et $q$ premiers, $g$ d'ordre $q$) sont vérifiées par `ElgamalTest`.

## Résumé

| Champ | Rôle                                                                   | Avec des petits nombres | Dans le projet       |
| ----- | ---------------------------------------------------------------------- | ----------------------- | -------------------- |
| `p`   | Le modulo : tous les calculs se font « sur une horloge » de taille $p$ | $23$                    | Premier de 2048 bits |
| `q`   | L'ordre du sous-groupe : le nombre de valeurs que produit $g$          | $11$                    | $(p - 1) / 2$        |
| `g`   | Le générateur : le point de départ de toutes les puissances            | $2$                     | $2$                  |
