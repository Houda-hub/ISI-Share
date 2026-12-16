# Architecture d'ISI-Share

## Protocole
Tous les échanges TCP sont des objets `Message` sérialisés (`ObjectOutputStream` / `ObjectInputStream`).
Le champ `type` (enum) désigne la commande :

| Sens | Types |
|---|---|
| Client → serveur | `REGISTER`, `LOGIN`, `LOGOUT`, `CHAT`, `PRIVATE`, `TYPING`, `HISTORY_REQUEST`, `FILE_LIST_REQUEST`, `FILE_UPLOAD`, `FILE_DOWNLOAD` |
| Serveur → client | `OK`, `ERROR`, `CHAT`, `PRIVATE`, `SYSTEM`, `TYPING`, `USER_LIST` (liste de `UserEntry`), `BACKLOG`, `HISTORY_RESPONSE`, `FILE_NOTICE`, `FILE_LIST`, `FILE_CHUNK` |

UDP (port 5001) : le client diffuse `ISI_DISCOVER`, le serveur répond `ISI_SERVER;<portTCP>` ; le serveur envoie
`PRESENCE;<nom>;ONLINE|OFFLINE` aux clients connectés.

## Connexion et premier affichage
```mermaid
sequenceDiagram
  participant C as Client (LoginPanel)
  participant H as ClientHandler
  participant A as AuthService
  participant S as ChatServer
  C->>H: LOGIN (nom, mot de passe, port UDP)
  H->>A: login()
  A-->>H: OK / BAD_CREDENTIALS / BANNED / LOCKED
  H-->>C: OK « Bienvenue »
  H->>S: userJoined() : diffusion de la liste des comptes
  S-->>C: USER_LIST, SYSTEM « X a rejoint le chat »
  H-->>C: BACKLOG (50 derniers messages visibles)
  S--)C: PRESENCE par UDP
```

## Message privé (y compris hors ligne)
```mermaid
sequenceDiagram
  participant A as alice
  participant H as ClientHandler(alice)
  participant S as ChatServer
  participant B as bob
  A->>H: PRIVATE(bob, texte)
  alt bob connecté
    H->>S: sendTo(bob)
    S-->>B: PRIVATE
    H-->>A: PRIVATE (écho)
  else bob existe mais hors ligne
    H->>S: store() en base
    H-->>A: PRIVATE + SYSTEM « hors ligne, remis à sa connexion »
    Note over B: à sa connexion : BACKLOG
  else inconnu
    H-->>A: ERROR
  end
```

## Persistance (pattern DAO)
```mermaid
classDiagram
  class Repository~T,ID~ { save(T) findAll() count() }
  Repository <|-- UserDao
  Repository <|-- MessageDao
  Repository <|-- FileDao
  UserDao <|.. JdbcUserDao
  UserDao <|.. MemoryUsers
  MessageDao <|.. JdbcMessageDao
  MessageDao <|.. MemoryMessages
  FileDao <|.. JdbcFileDao
  FileDao <|.. MemoryFiles
  JdbcUserDao --> Database
  JdbcMessageDao --> Database
  JdbcFileDao --> Database
  Database --> ConnectionPool
  class Daos { create(Config) }
  Daos ..> Database
```
`Daos.create` choisit JDBC si un pilote correspond à `db.url`, sinon le stockage mémoire. Si le pilote est présent
mais que la base est inaccessible, le serveur s'arrête avec un message explicite.

## Concurrence
- `ChatServer` : `ExecutorService` (un `ClientHandler` par connexion), `ConcurrentHashMap` des connectés.
- `ClientHandler.send` est `synchronized` : plusieurs threads (diffusion, transfert de fichier) écrivent vers un même client.
- `ConnectionPool` : `Semaphore` équitable (limite) + `BlockingQueue` (connexions libres) ; la connexion rendue est un proxy
  dynamique dont `close()` la remet dans le pool.
- Client : un thread de lecture TCP et un thread UDP ; toute mise à jour de l'interface repasse par
  `SwingUtilities.invokeLater` ; les opérations longues utilisent `SwingWorker`.
