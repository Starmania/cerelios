# Initialisation des mots de passe : pourquoi un mot de passe tiré au hasard et envoyé par mail

Le client nous a laissé choisir le mécanisme, à condition d'en justifier la sécurité. Deux mécanismes étaient sur la table :

- **A. Mot de passe envoyé par mail** : à l'inscription, l'urne tire un mot de passe au hasard, l'envoie au salarié et n'en garde que l'empreinte salée. C'est le mode « mot de passe » de Belenios.
- **B. Code à usage unique à chaque connexion** : à chaque connexion (ou à chaque vote), l'urne envoie par mail un code court, valable quelques minutes.

Nous retenons **A**. Ce document compare les deux mécanismes menace par menace.

## Ce que nous voulons empêcher

1. Que quelqu'un d'autre que le salarié connaisse son mot de passe : l'administrateur, un membre de l'équipe, un fichier.
2. Qu'une fuite de la base des comptes permette de se connecter.
3. Qu'un attaquant devine le secret en essayant en ligne.
4. Qu'un attaquant qui écoute le réseau ou lit les mails du salarié se connecte à sa place.
5. Que le vote soit impossible parce qu'un service extérieur est en panne.

## Comparaison

| Menace | A. Mot de passe par mail | B. Code à chaque connexion |
| --- | --- | --- |
| 1. Un tiers connaît le secret | Non : l'urne le tire, l'envoie et l'oublie. L'administrateur ne le voit jamais, aucun fichier ne le contient. | Non plus. |
| 2. Fuite de la base | La base ne contient qu'une empreinte PBKDF2 salée (600 000 itérations) d'un secret de 90 bits : la retrouver par force brute est hors de portée. | La base contient les codes en attente. Même hachés, des codes de 20 bits se retrouvent en une fraction de seconde : une fuite pendant leur validité suffit à se connecter. |
| 3. Deviner en ligne | 90 bits d'entropie et blocage après 3 échecs : aucune chance. | Un code de 6 chiffres n'a que 20 bits. Avec 3 essais par code, un attaquant a 1 chance sur 333 000 par tentative, et il peut en déclencher autant qu'il veut, sur autant de comptes qu'il veut. |
| 4. Lecture des mails | Le secret passe **une fois** par mail. Un attaquant qui lit la boîte plus tard le trouve, sauf si le salarié a supprimé le mail ou demandé un nouveau mot de passe. | Le secret passe par mail **à chaque connexion**. La boîte mail devient le seul facteur d'authentification, en permanence : qui la lit, vote. |
| 5. Disponibilité | Le serveur de mail ne sert qu'à l'inscription et aux renouvellements. Le jour du vote, il peut être en panne sans conséquence. | Sans serveur de mail, personne ne peut voter. Un attaquant qui bloque ou retarde les mails empêche le vote. |

## Conclusion

Le mot de passe envoyé une fois est plus sûr sur quatre menaces sur cinq. Le code à usage unique ne l'emporte que sur la lecture d'un ancien mail, et au prix d'une dépendance permanente à la boîte mail, qui devient alors le maillon faible à chaque vote.

Le risque qui reste avec A, un mail encore présent dans la boîte du salarié, se réduit :

- le mail invite le salarié à le supprimer une fois le mot de passe enregistré dans son gestionnaire ;
- un salarié qui pense que son mot de passe a fuité en demande un nouveau à l'administrateur : l'ancien cesse aussitôt de fonctionner.

## Ce qui est implémenté

- Le mot de passe est tiré avec `SecureRandom` : 18 caractères pris dans un alphabet de 32 sans caractères ambigus, soit 90 bits d'entropie.
- Seuls un sel aléatoire de 16 octets et l'empreinte PBKDF2-HMAC-SHA256 sont enregistrés dans la base de l'urne.
- Le mot de passe n'apparaît ni dans un fichier, ni dans le journal, ni à l'écran de l'administrateur.
- Si le mail ne part pas, le compte n'a pas de mot de passe valide, et l'administrateur en est averti : il peut en demander un nouveau.
- Un nouveau mot de passe rend l'ancien inutilisable dès la demande.
