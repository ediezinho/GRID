CREATE TABLE users (
  id TEXT PRIMARY KEY,
  username TEXT COLLATE NOCASE UNIQUE,
  data TEXT NOT NULL DEFAULT '{}',
  public INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
-- Um jeito de entrar: e-mail, telefone ou conta Google. A mesma pessoa pode ter mais de um.
CREATE TABLE logins (
  kind TEXT NOT NULL,
  sub TEXT NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (kind, sub)
);
CREATE INDEX logins_user ON logins(user_id);
-- Só o resumo da chave fica guardado: quem ler o banco não consegue entrar na conta de ninguém.
CREATE TABLE sessions (
  hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  device TEXT NOT NULL DEFAULT '',
  seen_at INTEGER NOT NULL
);
CREATE INDEX sessions_user ON sessions(user_id);
CREATE TABLE codes (
  id TEXT PRIMARY KEY,
  kind TEXT NOT NULL,
  sub TEXT NOT NULL,
  hash TEXT NOT NULL,
  ip TEXT NOT NULL,
  at INTEGER NOT NULL,
  tries INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX codes_sub ON codes(sub, at);
CREATE INDEX codes_ip ON codes(ip, at);
CREATE INDEX codes_at ON codes(at);
-- Imagens em base64: o banco devolve BLOB como lista de números, que gasta muito mais processamento.
CREATE TABLE media (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,
  data TEXT NOT NULL,
  at INTEGER NOT NULL,
  PRIMARY KEY (user_id, kind)
);
