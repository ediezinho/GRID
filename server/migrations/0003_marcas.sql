-- Quem dirige o carro de um amigo pode marcar o dono. Uma marca por carro.
-- Quando o dono tira a marca a linha fica com removed = 1, para o mesmo carro não marcar a mesma pessoa de novo.
CREATE TABLE tags (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  car_id TEXT NOT NULL,
  owner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  at INTEGER NOT NULL,
  removed INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, car_id)
);
CREATE INDEX tags_owner ON tags(owner_id, at);
