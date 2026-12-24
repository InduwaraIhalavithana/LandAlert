-- Areas a person can pick, and the other spellings the official sources use for them.
CREATE TABLE division (
  code          VARCHAR2(7 CHAR)   CONSTRAINT division_pk PRIMARY KEY,
  district_code VARCHAR2(5 CHAR)   NOT NULL,
  name_en       VARCHAR2(100 CHAR) NOT NULL CONSTRAINT division_name_en_uq UNIQUE,
  name_si       VARCHAR2(100 CHAR) NOT NULL,
  name_ta       VARCHAR2(100 CHAR) NOT NULL,
  CONSTRAINT division_code_ck CHECK (REGEXP_LIKE(code, '^LK-[0-9]{4}$')),
  CONSTRAINT division_district_ck CHECK (district_code = SUBSTR(code, 1, 5))
);

-- One alias may belong to two divisions (Kotmale is now East and West), so the pair is the key.
CREATE TABLE division_alias (
  alias         VARCHAR2(100 CHAR) NOT NULL,
  division_code VARCHAR2(7 CHAR)   NOT NULL CONSTRAINT division_alias_division_fk REFERENCES division (code),
  reason        VARCHAR2(200 CHAR) NOT NULL,
  CONSTRAINT division_alias_pk PRIMARY KEY (alias, division_code)
);
CREATE INDEX division_alias_division_ix ON division_alias (division_code);

GRANT SELECT ON division TO warnings_app;
GRANT SELECT ON division_alias TO warnings_app;
