-- Schéma de la base ISI-Share (MySQL ou SQLite).
-- Les tables sont créées AUTOMATIQUEMENT au démarrage du serveur (Database.initSchema) :
-- ce fichier sert de documentation et permet une création manuelle.
-- Pour MySQL, ajouter ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 après chaque table (emojis et accents).

CREATE TABLE IF NOT EXISTS utilisateur (
    nom VARCHAR(50) PRIMARY KEY,
    mot_de_passe VARCHAR(128) NOT NULL,   -- pbkdf2$120000$<hex> (anciens comptes : SHA-256, migrés à la connexion)
    sel VARCHAR(64) NOT NULL,
    banni INT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS message (
    expediteur VARCHAR(50),
    destinataire VARCHAR(50),             -- NULL = message public
    contenu TEXT,
    type VARCHAR(20) NOT NULL,            -- CHAT | PRIVATE | FILE_NOTICE
    cree_le BIGINT NOT NULL               -- epoch en millisecondes
);
CREATE TABLE IF NOT EXISTS fichier (
    nom VARCHAR(255) PRIMARY KEY,
    proprietaire VARCHAR(50) NOT NULL,
    taille BIGINT NOT NULL,
    cree_le BIGINT NOT NULL
);
CREATE INDEX idx_message_date ON message(cree_le);
CREATE INDEX idx_message_dest ON message(destinataire);
