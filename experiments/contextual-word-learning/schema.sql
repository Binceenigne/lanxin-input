-- Proposed sparse local aggregate schema. Not migrated into the Android app.
-- Payloads/references must be protected by the production Keystore adapter.
-- No raw text, keystrokes, audio, full editor buffer or precise event timestamp.
PRAGMA foreign_keys = ON;

CREATE TABLE consent_state (
  singleton INTEGER PRIMARY KEY CHECK(singleton = 1),
  epoch INTEGER NOT NULL DEFAULT 0,
  disclosure_version INTEGER NOT NULL DEFAULT 1,
  local_enabled INTEGER NOT NULL DEFAULT 0 CHECK(local_enabled IN (0,1)),
  inventory_ai_enabled INTEGER NOT NULL DEFAULT 0 CHECK(inventory_ai_enabled IN (0,1))
);
INSERT INTO consent_state(singleton) VALUES(1);

CREATE TABLE lexeme (
  word_ref TEXT PRIMARY KEY, -- Keystore-HMAC(language + canonical word)
  language TEXT NOT NULL CHECK(language IN ('zh','en','expression')),
  encrypted_payload BLOB NOT NULL
) WITHOUT ROWID;
CREATE TABLE app (
  app_ref TEXT PRIMARY KEY,
  encrypted_payload BLOB NOT NULL, -- package + label, not a URL/conversation ID
  participates INTEGER NOT NULL DEFAULT 0 CHECK(participates IN (0,1))
) WITHOUT ROWID;
CREATE TABLE daily_fact (
  word_ref TEXT NOT NULL REFERENCES lexeme ON DELETE CASCADE,
  app_ref TEXT NOT NULL REFERENCES app ON DELETE CASCADE,
  local_day TEXT NOT NULL,
  rhythm_day TEXT NOT NULL,
  utc_day TEXT NOT NULL,
  zone_id TEXT NOT NULL,
  part INTEGER NOT NULL CHECK(part BETWEEN 0 AND 5),
  source TEXT NOT NULL CHECK(source IN ('native','constructed','memory','emoji','association','ai_accepted')),
  raw_count INTEGER NOT NULL CHECK(raw_count > 0),
  PRIMARY KEY(word_ref,app_ref,local_day,utc_day,zone_id,part,source)
) WITHOUT ROWID;
CREATE INDEX fact_app_part_word ON daily_fact(app_ref,part,word_ref,utc_day);
CREATE INDEX fact_retention ON daily_fact(utc_day);
CREATE TRIGGER fact_insert_consent BEFORE INSERT ON daily_fact
WHEN (SELECT local_enabled FROM consent_state WHERE singleton=1) != 1
  OR COALESCE((SELECT participates FROM app WHERE app_ref=NEW.app_ref),0) != 1
BEGIN SELECT RAISE(ABORT,'context consent required'); END;
CREATE TRIGGER fact_update_consent BEFORE UPDATE ON daily_fact
WHEN (SELECT local_enabled FROM consent_state WHERE singleton=1) != 1
  OR COALESCE((SELECT participates FROM app WHERE app_ref=NEW.app_ref),0) != 1
BEGIN SELECT RAISE(ABORT,'context consent required'); END;

-- Receipt IDs support idempotence, not reconstruction of a word event sequence.
CREATE TABLE ingest_receipt (
  receipt_ref TEXT PRIMARY KEY,
  expires_day TEXT NOT NULL
) WITHOUT ROWID;

CREATE TABLE graph_revision (
  revision TEXT PRIMARY KEY,
  catalog_digest TEXT NOT NULL,
  consent_epoch INTEGER NOT NULL,
  model_profile_digest TEXT NOT NULL,
  schema_version INTEGER NOT NULL CHECK(schema_version = 1),
  valid_until_day TEXT NOT NULL,
  state TEXT NOT NULL CHECK(state IN ('proposed','shadow','active','retired'))
) WITHOUT ROWID;
CREATE TABLE scene (
  scene_ref TEXT PRIMARY KEY,
  encrypted_payload BLOB NOT NULL
) WITHOUT ROWID;
CREATE TABLE app_scene (
  revision TEXT NOT NULL REFERENCES graph_revision ON DELETE CASCADE,
  app_ref TEXT NOT NULL REFERENCES app ON DELETE CASCADE,
  scene_ref TEXT NOT NULL REFERENCES scene ON DELETE CASCADE,
  weight REAL NOT NULL CHECK(weight > 0 AND weight <= 1),
  PRIMARY KEY(revision,app_ref,scene_ref)
) WITHOUT ROWID;
CREATE TABLE app_transfer (
  revision TEXT NOT NULL REFERENCES graph_revision ON DELETE CASCADE,
  source_app TEXT NOT NULL REFERENCES app ON DELETE CASCADE,
  target_app TEXT NOT NULL REFERENCES app ON DELETE CASCADE,
  proposal_score REAL NOT NULL CHECK(proposal_score > 0 AND proposal_score <= 1),
  CHECK(source_app != target_app),
  PRIMARY KEY(revision,source_app,target_app)
) WITHOUT ROWID;
-- Optional later-stage semantic prior, never an adoption count. No model.py use yet.
CREATE TABLE word_scene (
  revision TEXT NOT NULL REFERENCES graph_revision ON DELETE CASCADE,
  word_ref TEXT NOT NULL REFERENCES lexeme ON DELETE CASCADE,
  scene_ref TEXT NOT NULL REFERENCES scene ON DELETE CASCADE,
  origin TEXT NOT NULL CHECK(origin IN ('user','existing_review','proposed_ai')),
  proposal_score REAL NOT NULL CHECK(proposal_score > 0 AND proposal_score <= 1),
  PRIMARY KEY(revision,word_ref,scene_ref,origin)
) WITHOUT ROWID;
-- Support/calibration stores real adoptions only; no generated count may enter daily_fact.
CREATE TABLE transfer_calibration (
  source_app TEXT NOT NULL REFERENCES app ON DELETE CASCADE,
  target_app TEXT NOT NULL REFERENCES app ON DELETE CASCADE,
  target_real_adoptions INTEGER NOT NULL DEFAULT 0 CHECK(target_real_adoptions >= 0),
  active_days INTEGER NOT NULL DEFAULT 0 CHECK(active_days >= 0),
  PRIMARY KEY(source_app,target_app)
) WITHOUT ROWID;
