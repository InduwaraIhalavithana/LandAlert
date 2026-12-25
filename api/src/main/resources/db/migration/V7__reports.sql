-- Community warnings. A report is one type and one spot, with no text and no photo. The rules are in the package report_rules.
-- The numbers are section 5 of the requirements. Locking a row here makes two posts of the same type wait for each other.
CREATE TABLE report_type (
  code     VARCHAR2(10 CHAR) CONSTRAINT report_type_pk PRIMARY KEY,
  radius_m NUMBER(5) NOT NULL, -- two posts of this type within so many metres can be the same thing
  hours    NUMBER(2) NOT NULL, -- ends so long after the last confirmation, or after the post when there is none
  CONSTRAINT report_type_ck CHECK (radius_m > 0 AND hours > 0)
);
INSERT INTO report_type (code, radius_m, hours) VALUES ('FLOOD', 300, 6);
INSERT INTO report_type (code, radius_m, hours) VALUES ('LANDSLIDE', 300, 6);
INSERT INTO report_type (code, radius_m, hours) VALUES ('ROAD', 300, 6);
INSERT INTO report_type (code, radius_m, hours) VALUES ('ACCIDENT', 300, 3);
INSERT INTO report_type (code, radius_m, hours) VALUES ('TREE', 300, 6);
INSERT INTO report_type (code, radius_m, hours) VALUES ('BUILDING', 300, 6);
INSERT INTO report_type (code, radius_m, hours) VALUES ('POWER', 1000, 3);

CREATE TABLE report (
  id                NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT report_pk PRIMARY KEY,
  type_code         VARCHAR2(10 CHAR) NOT NULL CONSTRAINT report_type_fk REFERENCES report_type (code),
  user_id           NUMBER(19) CONSTRAINT report_user_fk REFERENCES app_user (id) ON DELETE SET NULL, -- empty once the account is gone
  latitude          NUMBER(6,4) NOT NULL, -- of the thing itself, which is public; about 10 m. Where the person stood is never stored
  longitude         NUMBER(7,4) NOT NULL,
  posted_at         TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  confirmations     NUMBER(9) DEFAULT 0 NOT NULL,
  last_confirmed_at TIMESTAMP WITH TIME ZONE,
  confirmed_at      TIMESTAMP WITH TIME ZONE, -- when there were enough confirmations; it stays, whatever happens later
  ends_at           TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT report_ck CHECK (confirmations >= 0 AND ends_at > posted_at)
);
CREATE INDEX report_ends_ix ON report (ends_at);
CREATE INDEX report_type_ix ON report (type_code, ends_at);
CREATE INDEX report_user_ix ON report (user_id);

-- Worked out once, from the exact spot. Nearly always one, two where Kalmunai and Kalmunai North overlap.
CREATE TABLE report_area (
  report_id     NUMBER(19)       NOT NULL CONSTRAINT report_area_report_fk REFERENCES report (id) ON DELETE CASCADE,
  division_code VARCHAR2(7 CHAR) NOT NULL CONSTRAINT report_area_division_fk REFERENCES division (code),
  CONSTRAINT report_area_pk PRIMARY KEY (report_id, division_code)
);

-- The API can only read these. Every change goes through report_rules.
GRANT SELECT ON report TO warnings_app;
GRANT SELECT ON report_area TO warnings_app;
