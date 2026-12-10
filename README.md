# Cerelios

Application client-serveur de vote électronique en Java — SAÉ S3.B.01, BUT Informatique, IUT Montpellier-Sète.

## Comprendre l'application

- [docs/quoi-et-pourquoi.md](docs/quoi-et-pourquoi.md) : ce que fait l'application et pourquoi, mécanisme par mécanisme.
- [docs/certificats.md](docs/certificats.md) : comment l'urne prouve son identité, création et distribution du certificat.
- [docs/attaques.md](docs/attaques.md) : les attaques qui réussissent sur la version de base.

## Prérequis

- JDK 21 ou plus récent

Maven n'a pas besoin d'être installé : le script `mvnw` télécharge la bonne version au premier lancement.

## Compiler et tester

```sh
./mvnw verify                 # tout le projet
./mvnw -pl crypto test        # un seul module
./mvnw -pl protocole -am test # un module et ceux dont il dépend
```

Utiliser `./mvnw` plutôt que `mvn` : le Maven des paquets Debian et Ubuntu fait échouer la génération protobuf.

## Lancer l'urne

Les réglages sont lus dans `cerelios.properties`, à la racine du projet :

```sh
cp cerelios.exemple.properties cerelios.properties
chmod 600 cerelios.properties   # il contient des mots de passe : l'urne refuse de le lire sinon
# remplir le serveur de mail, l'adresse de l'administrateur et les mots de passe
./mvnw -pl urne -am install -DskipTests
./mvnw -pl urne exec:java
```

- Une option `-Dclé=valeur` l'emporte sur le fichier, et `-Dcerelios.config=chemin` en désigne un autre.
- Les applications des salariés ont leur propre fichier, `cerelios-client.properties` (adresse de l'urne), modèle dans `cerelios-client.exemple.properties`. Il ne contient aucun secret : celui de l'urne ne doit pas être copié sur leurs postes.
- Ni l'un ni l'autre n'est versionné.
- Les comptes sont gardés dans `donnees/comptes.db` (SQLite) : identifiant, adresse mail, rôles, sel et empreinte PBKDF2 du mot de passe, jamais le mot de passe.
- Au premier lancement, la base est vide : l'urne crée le compte `admin` et envoie son mot de passe à l'adresse `cerelios.admin.mail`. L'administrateur inscrit ensuite les salariés depuis son application ; chacun reçoit par mail un mot de passe tiré par l'urne.
- Pourquoi un mot de passe tiré par l'urne et envoyé une fois, plutôt qu'un code à chaque connexion : voir [docs/mot-de-passe.md](docs/mot-de-passe.md). Un salarié qui a perdu son mot de passe en reçoit un nouveau à la demande de l'administrateur ; l'ancien cesse aussitôt de fonctionner.
- Le mot de passe SMTP est lu dans la variable d'environnement `CERELIOS_SMTP_MDP`, sinon dans `cerelios.smtp.mdp` du fichier ; jamais en `-D`, que la liste des processus montre à tous. L'envoi exige TLS (STARTTLS) ; `-Dcerelios.smtp.tls=false` le désactive, pour un serveur de test local seulement.
- Pour une démonstration sans vrai serveur de mail : `docker run -p 1025:1025 -p 8025:8025 axllent/mailpit`, puis `cerelios.smtp.hote = localhost`, `cerelios.smtp.port = 1025` et `cerelios.smtp.tls = false`. Les mails se lisent sur http://localhost:8025.

## Clé du scrutateur

La clé secrète du scrutateur reste sur son poste, dans `~/.cerelios/cles/<identifiant>/` (ou le dossier `cerelios.cles`), entre la publication de sa clé publique et le dépouillement : il peut fermer l'application entre les deux. Chaque fichier est chiffré en AES-256-GCM avec une clé dérivée de son mot de passe (PBKDF2, 600 000 itérations) ; copié sans le mot de passe, il ne révèle rien, et modifié, il est refusé.

Tant qu'un scrutateur a une clé en attente ou un référendum à dépouiller, l'urne refuse de lui envoyer un nouveau mot de passe : sa clé, chiffrée avec l'ancien, deviendrait illisible.

## Attaques

Les attaques qui réussissent sur la version de base (bulletin qui vaut 50 voix, bulletin recopié, rejoué, urne qui fait déchiffrer un bulletin isolé, scrutateur qui publie un faux résultat) sont décrites dans [docs/attaques.md](docs/attaques.md), chacune avec son jeu d'essai dans le module `attaques`.

## Messages réseau

Les messages échangés par socket sont décrits en [Protocol Buffers](https://protobuf.dev) dans `protocole/src/main/protobuf/`. Les classes Java correspondantes sont générées à la compilation dans `protocole/target/generated-sources/` et ne sont pas versionnées.

## Organisation du dépôt

| Dossier       | Contenu                                                                    |
| ------------- | -------------------------------------------------------------------------- |
| `crypto/`     | Chiffrement Elgamal homomorphe : KeyGen, Encrypt, Agrege, Decrypt          |
| `protocole/`  | Messages échangés entre les programmes et leur sérialisation               |
| `urne/`       | Serveur : collecte des bulletins, agrégation, clôture, publication         |
| `electeur/`   | Client de vote                                                             |
| `scrutateur/` | Garde de la clé secrète du scrutateur sur son poste                        |
| `attaques/`   | Démonstrations des attaques et de leurs parades, une classe par attaque    |
| `docs/`       | Analyse, conception (schémas d'architecture) et suivi de projet            |

### Dépendances entre modules

```
electeur ───┐
urne ───────┼──> protocole ──> crypto
scrutateur ─┘

attaques ──> urne, electeur, scrutateur
```

- `crypto` ne dépend que du JDK à l'exécution (les annotations JetBrains, communes à tous les modules, ne servent qu'à la compilation).
- La clé secrète ne quitte jamais `scrutateur`.
- Aucun module ne dépend de `attaques`.

## Méthode de travail

- `main` est protégée : on n'y pousse pas directement.
- Une branche par user story, nommée d'après elle : `us-22-encrypt`.
- Fusion par merge request, relue par un autre membre de l'équipe, pipeline au vert.
