-- "Notify me": who wants an email when a warning changes. Goes with the warning or the account, and a day after the warning ended.
CREATE TABLE report_follow (
  report_id  NUMBER(19) NOT NULL CONSTRAINT report_follow_report_fk REFERENCES report (id) ON DELETE CASCADE,
  user_id    NUMBER(19) NOT NULL CONSTRAINT report_follow_user_fk REFERENCES app_user (id) ON DELETE CASCADE,
  language   VARCHAR2(2 CHAR) NOT NULL, -- of the page on which it was pressed
  told       VARCHAR2(9 CHAR) NOT NULL, -- the state this person knows: the one when they pressed, then the one in the last email
  not_before TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL, -- no email before this: a pause after each one, longer after a failure
  tries      NUMBER(2) DEFAULT 0 NOT NULL, -- that failed since the last email
  CONSTRAINT report_follow_pk PRIMARY KEY (report_id, user_id),
  CONSTRAINT report_follow_ck CHECK (language IN ('en', 'si', 'ta') AND told IN ('NEW', 'CONFIRMED', 'DISPUTED', 'CLEARED', 'HIDDEN'))
);
CREATE INDEX report_follow_user_ix ON report_follow (user_id);

-- The API can only read it. Every change goes through report_rules.
GRANT SELECT ON report_follow TO warnings_app;
