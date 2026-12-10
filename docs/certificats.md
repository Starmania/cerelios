# Certificats : comment l'urne prouve son identité

## Le problème

Les échanges passent par TLS : personne sur le réseau ne lit ni les mots de passe ni les bulletins. Mais chiffrer ne suffit pas : encore faut-il parler à la vraie urne. Un attaquant qui se fait passer pour elle recevrait les mots de passe des salariés, chiffrés pour lui.

C'est le rôle du certificat. L'urne détient une clé privée que personne d'autre n'a. Le certificat contient la clé publique correspondante. Pendant la poignée de main TLS, l'urne prouve qu'elle détient la clé privée, et le client vérifie que la clé publique est bien celle qu'il attend.

## Comment le certificat est créé

Au premier lancement, si le dossier `certificats/` est vide, l'urne crée elle-même son certificat avec `keytool`, l'outil du JDK (et non OpenSSL, contrairement à ce que nous avons dit en revue) ; voir `Tls.preparerCertificatLocal`.

| Fichier | Contenu | Où il va |
| --- | --- | --- |
| `urne.p12` | La clé privée RSA 2048 bits de l'urne et son certificat, valable un an, pour le nom `localhost` | Reste sur le serveur : qui l'a peut se faire passer pour l'urne |
| `urne.cer` | Le certificat seul, sans clé privée | Peut être publié |
| `confiance.p12` | Un magasin de confiance qui ne contient que ce certificat | Copié sur chaque poste client |

Les deux magasins sont protégés par le mot de passe `cerelios.tls.mdp`. Le dossier `certificats/` n'est pas versionné.

## Comment il est distribué

Il n'y a pas d'autorité de certification : le certificat est auto-signé. Chaque client fait donc confiance à **ce certificat-là et à aucun autre** : il le trouve dans `confiance.p12`, qu'on lui donne avec l'application (`-Djavax.net.ssl.trustStore=certificats/confiance.p12`).

Le client refuse tout serveur qui présente un autre certificat : c'est ce que nous avons montré en revue, avec une seconde urne que l'application de l'électeur refusait de joindre (« le certificat du serveur n'est pas reconnu »).

L'urne n'accepte que TLS 1.3 (`Tls.PROTOCOLES`).

## Ce que ça suppose

- **La copie de `confiance.p12` doit être sûre.** Si un attaquant remplace ce fichier sur un poste par le sien, ce poste fera confiance à sa fausse urne. Le fichier ne contient rien de secret, mais il ne doit pas être modifié en route : on le copie depuis le serveur par un moyen de confiance (clé USB, dépôt interne de l'entreprise), pas en pièce jointe d'un mail.
- **`urne.p12` ne doit jamais quitter le serveur.**
- **Au bout d'un an, le certificat expire** : il faut supprimer `certificats/`, relancer l'urne et redistribuer le nouveau `confiance.p12`.

Le client nous a confirmé que cette distribution manuelle lui convenait pour l'instant (mail du 18/11/2026). Dans une vraie entreprise, l'urne aurait un certificat signé par l'autorité de certification interne, à laquelle les postes font déjà confiance : plus rien à copier.
