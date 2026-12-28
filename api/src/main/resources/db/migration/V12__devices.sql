-- The browsers in which a person turned alerts on, and the types they do not want for a place.
-- A push address belongs to a browser, not to a person: it is unique, so it can never belong to two accounts.
CREATE TABLE device (
  id          NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT device_pk PRIMARY KEY,
  user_id     NUMBER(19)          NOT NULL CONSTRAINT device_user_fk REFERENCES app_user (id) ON DELETE CASCADE,
  endpoint    VARCHAR2(1000 CHAR) NOT NULL CONSTRAINT device_endpoint_uq UNIQUE, -- where the push service takes messages for this browser
  browser_key VARCHAR2(87 CHAR)   NOT NULL, -- only this browser can read what is encrypted with these two
  secret      VARCHAR2(22 CHAR)   NOT NULL,
  push_key    VARCHAR2(87 CHAR)   NOT NULL, -- our public key at that time; with another one the push service refuses us
  token_hash  VARCHAR2(64 CHAR)   NOT NULL CONSTRAINT device_token_uq UNIQUE, -- of the cookie that tells which device this browser is
  language    VARCHAR2(2 CHAR)    NOT NULL CONSTRAINT device_language_ck CHECK (language IN ('en', 'si', 'ta')),
  created_at  TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL
);
CREATE INDEX device_user_ix ON device (user_id);
GRANT SELECT, INSERT, DELETE, UPDATE (endpoint, browser_key, secret, push_key, token_hash, language) ON device TO warnings_app;

-- Only what is off is kept, so a new place, and a new type, starts as on.
CREATE TABLE place_type_off (
  place_id  NUMBER(19)        NOT NULL CONSTRAINT place_type_off_place_fk REFERENCES place (id) ON DELETE CASCADE,
  type_code VARCHAR2(10 CHAR) NOT NULL CONSTRAINT place_type_off_type_fk REFERENCES report_type (code),
  CONSTRAINT place_type_off_pk PRIMARY KEY (place_id, type_code)
);
GRANT SELECT, INSERT, DELETE ON place_type_off TO warnings_app;
