-- Accounts, email codes, limits and sessions. Times are the database's own, so every copy of the API agrees on them.
CREATE TABLE app_user (
  id               NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT app_user_pk PRIMARY KEY,
  email            VARCHAR2(254 CHAR) NOT NULL CONSTRAINT app_user_email_uq UNIQUE,
  password_hash    VARCHAR2(200 CHAR) NOT NULL,
  password_version NUMBER(9) DEFAULT 1 NOT NULL, -- goes up with each new password; a session from an older one is refused
  created_at       TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT app_user_email_ck CHECK (email = LOWER(email))
);

-- At most one code per address and purpose: a new one replaces the old one.
CREATE TABLE email_code (
  email      VARCHAR2(254 CHAR) NOT NULL,
  purpose    VARCHAR2(10 CHAR)  NOT NULL,
  code_hash  VARCHAR2(200 CHAR) NOT NULL,
  tries      NUMBER(2) DEFAULT 0 NOT NULL,
  expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT email_code_pk PRIMARY KEY (email, purpose),
  CONSTRAINT email_code_purpose_ck CHECK (purpose IN ('SIGN_UP', 'RESET'))
);

-- The bucket is a hash, so no email or network address is stored here.
CREATE TABLE rate_limit (
  bucket  VARCHAR2(64 CHAR) CONSTRAINT rate_limit_pk PRIMARY KEY,
  hits    NUMBER(10) NOT NULL,
  ends_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- From Spring Session's own schema-oracle.sql (Apache 2.0). principal_name holds the user's id.
CREATE TABLE spring_session (
  primary_id            CHAR(36)     NOT NULL,
  session_id            CHAR(36)     NOT NULL,
  creation_time         NUMBER(19,0) NOT NULL,
  last_access_time      NUMBER(19,0) NOT NULL,
  max_inactive_interval NUMBER(10,0) NOT NULL,
  expiry_time           NUMBER(19,0) NOT NULL,
  principal_name        VARCHAR2(100 CHAR),
  CONSTRAINT spring_session_pk PRIMARY KEY (primary_id)
);
CREATE UNIQUE INDEX spring_session_ix1 ON spring_session (session_id);
CREATE INDEX spring_session_ix2 ON spring_session (expiry_time);
CREATE INDEX spring_session_ix3 ON spring_session (principal_name);

CREATE TABLE spring_session_attributes (
  session_primary_id CHAR(36)           NOT NULL,
  attribute_name     VARCHAR2(200 CHAR) NOT NULL,
  attribute_bytes    BLOB               NOT NULL,
  CONSTRAINT spring_session_attributes_pk PRIMARY KEY (session_primary_id, attribute_name),
  CONSTRAINT spring_session_attributes_fk FOREIGN KEY (session_primary_id) REFERENCES spring_session (primary_id) ON DELETE CASCADE
);

-- An address can never be changed, only deleted with its account.
GRANT SELECT, INSERT, DELETE, UPDATE (password_hash, password_version) ON app_user TO warnings_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON email_code TO warnings_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON rate_limit TO warnings_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON spring_session TO warnings_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON spring_session_attributes TO warnings_app;
