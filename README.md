# ISI-Share — messagerie et partage de fichiers en Java

Projet de fin de module **Développement Avancé Orienté Objet** : une application client-serveur de messagerie
instantanée avec partage de fichiers, base de données MySQL et console d'administration distante (RMI).

| Connexion | Chat | Administration |
|---|---|---|
| ![Connexion](docs/captures/01-connexion.png) | ![Chat](docs/captures/02-chat-salon-public.png) | ![Administration](docs/captures/05-administration.png) |

## Fonctionnalités

**Pour l'utilisateur**
- Inscription et connexion (mots de passe protégés, verrouillage après 5 échecs).
- **Salon public** et **messages privés** ; un message envoyé à un utilisateur hors ligne lui est remis à sa prochaine connexion.
- **Historique à la connexion** (50 derniers messages), séparateurs « Aujourd'hui / Hier / date », heure de chaque message.
- Liste des comptes avec présence (en ligne / hors ligne), pastilles de **messages non lus**, signal sonore.
- Indicateur « *X est en train d'écrire…* ».
- **Recherche** dans la conversation (résultats surlignés), **statistiques** (qui écrit le plus, activité par heure,
  mots les plus utilisés), **export** TXT / CSV, historique du serveur filtrable (export CSV et sauvegarde `.ser`).
- Sélecteur d'**emojis**.
- **Partage de fichiers** : envoi par bouton ou glisser-déposer, téléchargement avec barre de progression.
- Détection automatique du serveur sur le réseau local (UDP).

**Pour l'administrateur** (console graphique RMI)
- Liste de tous les comptes (en ligne / banni), statistiques du serveur en direct, expéditeurs les plus actifs.
- Bannir, débannir, déconnecter un utilisateur, envoyer une annonce à tous.
- Journal des événements du serveur reçus par **callback RMI** (connexions, déconnexions, bannissements).

## Correspondance avec le cours

