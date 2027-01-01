-- Aparecer na busca é uma escolha separada de abrir o card por link.
ALTER TABLE users ADD COLUMN listed INTEGER NOT NULL DEFAULT 0;
CREATE INDEX users_busca ON users(username COLLATE NOCASE) WHERE listed = 1;
