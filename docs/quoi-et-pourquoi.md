# Cerelios : ce que fait l'application, et pourquoi

Un salarié vote à un référendum (une question, deux réponses) depuis son poste. Personne, pas même le serveur, ne doit pouvoir lire son vote ; tout le monde doit pouvoir faire confiance au résultat. Ce document explique chaque mécanisme par le problème qu'il règle. Il est écrit pour que chacun de l'équipe sache le raconter avec ses mots.

## Les acteurs

- **L'électeur** vote depuis son application.
- **L'urne** est le serveur : elle recueille les bulletins chiffrés et publie le résultat. Elle ne peut pas déchiffrer.
- **Le scrutateur** détient la clé qui déchiffre le résultat. Il ne la publie jamais.
- **L'administrateur** inscrit les salariés et lance les référendums. Il n'est jamais scrutateur.

## 1. Le vote est chiffré sur le poste de l'électeur

**Problème.** Si le vote partait en clair, l'urne, ou quiconque y a accès, saurait qui a voté quoi.

**Solution.** Le scrutateur crée une paire de clés Elgamal (`Elgamal.keyGen`) et publie la clé publique $y$. L'application de l'électeur chiffre son vote $m$ (0 ou 1) avec elle : $(u, v) = (g^r, g^m \cdot y^r)$, avec $r$ tiré au hasard (`Elgamal.encrypt`). Sans la clé secrète $x$, le couple $(u, v)$ ne révèle rien : deux chiffrés du même vote ne se ressemblent même pas.

**Le calcul se fait dans un groupe** fixé et publié (RFC 3526, 2048 bits) : voir [crypto/GROUPE.md](../crypto/GROUPE.md).

## 2. L'urne additionne sans déchiffrer

**Problème.** Pour compter, il faudrait déchiffrer chaque bulletin, et donc apprendre chaque vote.

**Solution.** Multiplier deux chiffrés donne un chiffré de la **somme** des votes : $(u_1 u_2, v_1 v_2) = (g^{r_1 + r_2}, g^{m_1 + m_2} \cdot y^{r_1 + r_2})$. À la clôture, l'urne multiplie tous les bulletins (`Elgamal.agrege`) et ne fait déchiffrer que ce produit, l'**agrégat**. Le scrutateur retrouve la somme $s$ (le nombre de Oui) en calculant $g^s = v / u^x$, puis en essayant $s = 0, 1, 2…$ jusqu'au nombre de bulletins (`Elgamal.decrypt`).

**Pas de déchiffrement avant la fin** : l'agrégat n'existe qu'après la date de fin, et personne ne peut clore un référendum plus tôt.

## 3. La clé secrète reste chez le scrutateur

**Problème.** Si la clé secrète était sur le serveur, l'urne pourrait déchiffrer chaque bulletin. Si elle n'existait qu'en mémoire, fermer l'application du scrutateur rendrait le référendum indépouillable.

**Solution.** La clé est gardée sur le poste du scrutateur, dans un fichier chiffré en AES-256-GCM avec une clé dérivée de son mot de passe (`CoffreCles`). Copié sans le mot de passe, le fichier ne révèle rien ; modifié, il est refusé. Pour la même raison, l'urne refuse de lui envoyer un nouveau mot de passe tant qu'il a un référendum à dépouiller.

## 4. Un électeur, une voix

**Problème.** Un électeur qui vote deux fois, ou après la date de fin.

**Solution.** L'urne tient une **liste d'émargement** (qui a voté, jamais pour quoi) séparée des bulletins, et refuse un second bulletin. Elle refuse aussi tout bulletin après la date de fin. Les bulletins sont mélangés à la clôture : leur ordre ne trahit pas l'heure de vote de chacun.

## 5. Le reçu

**Problème.** Comment un électeur sait-il que son bulletin a bien été compté ?

**Solution.** Après le vote, l'urne lui remet un **reçu** : l'empreinte SHA-256 de son bulletin chiffré, c'est-à-dire de $u$ et $v$ (`Chiffre.empreinte`). Le reçu ne révèle pas le vote. À la clôture, l'urne établit la liste définitive des bulletins (`Referundum.bulletins`) : l'électeur pourra y retrouver le sien en recalculant l'empreinte de chacun. Le message qui lui donnera cette liste n'existe pas encore : c'est la vérification de son bulletin, qui reste à faire.

## 6. Les comptes et les mots de passe

**Problème.** En sprint 2, un fichier `comptes.txt` contenait tous les mots de passe en clair.

**Solution.**
- Les comptes sont dans une base SQLite de l'urne, qui ne garde que l'**empreinte** du mot de passe : PBKDF2-HMAC-SHA256, 600 000 itérations, avec un sel propre à chaque compte. Une fuite de la base ne donne pas les mots de passe.
- L'administrateur inscrit un salarié sans choisir ni voir son mot de passe : l'urne le tire au hasard (90 bits d'entropie) et l'envoie elle-même au salarié par mail. Pourquoi ce choix plutôt qu'un code à chaque connexion : [docs/mot-de-passe.md](mot-de-passe.md).
- Après 3 échecs, un identifiant est bloqué 15 minutes : impossible d'essayer des milliers de mots de passe. Un identifiant inconnu est bloqué de la même façon, pour ne pas révéler quels comptes existent.

## 7. Le réseau

**Problème.** Sur le réseau, n'importe qui peut lire les échanges (identifiant, mot de passe, bulletin), ou se faire passer pour l'urne.

**Solution.** Tous les échanges passent par TLS 1.3, et le client n'accepte que le certificat de l'urne : voir [docs/certificats.md](certificats.md).

## 8. Ce qui ne va pas encore

La version de base suit le sujet. Elle a des failles connues, que nous démontrons sans les avoir encore corrigées : un bulletin qui vaut 50 voix, un bulletin recopié ou rejoué, une urne qui fait déchiffrer un bulletin isolé, un scrutateur qui publie un faux résultat. Voir [docs/attaques.md](attaques.md) : les parades seront choisies avec le client.

Nous avons aussi mis de côté, à sa demande, deux mécanismes prévus pour le semestre 2 : le partage de la clé entre plusieurs scrutateurs, et les preuves de Schnorr et de Chaum-Pedersen. L'état du code qui les contenait reste accessible par l'étiquette git `sprint-2-parts-preuves`.

## Lexique

| Terme | Sens |
| --- | --- |
| Agrégat | Produit de tous les bulletins chiffrés : un chiffré du nombre de Oui |
| Chiffré, bulletin | Le couple $(u, v)$ qui cache un vote |
| Clé publique $y$ | Sert à chiffrer ; tout le monde la connaît |
| Clé secrète $x$ | Sert à déchiffrer ; seul le scrutateur l'a, et $y = g^x$ |
| Empreinte | Résumé SHA-256 d'une donnée : impossible de retrouver la donnée à partir de lui |
| Émargement | Liste de ceux qui ont voté, sans leur vote |
| PBKDF2 | Calcul volontairement lent qui transforme un mot de passe en empreinte |
| Sel | Valeur aléatoire mêlée au mot de passe, pour que deux mots de passe identiques n'aient pas la même empreinte |