| Chapitre | Où le voir dans le projet |
|---|---|
| 1. Collections, génériques, lambdas, Streams | `HistoryService` (filtres, `groupingBy`, tri), `ChatTools.computeStats` (statistiques), `ChatServer.userEntries`, `ConcurrentHashMap` des connectés |
| 2. Entrées-sorties, fichiers, sérialisation | `HistoryIO` (CSV, `.ser`), `ChatTools.exportTo` (`java.nio`), `FileStorage`, `Config` (`config.properties`), `Log` (journal fichier), `Preferences` (dernier serveur utilisé) |
| 3. Swing | `ui/Theme`, `LoginPanel`, `ChatPanel`, `AdminPanel` : rendus personnalisés, `SwingWorker`, glisser-déposer, `JPopupMenu` |
| 4. JDBC | `dao/` : pattern DAO générique (`Repository<T,ID>`), `PreparedStatement`, **pool de connexions** (`ConnectionPool`), schéma créé automatiquement, MySQL ou SQLite |
| 5. Multithread et concurrence | `ExecutorService`, un thread par client, `synchronized` sur l'écriture réseau, `Semaphore` + `BlockingQueue` du pool, threads de lecture TCP/UDP, `SwingWorker` |
| 6. Sockets TCP / UDP | TCP : chat, fichiers par fragments (`ClientHandler`) ; UDP : découverte du serveur et notifications de présence |
| 7. RMI | `rmi/` : `AdminService` (méthodes distantes), `AdminListener` (**callbacks** du serveur vers l'administrateur), `AdminPanel` |
| 8. Intégration et tests | `src/test/` : **114 contrôles automatiques**, dont l'interface réelle exécutée sans écran |

## Architecture

```mermaid
flowchart LR
  subgraph Clients
    C1[ChatPanel / LoginPanel]
    A1[AdminPanel]
  end
  subgraph Serveur
    S[ChatServer]
    H[ClientHandler<br/>1 thread par client]
    AU[AuthService]
    HS[HistoryService]
    FS[FileStorage]
    R[AdminServiceImpl]
    P[(Pool JDBC)]
  end
  DB[(MySQL)]
  C1 -- "TCP : objets Message (liste blanche)" --> H
  C1 -. "UDP : découverte + présence" .-> S
  A1 -- "RMI + callbacks" --> R
  H --> AU & HS & FS
  S --> H
  R --> S
  AU & HS --> P --> DB
```

Les détails (séquences, protocole) sont dans [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Installation et lancement (Windows)

**Prérequis** : JDK 17 ou plus (`javac -version`) et MySQL démarré. Le connecteur MySQL est fourni dans `lib/`.

1. **Configurer la base** : ouvrez `config.properties` et renseignez `db.user` et `db.password` (votre utilisateur MySQL).
   La base `isishare` et ses tables sont créées automatiquement au premier démarrage du serveur.
   *Pour essayer sans MySQL :* `db.url=jdbc:none:memoire` (les données sont alors perdues à l'arrêt).
2. **Compiler** : `.\build.bat`
3. **Serveur** : `.\run-server.bat` (laisser la fenêtre ouverte ; attendre « Serveur démarré »).
4. **Clients** : `.\run-client.bat`, plusieurs fois (un par utilisateur). Premier lancement : « Créer un compte ».
5. **Administration** : `.\run-admin-gui.bat` puis « Se connecter » (localhost, port 1099).
   Une version texte existe aussi : `.\run-admin.bat`.

Sous Linux / macOS : mêmes noms avec l'extension `.sh`.

### Scénario de démonstration
1. Créer les comptes `alice` et `bob` (deux clients) ; chacun apparaît dans la liste de l'autre.
2. Alice écrit dans le salon public ; bob voit « alice est en train d'écrire… » puis le message.
3. Bob envoie un message privé à alice : une pastille « 1 » apparaît ; en cliquant sur bob, elle la lit.
4. Alice envoie un fichier par glisser-déposer ; bob le télécharge (barre de progression).
5. Créer `carl` sans le connecter, lui écrire : il reçoit le message à sa connexion.
6. Boutons **Rechercher**, **Statistiques**, **Exporter** ; menu **Historique**.
7. Console d'administration : bannir un utilisateur (il est déconnecté immédiatement), envoyer une annonce.

## Configuration (`config.properties`)

| Clé | Rôle | Défaut |
|---|---|---|
| `tcp.port` / `udp.port` / `rmi.port` | Ports réseau | 5000 / 5001 / 1099 |
| `db.url`, `db.user`, `db.password` | Connexion JDBC (MySQL, SQLite ou `jdbc:none:…` pour la mémoire) | MySQL local |
| `db.pool.size` | Connexions simultanées du pool (1 pour SQLite) | 4 |
| `storage.dir`, `max.file.mb` | Dossier et taille maximale des fichiers partagés | `storage`, 20 |
| `log.file` | Fichier de journal | `logs/isishare.log` |

Si MySQL est configuré mais inaccessible, le serveur **s'arrête avec un message explicite** au lieu de basculer en mémoire.

## Sécurité

- Mots de passe : sel aléatoire + **PBKDF2-HMAC-SHA256** (120 000 itérations). Les anciens hachages SHA-256 restent acceptés
  et sont migrés à la première connexion.
- **Liste blanche de désérialisation** (JEP 290) sur le serveur, le client et les fichiers `.ser` : un objet inattendu
  coupe la connexion ; tableaux et profondeur limités.
- Verrouillage d'un compte 30 s après 5 mots de passe erronés ; messages limités à 2 000 caractères.
- Requêtes SQL préparées ; noms de fichiers assainis (pas de traversée de répertoire) ; taille des fichiers limitée.

## Tests

`.\run-tests.bat` (après `.\build.bat`) : **114 contrôles**, sans dépendance externe.
Ils couvrent la sécurité, la sérialisation protégée, l'historique (Streams), l'authentification, le pool JDBC
(faux pilote), un scénario complet **TCP + UDP + RMI** (3 clients, fichier de 200 Ko, bannissement, callbacks)
et l'interface Swing réelle exécutée sans écran (messages, messages hors vue, recherche, reconnexion, administration).
Pour regénérer les captures : `java -Disishare.screens=docs/captures …` (voir `UiTests`).

## Limites connues et pistes d'amélioration
- Chiffrement du transport (TLS / `SSLSocket`) non activé : le trafic circule en clair sur le réseau.
- Les tests sont écrits en Java simple ; une migration vers JUnit 5 est directe.
- Pas de salons multiples ni d'accusés de lecture ; les non lus sont comptés par session.
- Les tests n'ont pas pu exercer une vraie base MySQL dans l'environnement de développement : le pool et le démarrage
  sont testés avec un faux pilote, les requêtes SQL sont celles de la version d'origine.

## Structure
```
src/isi/share/
  model/    Message, UserEntry, FileInfo, UserAccount
  dao/      Repository, *Dao, Jdbc*, MemoryDaos, Database, ConnectionPool, Daos
  server/   ChatServer, ClientHandler, AuthService, HistoryService, FileStorage
  client/   LoginFrame/Panel, ChatFrame/Panel, ChatTools, ClientConnection, FileTransfer, Downloader, ServerDiscovery
  rmi/      AdminService, AdminListener, AdminServiceImpl, AdminPanel/Frame, AdminConsole, ServerStats, AdminUserInfo
  ui/       Theme (thème graphique partagé)
  util/     Config, Log, Security, Wire, HistoryIO
src/test/   AllTests, UiTests
```
